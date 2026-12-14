package com.baisu.oplusbeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowMetrics;

/**
 * 统一光晕渲染：贴边最亮，向内线性收敛，向外按 (1-t)^2.2 溶入背景，再叠一圈极细粒子。
 *
 * 两种形态互斥：有胶囊 → 胶囊跑道形光晕；没胶囊 → 摄像头孔圆环。
 *
 * 性能设计（切换不掉帧的关键）：
 * 1. 完全不申请位图，也不做 SDF 逐像素计算——用一圈圈叠画的圆角矩形描边堆出渐变，
 *    几何尺寸变化时零重建、零分配、零 GC；
 * 2. 小窗尺寸固定（800×260），创建后绝不 updateViewLayout，避免 Surface 重分配；
 * 3. 60fps 重绘（16ms）：绘制已无分配，跟得上胶囊动画，切换时不会一跳一跳。
 */
public class Glow {
    public static final int COLOR_RED = 0xFFFF3B5C;
    public static final int COLOR_GREEN = 0xFF39FF8E;
    public static final int COLOR_YELLOW = 0xFFFFD24A;
    static volatile int COLOR = COLOR_RED;
    /** 电池状态：充电 / 低电量 / 省电模式 */
    static volatile boolean stCharging, stLow, stSave;

    static final String CAPSULE_CLASS =
            "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleView";

    /** 光带宽度（dp）：两种形态一致 */
    private static final float SPREAD_DP = 9f;
    /** 小窗固定尺寸 */
    private static final int WINDOW_W = 800;
    private static final int WINDOW_H = 260;
    /** 渐变分带数量：越多越顺滑，26 档在 45px 跨度上已看不出分层 */
    private static final int BANDS = 40;

