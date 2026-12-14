package com.baisu.oplusbeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 状态栏文字/图标自动反色：周期性抓一条状态栏区域的小图算平均亮度，
 * 浅背景强制深色图标（intensity=1），深背景强制浅色图标（intensity=0）。
 */
public final class AutoInvert {

    private static final long TICK_MS = 1200;

    private static volatile Object dispatcher;
    private static volatile boolean ready;      // 拿到第一帧亮度后才接管
    private static Method mApplyDark;
    private static volatile boolean darkIcons;
    private static volatile float lastSys;
    private static volatile boolean forced;

    // 抓图：优先用 SystemUI 自己的 ImageCaptureImpl，失败再直连 IWindowManager
    private static Method mCaptureImg;
    private static Object captureObj;
    private static Object wmService;
    private static Method mWmCapture;
    private static Class<?> argBuilderCls;
    private static Class<?> listenerCls;
    private static Method createListener;
    private static Method getBuffer;
    private static Method asBitmap;

    private static Context ctx;
    private static int dbg;
    private static HandlerThread thread;
    private static Handler bg;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void install(final ClassLoader cl, final Context context) {
        ctx = context;
        status("install start");
        try {
            Class<?> d = Class.forName("com.android.systemui.statusbar.phone.DarkIconDispatcherImpl", false, cl);
            Method m = d.getDeclaredMethod("applyDarkIntensity", float.class);
            m.setAccessible(true);
            mApplyDark = m;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (p.thisObject != null) dispatcher = p.thisObject;
                    try {
                        lastSys = (Float) p.args[0];
                    } catch (Throwable ignored) {
                    }
                    if (!ready) return;
                    if (!Prefs.b(Prefs.AUTO_INVERT, Prefs.DEF_AUTO_INVERT)) {
                        if (forced) {
                            forced = false;
                            p.args[0] = lastSys;
                        }
                        return;
                    }
                    forced = true;
                    p.args[0] = darkIcons ? 1f : 0f;
                }
            });
            status("tint hook ok");
        } catch (Throwable t) {
            status("tint hook fail " + t);
            return;
        }

        try {
            Class<?> ic = Class.forName("com.android.systemui.screenshot.ImageCaptureImpl", false, cl);
            XposedBridge.hookAllConstructors(ic, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    captureObj = p.thisObject;
                    status("capture obj ready");
                }
            });
            mCaptureImg = ic.getMethod("captureDisplay", int.class, Rect.class);
            mCaptureImg.setAccessible(true);
            status("imagecapture ok");
        } catch (Throwable t) {
            status("imagecapture fail " + t);
        }

        try {
            argBuilderCls = Class.forName("android.window.ScreenCapture$CaptureArgs$Builder");
            listenerCls = Class.forName("android.window.ScreenCapture$ScreenCaptureListener");
            Class<?> syncLst = Class.forName("android.window.ScreenCapture$SynchronousScreenCaptureListener");
            Class<?> capArgs = Class.forName("android.window.ScreenCapture$CaptureArgs");
            createListener = Class.forName("android.window.ScreenCapture").getMethod("createSyncCaptureListener");
            getBuffer = syncLst.getMethod("getBuffer");
            asBitmap = Class.forName("android.window.ScreenCapture$ScreenshotHardwareBuffer").getMethod("asBitmap");
            Object binder = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "window");
            wmService = Class.forName("android.view.IWindowManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class)
                    .invoke(null, binder);
            mWmCapture = Class.forName("android.view.IWindowManager")
                    .getMethod("captureDisplay", int.class, capArgs, listenerCls);
            status("wm capture ok");
        } catch (Throwable t) {
            status("wm capture fail " + t);
        }

        start();
    }

    private static void status(String s) {
        HookEntry.note("autoinvert " + s);
        try {
            File f = new File(ctx.getFilesDir(), "ob_invert.txt");
            FileOutputStream out = new FileOutputStream(f, f.length() < 20000);
            out.write((System.currentTimeMillis() + " " + s + "\n").getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    private static void start() {
        if (thread != null) return;
        thread = new HandlerThread("OBInvert");
        thread.start();
        bg = new Handler(thread.getLooper());
        bg.postDelayed(TICK, 2500);
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            try {
                step();
            } catch (Throwable ignored) {
            }
            Handler h = bg;
            if (h != null) h.postDelayed(this, TICK_MS);
        }
    };

    private static void step() {
        if (!Prefs.b(Prefs.AUTO_INVERT, Prefs.DEF_AUTO_INVERT)) {
            if (forced) {
                forced = false;
                apply(lastSys);
            }
            return;
        }
        PowerManager pm = ctx == null ? null : (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;
        float lum = sample();
        if (lum < 0f) return;
        if (!ready) {
            ready = true;
            status("first sample lum=" + lum);
        }
        boolean want = darkIcons ? lum > 0.40f : lum > 0.52f;
        if (want != darkIcons) {
            darkIcons = want;
            status("lum=" + lum + " dark=" + want);
            apply(want ? 1f : 0f);
        }
    }

    private static void apply(final float v) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Object d = dispatcher;
                Method m = mApplyDark;
                if (d == null || m == null) return;
                try {
                    m.invoke(d, v);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static float sample() {
        int w = ctx.getResources().getDisplayMetrics().widthPixels;
        Rect crop = new Rect(0, 0, w, 140);
        Bitmap bmp = null;
        try {
            if (captureObj != null && mCaptureImg != null) {
                bmp = (Bitmap) mCaptureImg.invoke(captureObj, 0, crop);
            }
            if (bmp == null && wmService != null && mWmCapture != null) {
                Object builder = argBuilderCls.getDeclaredConstructor().newInstance();
                argBuilderCls.getMethod("setSourceCrop", Rect.class).invoke(builder, crop);
                argBuilderCls.getMethod("setFrameScale", float.class, float.class).invoke(builder, 0.09f, 0.09f);
                Object args = argBuilderCls.getMethod("build").invoke(builder);
                Object listener = createListener.invoke(null);
                mWmCapture.invoke(wmService, 0, args, listener);
                Object holder = getBuffer.invoke(listener);
                if (holder != null) bmp = (Bitmap) asBitmap.invoke(holder);
            }
            if (bmp == null) return -1f;
            return meanLum(bmp);
        } catch (Throwable t) {
            return -1f;
        } finally {
            try {
                if (bmp != null) bmp.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static float meanLum(Bitmap bmp) {
        Bitmap soft = bmp;
        if (soft.getConfig() != Bitmap.Config.ARGB_8888) {
            soft = bmp.copy(Bitmap.Config.ARGB_8888, false);
        }
        if (soft == null) return -1f;
        int pw = soft.getWidth();
        int ph = soft.getHeight();
        if (pw <= 0 || ph <= 0) return -1f;
        int[] px = new int[pw * ph];
        soft.getPixels(px, 0, pw, 0, 0, pw, ph);
        double sum = 0;
        int n = 0;
        for (int p : px) {
            if (((p >>> 24) & 0xFF) < 200) continue;
            double r = ((p >> 16) & 0xFF) / 255.0;
            double g = ((p >> 8) & 0xFF) / 255.0;
            double b = (p & 0xFF) / 255.0;
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b;
            n++;
        }
        if (soft != bmp) soft.recycle();
        if (n == 0) return -1f;
        return (float) (sum / n);
    }
}