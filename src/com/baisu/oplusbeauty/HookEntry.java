package com.baisu.oplusbeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.io.File;
import java.lang.reflect.Method;
import java.util.HashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ColorOS 16 (一加 Ace 6T / 16.0.10 / API 36) 美化模块。
 *
 * 侧滑返回提示的真实实现（AOSP 的 BackPanel 在 ColorOS 16 上根本没被创建）：
 *   com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureNavView
 * onDraw：
 *   1) drawPath(path, bezierPaint) 深色贝塞尔背景
 *   2) drawPath(path, borderPaint) 0.5px 白边
 *   3) drawBitmap(backIcon, bezierCalculator.getBackIconMatrix(), iconPaint) 图标
 *
 * 本模块做的：
 *   - backIcon 换成自定义猫爪位图（63x63，必须与原图尺寸一致，矩阵按原图尺寸换算）
 *   - bezierPaint 换成从贴屏幕一侧向内侧渐隐的渐变，去掉硬边
 *   - borderPaint 换成同样渐隐的淡粉细边
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String TAG = "OplusBeauty";
    private static final String OFF_FLAG = "/data/local/tmp/oplusbeauty_off";

    static void note(String msg) {
        log(msg);
    }

    private static final String SYSTEMUI = "com.android.systemui";
    /** system_server 在 LSPosed 里的包名 */
    private static final String FRAMEWORK = "android";
    /** “显示触摸操作”的原生绘制类（framework.jar，跑在 system_server） */
    private static final String POINTER_LOCATION_VIEW =
            "com.android.internal.widget.PointerLocationView";
    private static final String SIDE_GESTURE_VIEW =
            "com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureNavView";

    /** 锁屏灵动岛（胶囊）描边：AGSL RuntimeShader，颜色/粗细都在 uniform 里 */
    private static final String STROKE_SHADER =
            "com.oplus.systemui.notification.lockscreen.capsule.stroke.StrokeShader";

    /** 描边颜色：粉 */
    private static final int CAPSULE_STROKE_COLOR = 0xFFFF6FB8;
    /** 描边粗细（shader 内部像素单位），系统默认 near 2 / far 2 */
    private static final float CAPSULE_NEAR_WIDTH = 3.0f;
    private static final float CAPSULE_FAR_WIDTH = 2.4f;

    /**
     * 状态栏 / 锁屏状态栏上的灵动岛是 SystemUIPlugin.apk 里的原生 View：
     * 描边 = CapsuleView 的 foreground GradientDrawable.setStroke(w, 字段p)
     */
    private static final String CAPSULE_VIEW =
            "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleView";
    /** 状态栏小岛描边粗细（dp）、底部底色（粒子为主，底色只留一丝） */
    private static final float CAPSULE_VIEW_STROKE_DP = 1.2f;
    private static final int CAPSULE_BASE_COLOR = 0x40FF8FC4;

    /** 背景块：贴边一侧偏深的紫黑 → 内侧全透明 */
    private static final int BG_COLOR_EDGE = 0x00000000;
    private static final int BG_COLOR_INNER = 0x00000000;

    /** 描边：淡粉细线，同样渐隐 */
    private static final int BORDER_COLOR_EDGE = 0x00000000;
    private static final int BORDER_COLOR_INNER = 0x00FF9ECB;

    /** 猫爪图标，63x63 PNG（base64），由原图抠掉背景与黑色描边后生成 */
    static final String PAW_B64 =
            "iVBORw0KGgoAAAANSUhEUgAAAD8AAAA/CAYAAABXXxDfAAAAAXNSR0IArs4c6QAAAARnQU1BAACxjwv8YQUAAAAJcEhZcwAADsMAAA7DAcdvqG"
                    + "QAAAjQSURBVGhD7ZtZbFxXGcdL4QEkoOIBIR5YxCK2FiHKVlBACIEQUnlAgHioEA+UJx6QAPGAkBBPTZvEjh3jQCilobSirj0eL83qJE1ix3aa"
                    + "hOx2NpQmkDRNSWZf7/9D/2/ujGe+uffOvePxxJXyk44s+Z7vnPM/+/nOmXvuuctdOgKAjwD4REB4t7UJQkQ+YP+36gDwcRH5CoCbEgCASQAPuu"
                    + "Fd9WmIyPvqvj3opncBwHfr/w/go/V2dwwAnwSwBsBVK7QVAP7m2lbDQRvHC7dC1ojIx2x5ugaABwAs2sJ1CwAnAHyr6z0BwGcALNgC3QkAHOpa"
                    + "L3DH3WlbiDsJgGnOO7asHQXA5wCctJmvBgAcYMPYMncEAF8FcNxmupoA8Dtb7o4AYJPNrCXlshRmFyQ/fUZK/75uv64EewF82ZZ92QD4vc3JF0"
                    + "Dyh85KbsdRSa4blsTaIUlv2SalSytfAQB+acu+LAB8HcBRm5EXKJQkP/UvSa4fluSGmKT+OCGpwQlJ9sQktWW7lM7/x5p4UjhyXnJ7jkv+pZOS"
                    + "33NcCofP2SieuJPfGqshMgC+BOBpAOFyJsWypDaNVQKFVwMr4PEhye89YS2aoNBkX1yST7ACR7T3JDfGpTBz1kb1BMAvrJZIAPgCgDM24SBQLE"
                    + "tuxxFJDUxIamC8UTxD/5ik/7pTigtXrGmNwtyCJPvGJNnfWHnJnlFJb91to3sC4CdWTygAfArAtnY2McgXJTU4qSKbhFdbf+2Q5Pf7r5bZoQPa"
                    + "2k22rMzBCcnvP2VNmgBwikPVagvEPXlFau16KD795A5/8WzB9SOSn/HOgquCVp5Xr6Ftb0zSz+61Zp4A+LHV5wv3yADO20SisFzx2diMfrc2Nd"
                    + "uNo5IZOmDNPAFwEcA8gC9arU0AeMgmEBUVv2V7e+LLjmTHZiurgoddTfw/91vLQABc4fxl9SoiQuH3RzqWOo6gWNIJrh4V//TuYPHrhiV/sPlo"
                    + "wP9pd/fp8mrbF5dMbMaatgTAdQCfF5E3WfF0IoTbfZQdQa4gud3HJPWnF7WLl//7+tJ3iDg3k5LmuLVLHcMAWy8u+fnmkzAyecmMzEiyd7TZTl"
                    + "s9LumtU5p/OwB4HcD7G8QDeK+N6AVbOr/vxFKB+uIa0n/eJuVr/9NdncYrlCSzdUpSG42IgXFd53O7jomUGntMlWx81nump/j+McmORm/1eng+"
                    + "EZF7q61+r+suKtmIlvzsQqVg7NL1XbNvTFJbtomTzNTiOrfSuiZzbeY41dYcnJT0X7ZLYd5/v5TjzrA3JqlNputvGJH0U7tECj7FLDvi3E6Lk8"
                    + "joXw5LLwAkan5EEXmPiNyykbzIT5/W8WpbpFpQZlwPKyDz7D4NrIj8gVMiDmo9xBNAhxQrixOfVhrH+dYpyY3P2diaHodZ4fCiVnJq86T+5UaJ"
                    + "PdCHb4jIm1U8gKz96gVnaM9liOI3TzaJXw6sgMxz+3Rmz8YP6ZBrApDCkQuVCmJPZDncwHKWFr3nbwBp6q6KT9kIXnRTfCvYqsWjFyrLoscKwX"
                    + "KWL16zZgoAFvSNK9557bYkOP/wDGHL464MPEAhlbOmFE+9b0zx3Evoqa8/7iueZUr/fapxGa7atyM+99JJPZTwcGEz4iSjs2wXcF69VVl1gjZD"
                    + "G2JSvuTb7Sviw67xpHTxmqSf3FkZZ3UVwN6Q23mk7c1HVJwbt5uX2/owOCGJx4akdOYVa6rUi387gH4A3rsOQ/nyDd3V0S2lnponXpDczqO+66"
                    + "oXTiKtS1Px2EUN7MJIN49NP1qK74tLdmRa43lRE++u9fcBKNpIfpReuaHjvzC/KIW5Rd1ghIECacelK7H2ee0xDKzI7Oih0BXgXL9V2W94iddW"
                    + "f16KZy5bsxoN4gF82EboNMjmVaD2GG5G6ucNOjjWD0t2fE4PN60mTp4BuM1WT0/9hMd01g1LdnhanNcS1qwBDveq+HcA+ION0CmQLahwXSnsZF"
                    + "lf8J5R7RFln+5aD8UlHufQi+nkxsBxTuEIqDx3eP9GRN5WO9y4lRDeNR0SToKtHBQNYWBcz/Tc4Xnu6lzYk4pnr0hp4aru5BiKpy+37jWV4X1f"
                    + "g3Dinut/aw3aheuxCvc5pfkFHmyS60a0EthrOg2AD1ntioh81kZuBxQofHrJbx81cO/QFxcn5CQYgUcBvNXqVkTknbzxsBZRYHfN0imh+24PYW"
                    + "EDhwC9NgHdPyKPWr1N8HxvrcKCUlnX2FT1wGEFRQm074lpetZdFhUAP7U6PeFrB2scFo7R1OYXA314kQIroHfUrYD2e0Doq+t2xXOCo1u5yQuz"
                    + "3KAVEFuuC+trVqcnAL5tLVviQLIvHNRWWtY49wv0FT61S5ALvRGt4bquHrI6PWEt0dNpEwnEgWTosqZT0xa8Q4H3d9nhUA+2GgDwPXVbhYFOTQ"
                    + "A/sokEQvHP7FlZ8RvjkvnHHptzS9q5s3vYJhJIt8Q/t8/m3BIA37H6AgHwQ5tIIKtUPO8e+cbA6gvEfREZ7iUAWb3iH7baQgHgEZuYLw700UHT"
                    + "LU0HA13UvAeMAoAfWF2hcFvf4zrVAz5A4lWW121LJ8KmMfUDhHmYUIXP5kJdT/vhvsl52Sbsh1YAt7adrACm1RvTG6Ow8Ekqn8haPZEB8CubeB"
                    + "B8PZWii8rvKEuHBh8buW4snSd8nBz6vSeacALgZ1ZHW7gvL4/ZDILgXZneuanA4ZpQ9dk9NqQTF/15DJln9roO0aU4+vpqw4heXIZ9glYFwFzk"
                    + "GT4I981tqHd4NXiXNn+u4ug8fK4WKLh8bWkDWb56s+IQrYujNi9HE00AzAL4tC3/snErYNW+vXVbvPPCq6ziV9eHV1R4Ffe9/SN87WRL0G347t"
                    + "8tywO2nCsKH/gAuGQL1C34SLIjy1m7uD834e9cXrWFWykAXHbz7G5r++FWwjcBJG1hOwHTddPnrnN1iLa47/mqv4v7vhURBd6u8GDipne/zWvV"
                    + "4/GLyl/z1sQn/NzEXdkfDHUbEXkLgA96hdr7uLusPP8HqrH44PZJJiAAAAAASUVORK5CYII=";

    private static Bitmap pawBitmap;

    /** 缓存每个 width 的 shader，避免每帧 new */
    private static final HashMap<Integer, Shader> BG_SHADERS = new HashMap<>();
    private static final HashMap<Integer, Shader> BORDER_SHADERS = new HashMap<>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) {
        if (!SYSTEMUI.equals(lpParam.packageName)) return;

        if (new File(OFF_FLAG).exists()) {
            log("skip: disabled by " + OFF_FLAG);
            return;
        }
        log("SystemUI loaded, installing hooks");

        hookSideGesture(lpParam.classLoader);
        hookCapsuleStroke(lpParam.classLoader);
        hookCapsuleView();
        hookHoleRing(lpParam.classLoader);
        hookFingerprintRing(lpParam.classLoader);
        hookFpShadow(lpParam.classLoader);
    }

    // ------------------------------------------------------------ 锁屏 / 屏下指纹圈

    private static final String FP_ICON =
            "com.oplus.systemui.biometrics.finger.udfps.OnScreenFingerprintIcon";
    private static final String FP_PRESSED =
            "com.oplus.systemui.biometrics.finger.udfps.OnScreenFingerprintPressedIcon";

    /** 挡掉指纹图标隐藏的次数，仅用于打日志节流 */
    private static int blocked;

    /**
     * 指纹圈是 ImageView 贴的位图（可能还是逐帧动画），onDraw 继承自 ImageView 钩不住。
     * 这里钩 ImageView.setImageDrawable：命中这两个视图就把 drawable 包成 FpRing，
     * 由它在同一块画布上画我们的粒子光带。
     */
    private void hookFingerprintRing(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(android.widget.ImageView.class, "setImageDrawable",
                    android.graphics.drawable.Drawable.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Object o = p.thisObject;
                                if (!(o instanceof android.widget.ImageView)) return;
                                String cn = o.getClass().getName();
                                android.widget.ImageView img = (android.widget.ImageView) o;
                                // 「指纹阴影」两层是朴素 ImageView，不走黑白名单，会在锁屏上
                                // 周期性亮成一团实心绿光。它一换图就说明要显示了，直接把图吃掉。
                                if ("android.widget.ImageView".equals(cn)) {
                                    if (img.getDrawable() != null && isFpShadowSibling(img)) {
                                        img.setImageDrawable(null);
                                        img.setVisibility(android.view.View.GONE);
                                    }
                                    return;
                                }
                                if (!FP_ICON.equals(cn) && !FP_PRESSED.equals(cn)) return;
                                android.widget.ImageView v = img;
                                android.graphics.drawable.Drawable d = v.getDrawable();
                                // ColorOS 会周期性把图标的图清成 null（省电/隐藏逻辑），
                                // 那一瞬间我们的圈就没了 —— 用户看到的就是「一闪一闪」。
                                // 特效开着时把上一次的光圈补回去。
                                if (d == null) {
                                    if (lastRing != null
                                            && Prefs.b(Prefs.FP_RING, Prefs.DEF_FP_RING)) {
                                        v.setImageDrawable(lastRing);
                                    }
                                    return;
                                }
                                if (d == null || d instanceof FpRing) return;
                                // 指纹圈位图只有一百多像素；按压动画那套是 760 的整图，也是实心绿圆，
                                // 一起包掉才不会闪一下。整屏（>800）的淡出图仍然不包，
                                // 否则解锁后会在桌面上留下一圈巨大光带。
                                int iw = d.getIntrinsicWidth();
                                int ih = d.getIntrinsicHeight();
                                log("fp ring seen: " + cn + " " + iw + "x" + ih);
                                if (iw <= 0 || iw > 800 || ih > 800) return;
                                v.setImageDrawable(new FpRing(d,
                                        v.getResources().getDisplayMetrics().density));
                                lastRing = v.getDrawable();
                                log("fp ring wrapped: " + cn);
                                fpIconRef = v;
                                startShadowKeeper(v);
                                // 同一个窗口里还有两层「指纹阴影」（fpIconShadow / ShadowOther），
                                // 是 ColorOS 用来炫一下的实心光斑，会周期性亮起来 —— 和我们的圈
                                // 叠在一起就是用户看到的「一闪一闪」。把它们藏掉。
                                hideShadowSiblings(v);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("fp ring hook ok");
        } catch (Throwable t) {
            log("fp ring hook failed: " + t);
        }
        // ColorOS 的 OnScreenFingerprintUiMech 有个 mHideIconRunnable，空闲几秒就把指纹图标
        // setVisibility(INVISIBLE) 省电，我们的圈画在它身上就跟着一起消失 → 看起来「一闪一闪」。
        // 锁屏 + 亮屏期间把这几次隐藏挡掉；解锁后不再拦，避免圈残留在桌面。
        try {
            Class<?> icon = Class.forName(FP_ICON, false, cl);
            XC_MethodHook guard = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    guardHide(p);
                }
            };
            // mech 走的是两参重载 setVisibility(int, String)，一参版由它内部调用
            try {
                XposedHelpers.findAndHookMethod(icon, "setVisibility", int.class,
                        String.class, guard);
            } catch (Throwable t) {
                log("fp guard 2-arg failed: " + t);
            }
            try {
                XposedHelpers.findAndHookMethod(icon, "setVisibility", int.class, guard);
            } catch (Throwable t) {
                log("fp guard 1-arg failed: " + t);
            }
            log("fp hide guard ok");
        } catch (Throwable t) {
            log("fp hide guard failed: " + t);
        }
    }

    /**
     * 隐藏指纹窗口里的阴影图层：fpIconShadow(kgd_osfingerprint_shadow_icon) /
     * fpIconShadowOther(kgd_fingerprint_shadow)。它们是整窗大小的实心光斑，
     * 系统会周期性把它们亮起来当作提示，看起来就是指纹处一团绿光闪一下。
     * 只保留指纹图标本身（我们的特效圈画在它身上）。
     */
    private static void hideShadowSiblings(android.view.View icon) {
        try {
            android.view.ViewParent vp = icon.getParent();
            if (!(vp instanceof android.view.ViewGroup)) return;
            android.view.ViewGroup g = (android.view.ViewGroup) vp;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View c = g.getChildAt(i);
                if (c == icon || !(c instanceof android.widget.ImageView)) continue;
                // 阴影层就是朴素 ImageView；按压图标是 OnScreenFingerprintPressedIcon，要留着
                if (!"android.widget.ImageView".equals(c.getClass().getName())) continue;
                c.setVisibility(android.view.View.GONE);
                // 它也可能是靠 alpha / 动画被“点亮”的，一并压死
                c.setAlpha(0f);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 锁屏亮屏期间挡掉指纹图标被隐藏（省电逻辑），否则我们的圈会跟着一闪一闪 */
    private static void guardHide(XC_MethodHook.MethodHookParam p) {
        try {
            int vis = (Integer) p.args[0];
            if (vis == android.view.View.VISIBLE) return;
            if (!Prefs.b(Prefs.FP_RING, Prefs.DEF_FP_RING)) return;
            final android.view.View v = (android.view.View) p.thisObject;
            final android.content.Context ctx = v.getContext();
            android.app.KeyguardManager km = (android.app.KeyguardManager)
                    ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE);
            android.os.PowerManager pm = (android.os.PowerManager)
                    ctx.getSystemService(android.content.Context.POWER_SERVICE);
            if (km == null || !km.isKeyguardLocked()) {
                return;
            }
            p.args[0] = android.view.View.VISIBLE;
            if (blocked++ % 20 == 0) log("fp hide blocked");
            // 万一这其实是解锁时的隐藏，500ms 后自己收尾，别在桌面留圈
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                android.app.KeyguardManager k2 = (android.app.KeyguardManager)
                                        ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE);
                                if (k2 != null && !k2.isKeyguardLocked()) {
                                    v.setVisibility(android.view.View.INVISIBLE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 500);
        } catch (Throwable ignored) {
        }
    }
    private static final boolean VLOG = false;

    /**
     * 阴影层是在系统每次 updateFpIconShadow 时又被 setVisibility(VISIBLE) 亮起来的，
     * 所以光在 wrap 时藏一次不够，得在它每次要显示的时候都拦住。
     */
    /**
     * 指纹按压图标：它的图是 setImageResource 设进去的（绕过 setImageDrawable 包装），
     * 而且靠平移/缩放/alpha 做动画，不一定走 setVisibility，所以单独盯住它。
     * 它画出来是一团实心绿圆，和我们的圈叠在一起就会闪。
     */
    private static volatile android.view.View pressedIcon;

    private void probePressedIcon(ClassLoader cl) {
        try {
            Class<?> c = Class.forName(FP_PRESSED, false, cl);
            XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        pressedIcon = (android.view.View) p.thisObject;
                        log("pressed icon hooked");
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            log("pressed icon hook failed: " + t);
        }
    }

    private void hookFpShadow(ClassLoader cl) {
        probePressedIcon(cl);
        try {
            // 注意：ImageView 没有覆写 setVisibility，调用点解到的是 View.setVisibility，
            // 钩 ImageView 上的同名方法永远不会触发（之前就踩过这个坑）。
            XposedHelpers.findAndHookMethod(android.view.View.class, "setVisibility",
                    int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if ((Integer) p.args[0] == android.view.View.GONE) return;
                                Object o = p.thisObject;
                                if (!(o instanceof android.widget.ImageView)) return;
                                if (!Prefs.b(Prefs.FP_RING, Prefs.DEF_FP_RING)) return;
                                if (FP_PRESSED.equals(o.getClass().getName())) {
                                    // 按压帧动图（kgd_onscreen_fingerprint_icon_pressed_full_green 等）
                                    // 是一团实心绿圆，系统会在锁屏上周期性点亮它当提示，
                                    // 叠在我们的圈上就是「一闪一闪」。特效开着时一律不让它出现。
                                    p.args[0] = android.view.View.GONE;
                                    return;
                                }
                                if (!"android.widget.ImageView".equals(o.getClass().getName())) return;
                                android.view.View v = (android.view.View) o;
                                if (!isFpShadowSibling(v)) return;
                                p.args[0] = android.view.View.GONE;
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("fp shadow guard ok");
        } catch (Throwable t) {
            log("fp shadow guard failed: " + t);
        }
    }

    /** 最近一次包好的光圈，系统把图清空时用它补回来 */
    private static volatile android.graphics.drawable.Drawable lastRing;
    private static volatile android.view.View fpIconRef;

    /**
     * 时不时再压一次阴影层：系统会用动画把它的 alpha 抬回来。
     * 顺带把按压图标按住（它是一团实心绿圆）。
     */
    private static boolean keepAliveStarted;

    private static void startShadowKeeper(final android.view.View icon) {
        if (keepAliveStarted) return;
        keepAliveStarted = true;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Prefs.b(Prefs.FP_RING, Prefs.DEF_FP_RING)) {
                        android.view.ViewParent vp = icon.getParent();
                        if (vp instanceof android.view.ViewGroup) {
                            android.view.ViewGroup g = (android.view.ViewGroup) vp;
                            for (int i = 0; i < g.getChildCount(); i++) {
                                android.view.View c = g.getChildAt(i);
                                if ("android.widget.ImageView".equals(c.getClass().getName())) {
                                    if (c.getAlpha() != 0f) c.setAlpha(0f);
                                    if (c.getVisibility() != android.view.View.GONE) {
                                        c.setVisibility(android.view.View.GONE);
                                    }
                                }
                            }
                        }
                        android.view.View pi = pressedIcon;
                        if (pi != null && pi.getAlpha() != 0f) pi.setAlpha(0f);
                    }
                } catch (Throwable ignored) {
                }
                h.postDelayed(this, 1000);
            }
        }, 1000);
    }

    /**
     * 判断某个朴素 ImageView 是不是指纹窗口里的「阴影」层：
     * 它的父容器里必须躺着指纹图标本人。
     */
    private static boolean isFpShadowSibling(android.view.View v) {
        try {
            android.view.ViewParent vp = v.getParent();
            if (!(vp instanceof android.view.ViewGroup)) return false;
            android.view.ViewGroup g = (android.view.ViewGroup) vp;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View c = g.getChildAt(i);
                if (c != null && c != v && FP_ICON.equals(c.getClass().getName())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    

    // ------------------------------------------------------------ 状态栏灵动岛外圈（Flutter 内容只能套圈）
    // ------------------------------------------------------------ 状态栏灵动岛描边（插件里的原生 View）

    /**
     * 状态栏/锁屏状态栏的小岛不是 Flutter 画的，是 SystemUIPlugin.apk 里的原生 View：
     * com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleView
     * 它的描边 = foreground GradientDrawable.setStroke(w, p)，p 是字段里的颜色。
     * 插件类由 DexClassLoader 动态加载，只能等 loadClass 那一刻再下钩子。
     */

    /** 等 SystemUI 进程的 Application 起来，再在摄像头孔上挂独立小窗画光圈 */
    private void hookHoleRing(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("android.app.Instrumentation", cl,
                    "callApplicationOnCreate", android.app.Application.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                android.app.Application app = (android.app.Application) param.args[0];
                                Glow.installHoleRing(app.getApplicationContext());
                                installPrefsSync(app.getApplicationContext());
                                try {
                                    AutoInvert.install(cl, app.getApplicationContext());
                                } catch (Throwable t) {
                                    log("autoinvert init failed: " + t);
                                }
                                log("hole ring installer scheduled");
                            } catch (Throwable t) {
                                log("hole ring init failed: " + t);
                            }
                        }
                    });
        } catch (Throwable t) {
            log("hole ring hook failed: " + t);
        }
    }
    /** 设置页改动 → 广播到 SystemUI，绕开本机上不可靠的 XSharedPreferences.reload */
    private void installPrefsSync(android.content.Context ctx) {
        try {
            android.content.IntentFilter f =
                    new android.content.IntentFilter(SettingsActivity.SYNC_ACTION);
            ctx.registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context c, android.content.Intent in) {
                    Prefs.applySnapshot(in.getExtras());
                }
            }, f, android.content.Context.RECEIVER_EXPORTED);
            log("prefs sync receiver ok");
        } catch (Throwable t) {
            log("prefs sync receiver failed: " + t);
        }
    }

    private void hookCapsuleView() {
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object arg = param.args[0];
                        if (!CAPSULE_VIEW.equals(arg)) return;
                        Object res = param.getResult();
                        if (res instanceof Class) {
                            installCapsuleViewHooks((Class<?>) res);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            log("capsule view watcher ok");
        } catch (Throwable t) {
            log("capsule view watcher failed: " + t);
        }
    }

    private static boolean capsuleViewHooked;
    private static final int CAPSULE_STROKE_SOFT = 0x8CFF6FB8;
    private static boolean glowErrLogged;

    private static synchronized void installCapsuleViewHooks(Class<?> cls) {
        if (capsuleViewHooked) return;
        capsuleViewHooked = true;
        try {
            // b(float darkIntensity)：亮/暗判定后设置描边，暗 0.13 以上会把描边设为 0
            XposedHelpers.findAndHookMethod(cls, "b", float.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    forceCapsuleStroke((View) param.thisObject);
                }
            });

            // 光晕完全不碰状态栏视图树：只记录胶囊几何，绘制交给独立小窗
            XC_MethodHook geom = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Glow.registerCapsule((View) param.thisObject);
                    } catch (Throwable ignored) {
                    }
                }
            };
            try {
                XposedHelpers.findAndHookMethod(cls, "onLayout", boolean.class,
                        int.class, int.class, int.class, int.class, geom);
            } catch (Throwable ignored) {
            }
            try {
                XposedHelpers.findAndHookMethod(cls, "onAttachedToWindow", geom);
            } catch (Throwable ignored) {
            }
            try {
                XposedHelpers.findAndHookMethod(cls, "onDetachedFromWindow", geom);
            } catch (Throwable ignored) {
            }
            log("capsule view hook ok: " + cls.getName());
        } catch (Throwable t) {
            log("capsule view hook failed: " + t);
        }
    }

    static void refreshCapsuleStroke(View v) {
        forceCapsuleStroke(v);
    }

    private static void forceCapsuleStroke(View v) {
        try {
            XposedHelpers.setIntField(v, "p", Glow.COLOR);
            Drawable bg = v.getForeground();
            if (bg instanceof GradientDrawable) {
                int w = Math.round(CAPSULE_VIEW_STROKE_DP
                        * v.getResources().getDisplayMetrics().density);
                // 底色只留一丝，主要靠粒子发光
                ((GradientDrawable) bg).setStroke(w, 0x8C000000 | (Glow.COLOR & 0x00FFFFFF));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
/**
/**
     * 粒子光环：沿胶囊轮廓向内铺 30px 的粒子带。
     * 近边 0~15px 密且亮（堆出接近纯色的深粉），15~30px 迅速变暗消失。
     * 每颗粒子从内侧向外漂移，越靠近边越亮，越过边界即回收重来。
     */
    // ------------------------------------------------------------ 锁屏灵动岛流光边框

    /**
     * 锁屏岛的描边不是用 Paint 画的，而是一个 AGSL RuntimeShader（StrokeShader）：
     * uniforms 里 edgeArray[0..2] 是描边颜色、[3..6] 是 near/far 粗细、[7..8] 是两侧透明度、
     * [13] 是流光转动的角度（由 Thick/ThinStrokeAnimation 持续 setAngle 驱动）。
     * 所以只要把 setStrokeColor 的参数换掉，原有流光动画照旧，只是颜色变成粉色。
     */
    private void hookCapsuleStroke(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(STROKE_SHADER, false, cl);

            XposedHelpers.findAndHookMethod(cls, "setStrokeColor", int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.args[0] = CAPSULE_STROKE_COLOR;
                }
            });

            XposedHelpers.findAndHookMethod(cls, "setNearStrokeWidth", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    float v = (Float) param.args[0];
                    if (v < CAPSULE_NEAR_WIDTH) param.args[0] = CAPSULE_NEAR_WIDTH;
                }
            });

            XposedHelpers.findAndHookMethod(cls, "setFarStrokeWidth", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    float v = (Float) param.args[0];
                    if (v < CAPSULE_FAR_WIDTH) param.args[0] = CAPSULE_FAR_WIDTH;
                }
            });

            XposedHelpers.findAndHookMethod(cls, "setNearAlpha", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.args[0] = 1.0f;
                }
            });

            log("capsule stroke hook ok");
        } catch (Throwable t) {
            log("capsule stroke hook failed: " + t);
        }
    }

    // ------------------------------------------------------------ 侧滑返回

    private void hookSideGesture(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(SIDE_GESTURE_VIEW, false, cl);

            XposedBridge.hookAllConstructors(cls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        log("SideGestureNavView created, position="
                                + XposedHelpers.getIntField(param.thisObject, "position"));
                    } catch (Throwable ignored) {
                    }
                }
            });

            // 1) 换图标
            Method setBackIcon = XposedHelpers.findMethodExact(cls, "setBackIcon", Bitmap.class);
            XposedBridge.hookMethod(setBackIcon, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!Prefs.b(Prefs.SIDE_PAW, Prefs.DEF_SIDE_PAW)) return;
                        Bitmap original = (Bitmap) param.args[0];
                        if (original == null || original.isRecycled()) return;
                        Bitmap paw = getPawBitmap(original.getWidth());
                        if (paw != null) {
                            param.args[0] = paw;
                        }
                    } catch (Throwable t) {
                        log("setBackIcon hook error: " + t);
                    }
                }
            });

            // 2) 每帧给背景和描边套渐隐 shader
            Method onDraw = XposedHelpers.findMethodExact(cls, "onDraw", Canvas.class);
            XposedBridge.hookMethod(onDraw, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        applyGradient(param.thisObject);
                    } catch (Throwable ignored) {
                    }
                }
            });

            log("side gesture hook ok");
        } catch (Throwable t) {
            log("side gesture hook failed: " + t);
        }
    }

    private static void applyGradient(Object viewObj) {
        View v = (View) viewObj;
        int w = v.getWidth();
        if (w <= 0) return;

        // position: 0 = 左侧, 1 = 右侧（贴屏幕边的一侧不透明）
        int pos = XposedHelpers.getIntField(viewObj, "position");
        boolean left = pos == 0;

        Paint bezier = (Paint) XposedHelpers.getObjectField(viewObj, "bezierPaint");
        if (bezier != null && bezier.getShader() == null) {
            Shader s = BG_SHADERS.get(w);
            if (s == null) {
                s = new LinearGradient(
                        left ? 0 : w, 0,
                        left ? w : 0, 0,
                        BG_COLOR_EDGE, BG_COLOR_INNER,
                        Shader.TileMode.CLAMP);
                BG_SHADERS.put(w, s);
            }
            bezier.setShader(s);
            bezier.setAlpha(0);
        }

        Paint border = (Paint) XposedHelpers.getObjectField(viewObj, "borderPaint");
        if (border != null && border.getShader() == null) {
            Shader s = BORDER_SHADERS.get(w);
            if (s == null) {
                s = new LinearGradient(
                        left ? 0 : w, 0,
                        left ? w : 0, 0,
                        BORDER_COLOR_EDGE, BORDER_COLOR_INNER,
                        Shader.TileMode.CLAMP);
                BORDER_SHADERS.put(w, s);
            }
            border.setShader(s);
            border.setAlpha(0);
        }
    }

    // ------------------------------------------------------------ 猫爪图标

    /** 猫爪占画布的比例：太大顶到边会被裁，0.92 视觉上刚好比原来大一圈 */
    private static final float PAW_FILL = 1.0f;
    private static android.graphics.Rect pawSrc;
    private static int pawCachedSize;
    private static Bitmap pawScaled;

    private static synchronized Bitmap getPawBitmap(int size) {
        if (pawBitmap == null || pawBitmap.isRecycled()) {
            try {
                byte[] data = Base64.decode(PAW_B64, Base64.NO_WRAP);
                pawBitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                pawSrc = alphaBounds(pawBitmap);
            } catch (Throwable t) {
                log("paw decode failed: " + t);
            }
        }
        if (pawBitmap == null) return null;
        int s = size > 0 ? size : pawBitmap.getWidth();
        if (pawScaled != null && !pawScaled.isRecycled() && pawCachedSize == s) {
            return pawScaled;
        }
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setFilterBitmap(true);
        if (pawSrc == null || pawSrc.width() <= 0 || pawSrc.height() <= 0) {
            c.drawBitmap(pawBitmap, null, new Rect(0, 0, s, s), p);
        } else {
            // 按主体外框等比放大到画布的 92%，丢掉透明留白
            float avail = s * PAW_FILL;
            float scale = Math.min(avail / pawSrc.width(), avail / pawSrc.height());
            float dw = pawSrc.width() * scale;
            float dh = pawSrc.height() * scale;
            float left = (s - dw) / 2f;
            float top = (s - dh) / 2f;
            c.drawBitmap(pawBitmap, pawSrc,
                    new RectF(left, top, left + dw, top + dh), p);
        }
        pawScaled = out;
        pawCachedSize = s;
        return out;
    }

    /** 计算位图里非透明像素的外框 */
    private static android.graphics.Rect alphaBounds(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            bmp.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 12) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return null;
        return new android.graphics.Rect(minX, minY, maxX + 1, maxY + 1);
    }
    // ------------------------------------------------------------ 日志

    private static void log(String msg) {
        XposedBridge.log(TAG + ": " + msg);
    }
}





