    /** 掩膜缓存：环体逐像素 SDF 只算一次，每帧只改合成 alpha（呼吸才看得见）。
     *  用多槽缓存，孔环(60fps)和指纹圈(15fps)交替绘制时不会互相顶掉、反复重算。 */
    private static final java.util.LinkedHashMap<String, Bitmap> masks =
            new java.util.LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Bitmap> e) {
                    if (size() > 4) {
                        Bitmap b = e.getValue();
                        if (b != null && !b.isRecycled()) b.recycle();
                        return true;
                    }
                    return false;
                }
            };

    private static float sdf(float x, float y, float cx, float cy, float halfW, float halfH) {
        float qx = Math.abs(x - cx) - Math.max(0, halfW - halfH);
        float qy = Math.abs(y - cy);
        float ox = Math.max(qx, 0), oy = Math.max(qy, 0);
        float len = (float) Math.sqrt(ox * ox + oy * oy);
        float in = Math.min(Math.max(qx, qy), 0);
        return len + in - halfH;
    }

    private static Bitmap maskFor(float halfW, float halfH, float density, float inner, float spread) {
        String key = Math.round(halfW) + "x" + Math.round(halfH) + "|" + "w" + "|"
                + density + "|" + Math.round(inner) + "|" + Math.round(spread);
        Bitmap cached;
        synchronized (masks) {
            cached = masks.get(key);
        }
        if (cached != null && !cached.isRecycled()) return cached;
        float innerDepth = Math.max(0.6f, inner * 0.9f);
        int w = (int) Math.ceil(2 * (halfW + spread)) + 2;
        int h = (int) Math.ceil(2 * (halfH + spread)) + 2;
        float ccx = w / 2f, ccy = h / 2f;
        int base = 0x00FFFFFF;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float d = sdf(x + 0.5f, y + 0.5f, ccx, ccy, halfW, halfH);
                float a;
                if (d < 0) {
                    a = 1f + d / innerDepth;
                } else {
                    a = (float) Math.pow(Math.max(0f, 1f - d / spread), 2.2);
                }
                if (a <= 0f) { px[y * w + x] = 0; continue; }
                if (a > 1f) a = 1f;
                px[y * w + x] = (((int) (255 * a)) << 24) | base;
            }
        }
        Bitmap bmp;
        try {
            bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable e) {
            return null;
        }
        synchronized (masks) {
            masks.put(key, bmp);
        }
        return bmp;
    }

    /** 摄像头孔（= 胶囊中心）在屏幕上的位置与半径 */
    static volatile float holeCx = -1, holeCy = -1, holeR = 20;
    /** 胶囊在屏幕上的矩形；null 表示当前没有胶囊 */
    static volatile RectF capsuleRect;
    private static long lastDegLog;

    private static final java.util.ArrayList<java.lang.ref.WeakReference<View>> capsules =
            new java.util.ArrayList<>();

    private static float hash(int k) {
        int x = k * 0x9E3779B9;
        x ^= (x >>> 13);
        x *= 0x5bd1e995;
        x ^= (x >>> 15);
        return (x & 0xFFFF) / 65535f;
    }

    private static float clamp(float v) {
        return Math.min(1f, Math.max(0f, v));
    }

    /**
     * 在 (cx,cy) 画一圈光晕；halfW==halfH 即圆形。
     * 用叠画的圆角矩形描边堆出「贴边亮、向外衰减」的观感，无位图、无逐像素运算。
     */
    /** 颜色：跟随电池，或由设置页固定 */
    static int currentColor() {
        boolean auto = Prefs.b(Prefs.COLOR_AUTO, Prefs.DEF_COLOR_AUTO);
        if (!auto) {
            return 0xFF000000 | (Prefs.i(Prefs.COLOR_NORMAL, Prefs.DEF_COLOR_NORMAL) & 0x00FFFFFF);
        }
        // 优先级：充电 > 省电模式 > 低电量 > 默认
        if (stCharging) return 0xFF000000 | (Prefs.i(Prefs.COLOR_CHARGING, Prefs.DEF_COLOR_CHARGING) & 0x00FFFFFF);
        if (stSave) return 0xFF000000 | (Prefs.i(Prefs.COLOR_SAVE, Prefs.DEF_COLOR_SAVE) & 0x00FFFFFF);
        if (stLow) return 0xFF000000 | (Prefs.i(Prefs.COLOR_LOW, Prefs.DEF_COLOR_LOW) & 0x00FFFFFF);
        return 0xFF000000 | (Prefs.i(Prefs.COLOR_NORMAL, Prefs.DEF_COLOR_NORMAL) & 0x00FFFFFF);
    }
    static void draw(Canvas c, float cx, float cy, float halfW, float halfH,
                     float density, float t, float alpha, float innerDp, float spreadMul, float pulseAmp) {
        if (alpha <= 0.01f || halfW <= 1 || halfH <= 1) return;

        float spread = Prefs.i(Prefs.SPREAD_DP, Prefs.DEF_SPREAD_DP) * density * spreadMul;
        float inner = Math.max(1f, innerDp * density);
        if (inner >= halfH * 0.85f) {
            long now = System.currentTimeMillis();
            if (now - lastDegLog > 400) {
                lastDegLog = now;
                de.robv.android.xposed.XposedBridge.log("OplusBeauty: glow degenerate inner="
                        + inner + " halfH=" + halfH + " halfW=" + halfW);
            }
        }
        // 呼吸：0.6~1.0 的 alpha 全量作用在掩膜上（参考实现同款公式），
        // 以前的分带描边会在最亮处被 255 截断，起伏全被吃掉，所以看着不动
        float bs = Prefs.i(Prefs.BREATH_PCT, Prefs.DEF_BREATH_PCT) / 100f;
        float pulse = 1f - 0.28f * pulseAmp + 0.28f * pulseAmp * (float) Math.sin(t * 2.2f * bs);
        float peak = clamp(alpha * pulse);
        int color = currentColor();

        final Paint pP = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bitmap m = maskFor(halfW, halfH, density, inner, spread);
        if (m != null) {
            pP.setShader(null);
            pP.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
            pP.setStyle(Paint.Style.FILL);
            pP.setAlpha((int) (255 * peak));
            c.drawBitmap(m, cx - m.getWidth() / 2f, cy - m.getHeight() / 2f, pP);
        }

        final int nMax = halfW <= halfH * 1.2f ? 28 : 56;
        int n = Prefs.b(Prefs.PARTICLES, Prefs.DEF_PARTICLES) ? nMax : 0;
        pP.setStyle(Paint.Style.FILL);
        pP.setColorFilter(null);
        pP.setColor(color);
        float pspd = Prefs.i(Prefs.PART_SPEED_PCT, Prefs.DEF_PART_SPEED_PCT) / 100f;
        float fspd = Prefs.i(Prefs.PART_FLICKER_PCT, Prefs.DEF_PART_FLICKER_PCT) / 100f;
        for (int k = 0; k < n; k++) {
            float h1 = hash(k), h2 = hash(k + 101), h3 = hash(k + 211);
            // 沿轮廓缓慢爬行（一圈 10~20 秒）+ 自身闪烁，和参考实现一致
            float s = (k / (float) Math.max(1, n) + t * pspd * (0.05f + 0.05f * h1)) % 1f;
            float[] p = perimeterPoint(s, cx, cy, halfW, halfH);
            float dx = p[0] - cx, dy = p[1] - cy;
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            if (dist < 0.001f) dist = 0.001f;
            float off = (h2 - 0.5f) * spread * 0.5f + (float) Math.sin(t * 2f + k) * 0.5f * density;
            float px = p[0] + dx / dist * off;
            float py = p[1] + dy / dist * off;
            float size = (0.15f + 0.35f * h3) * density;
            float tw = 0.3f + 0.7f * Math.abs((float) Math.sin(t * 3f * fspd + k * 1.7f));
            float pa = alpha * tw * 0.9f;
            pP.setAlpha((int) (255 * clamp(pa * 0.15f)));
            c.drawCircle(px, py, size * 2f, pP);
            pP.setAlpha((int) (255 * clamp(pa)));
            c.drawCircle(px, py, size, pP);
        }
    }

    private static float[] perimeterPoint(float s, float cx, float cy, float halfW, float halfH) {
        float straight = 2 * Math.max(0, halfW - halfH);
        float arc = (float) Math.PI * halfH;
        float total = 2 * straight + 2 * arc;
        float d = s * total;
        if (d < straight) {
            return new float[]{cx - halfW + halfH + d, cy - halfH};
        } else if (d < straight + arc) {
            float th = (float) (-Math.PI / 2 + (d - straight) / halfH);
            return new float[]{cx + halfW - halfH + (float) Math.cos(th) * halfH,
                    cy + (float) Math.sin(th) * halfH};
        } else if (d < 2 * straight + arc) {
            return new float[]{cx + halfW - halfH - (d - straight - arc), cy + halfH};
        } else {
            float th = (float) (Math.PI / 2 + (d - 2 * straight - arc) / halfH);
            return new float[]{cx - halfW + halfH + (float) Math.cos(th) * halfH,
                    cy + (float) Math.sin(th) * halfH};
        }
    }

    /** 注册胶囊 View，用低频轮询读几何（比依赖 onLayout 稳） */
    static void registerCapsule(View v) {
        synchronized (capsules) {
            for (java.lang.ref.WeakReference<View> ref : capsules) {
                if (ref.get() == v) return;
            }
            capsules.add(new java.lang.ref.WeakReference<>(v));
        }
        startCapsulePoll();
    }

    private static boolean pollStarted;

    private static void startCapsulePoll() {
        if (pollStarted) return;
        pollStarted = true;
        Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                RectF found = null;
                synchronized (capsules) {
                    for (int i = capsules.size() - 1; i >= 0; i--) {
                        View v = capsules.get(i).get();
                        if (v == null || !v.isAttachedToWindow()) {
                            capsules.remove(i);
                            continue;
                        }
                        RectF r = geometry(v);
                        if (r != null) found = r;
                    }
                }
                if (found != null) holeCy = found.centerY();
                if (found == null ? capsuleRect != null : !found.equals(capsuleRect)) {
                    capsuleRect = found;
                }
                h.postDelayed(this, 500);
            }
        }, 300);
    }

    private static final RectF SAMPLE = new RectF();
    private static final int[] SAMPLE_LOC = new int[2];

    /** 每帧采样：直接读胶囊当前几何，跟得上展开/收起动画 */
    static RectF sampleCapsule() {
        RectF found = null;
        synchronized (capsules) {
            for (int i = capsules.size() - 1; i >= 0; i--) {
                View v = capsules.get(i).get();
                if (v == null || !v.isAttachedToWindow()) {
                    capsules.remove(i);
                    continue;
                }
                RectF r = geometry(v);
                if (r != null) found = r;
            }
        }
        if (found != null) holeCy = found.centerY();
        return found;
    }

    private static RectF geometry(View v) {
        try {
            if (v.getVisibility() != View.VISIBLE || !v.isShown()
                    || v.getWidth() <= 0 || v.getAlpha() <= 0.05f) {
                return null;
            }
            v.getLocationOnScreen(SAMPLE_LOC);
            SAMPLE.set(SAMPLE_LOC[0], SAMPLE_LOC[1],
                    SAMPLE_LOC[0] + v.getWidth(), SAMPLE_LOC[1] + v.getHeight());
            if (Math.abs(SAMPLE.centerY() - holeCy) > SAMPLE.height()) return null;
            return SAMPLE;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 小窗

    static class GlowView extends View {
        int dbg;

        GlowView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            try {
                if (!Prefs.b(Prefs.GLOW_ON, Prefs.DEF_GLOW_ON)) {
                    postInvalidateDelayed(400);
                    return;
                }
                // 横屏不画：挖孔/胶囊都会换位置，默认态光圈会飘到画面中间，索性整体关掉
                if (getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                    postInvalidateDelayed(200);
                    return;
                }
                float density = getResources().getDisplayMetrics().density;
                float t = System.nanoTime() / 1e9f;
                int[] loc = new int[2];
                getLocationOnScreen(loc);
                float ox = loc[0], oy = loc[1];
                RectF cap = sampleCapsule();
                if (cap != null) {
                    Glow.draw(canvas, cap.centerX() - ox, cap.centerY() - oy,
                            cap.width() / 2f, cap.height() / 2f, density, t, 1f, 4.0f, 1f, 1f);
                } else if (holeCx > 0) {
                    // 内缘要压在挖孔边缘上，不能留白：内侧收敛量给小，且把半径外扩一个收敛量，
                    // 让 alpha 从 0 开始的起点刚好落在孔边缘（= 挖孔半径）
                    float scale = Prefs.i(Prefs.HOLE_SCALE, Prefs.DEF_HOLE_SCALE) / 100f;
                    float inPx = 0.8f * density;
                    // 位置微调（dp，可负）：只挪画的位置，不动小窗，避免 relayout 卡顿
                    float dx = Prefs.i(Prefs.HOLE_DX, 0) * density;
                    float dy = Prefs.i(Prefs.HOLE_DY, 0) * density;
                    Glow.draw(canvas, holeCx - ox + dx, holeCy - oy + dy, holeR + inPx, holeR + inPx,
                            density, t, 1f, 0.8f, scale, 1f);
                }
            } catch (Throwable ignored) {
            }
            if ((dbg++ % 600) == 0) {
                HookEntry.note("glow draw cap=" + (capsuleRect != null)
                        + " chg=" + stCharging + " save=" + stSave + " low=" + stLow
                        + " color=" + Integer.toHexString(currentColor())
                        + " breath=" + Prefs.i(Prefs.BREATH_PCT, Prefs.DEF_BREATH_PCT)
                        + " pspd=" + Prefs.i(Prefs.PART_SPEED_PCT, Prefs.DEF_PART_SPEED_PCT)
                        + " spread=" + Prefs.i(Prefs.SPREAD_DP, Prefs.DEF_SPREAD_DP));
            }
            postInvalidateDelayed(16);
        }
    }

    private static GlowView holeView;
    private static WindowManager wm;
    private static WindowManager.LayoutParams wlp;
    private static boolean holeAdded;

    static void installHoleRing(final Context ctx) {
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (holeAdded) return;
                    if (new java.io.File("/data/local/tmp/oplusbeauty_nohole").exists()) {
                        HookEntry.note("glow window disabled by flag");
                        return;
                    }
                    wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                    float[] hole = readCutout(ctx);
                    if (hole == null) {
                        h.postDelayed(this, 3000);
                        return;
                    }
                    holeCx = hole[0];
                    holeCy = hole[1];
                    holeR = hole[2];
                    HookEntry.note("hole center " + holeCx + "," + holeCy + " r=" + holeR);
                    listenBattery(ctx);
        listenPowerSave(ctx);
                    android.content.Context themed = new android.view.ContextThemeWrapper(
                            ctx, android.R.style.Theme_Translucent_NoTitleBar);
                    holeView = new GlowView(themed);
                    holeView.setBackgroundColor(0x00000000);
                    wlp = new WindowManager.LayoutParams();
                    wlp.gravity = Gravity.TOP | Gravity.START;
                    wlp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                    wlp.format = PixelFormat.TRANSLUCENT;
                    wlp.setTitle("OplusBeautyGlow");
                    // 固定尺寸：一次创建，之后不再 relayout（切换形态不卡的关键）
                    wlp.width = WINDOW_W;
                    wlp.height = WINDOW_H;
                    wlp.x = Math.round(holeCx - WINDOW_W / 2f);
                    wlp.y = Math.round(holeCy - WINDOW_H / 2f);
                    if (Build.VERSION.SDK_INT >= 30) {
                        wlp.layoutInDisplayCutoutMode = 3;
                        wlp.setFitInsetsTypes(0);
                    } else {
                        wlp.layoutInDisplayCutoutMode = 1;
                    }
                    int[] types = {2017, 2026};
                    for (int type : types) {
                        try {
                            wlp.type = type;
                            wm.addView(holeView, wlp);
                            holeAdded = true;
                            HookEntry.note("glow window type " + type
                                    + " fixed " + WINDOW_W + "x" + WINDOW_H);
                            return;
                        } catch (Throwable t) {
                            HookEntry.note("glow addView type " + type + " failed: " + t);
                        }
                    }
                } catch (Throwable t) {
                    HookEntry.note("glow install failed: " + t);
                }
            }
        }, 2000);
    }

    private static void listenBattery(Context ctx) {
        try {
            android.content.IntentFilter f =
                    new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent sticky = ctx.registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context c, android.content.Intent i) {
                    applyBattery(i);
                }
            }, f);
            if (sticky != null) applyBattery(sticky);
        } catch (Throwable t) {
            HookEntry.note("battery listen failed: " + t);
        }
    }

    private static void applyBattery(android.content.Intent i) {
        try {
            int level = i.getIntExtra("level", -1);
            int plugged = i.getIntExtra("plugged", 0);
            int status = i.getIntExtra("status", 0);
            stCharging = (plugged != 0 || status == 2 || status == 5);
            stLow = (level >= 0 && level <= 20);
            COLOR = currentColor();
        } catch (Throwable ignored) {
        }
    }

    /** 省电模式变化（系统会在开关时发这个广播） */
    private static void listenPowerSave(Context ctx) {
        try {
            final android.os.PowerManager pm =
                    (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) stSave = pm.isPowerSaveMode();
            android.content.IntentFilter f =
                    new android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            ctx.registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context c, android.content.Intent i) {
                    try {
                        if (pm != null) stSave = pm.isPowerSaveMode();
                    } catch (Throwable ignored) {
                    }
                }
            }, f);
        } catch (Throwable t) {
            HookEntry.note("power save listen failed: " + t);
        }
    }

    /** 摄像头孔 = 胶囊中心：取挖孔矩形的中心与宽度 */
    private static float[] readCutout(Context ctx) {
        try {
            WindowMetrics m = wm.getCurrentWindowMetrics();
            DisplayCutout cut = m.getWindowInsets().getDisplayCutout();
            if (cut != null) {
                Rect best = null;
                for (Rect r : cut.getBoundingRects()) {
                    if (best == null
                            || r.width() * r.height() < best.width() * best.height()) {
                        best = r;
                    }
                }
                if (best != null) {
                    // 挖孔矩形高度等于整条状态栏，纵向中心不等于胶囊中心：
                    // 实测状态栏 141px 时胶囊纵向中心在 82.5px，约 0.585 倍
                    return new float[]{best.centerX(), best.bottom * 0.585f,
                            Math.min(best.width(), best.height()) / 2f};
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}











