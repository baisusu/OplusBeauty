package com.baisu.oplusbeauty;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 设置读写。
 * 设置页（本应用进程）用普通 SharedPreferences 写；
 * SystemUI 进程里用 XSharedPreferences 读（LSPosed 会代管文件访问），500ms 节流重载。
 */
public final class Prefs {
    public static final String NAME = "settings";

    public static final String SIDE_PAW = "side_paw";
    public static final String GLOW_ON = "glow_on";
    public static final String PARTICLES = "particles";
    public static final String SPREAD_DP = "spread_dp";
    public static final String HOLE_SCALE = "hole_scale";
    /** 状态栏文字按背景明暗自动反色 */
    public static final String AUTO_INVERT = "auto_invert";
    /** 0 跟随电池 1 红 2 绿 3 黄 4 自定义 */
    public static final String COLOR_MODE = "color_mode";
    public static final String FP_RING = "fp_ring";
    /** 自定义颜色（0xRRGGBB，高字节忽略） */
    public static final String COLOR_CUSTOM = "color_custom";
    /** 呼吸速度 %（40~250） */
    public static final String BREATH_PCT = "breath_pct";
    /** 粒子沿轮廓爬行速度 %（0~300） */
    public static final String PART_SPEED_PCT = "part_speed_pct";
    /** 粒子闪烁速度 %（0~300） */
    public static final String PART_FLICKER_PCT = "part_flicker_pct";
    /** 按状态自动变色 */
    public static final String COLOR_AUTO = "color_auto";
    /** 各状态颜色 */
    public static final String COLOR_NORMAL = "color_normal";
    public static final String COLOR_CHARGING = "color_charging";
    public static final String COLOR_LOW = "color_low";
    public static final String COLOR_SAVE = "color_save";

    public static final boolean DEF_SIDE_PAW = true;
    public static final boolean DEF_GLOW_ON = true;
    public static final boolean DEF_PARTICLES = true;
    public static final int DEF_SPREAD_DP = 9;
    public static final int DEF_HOLE_SCALE = 100;
    public static final boolean DEF_AUTO_INVERT = true;
    public static final int DEF_COLOR_MODE = 0;
    public static final boolean DEF_FP_RING = true;
    public static final int DEF_COLOR_CUSTOM = 0xFF39FF8E;
    public static final int DEF_BREATH_PCT = 100;
    public static final int DEF_PART_SPEED_PCT = 100;
    public static final int DEF_PART_FLICKER_PCT = 100;
    public static final boolean DEF_COLOR_AUTO = true;
    public static final int DEF_COLOR_NORMAL = 0xFFFF3B5C;
    public static final int DEF_COLOR_CHARGING = 0xFF39FF8E;
    public static final int DEF_COLOR_LOW = 0xFFFFD24A;
    public static final int DEF_COLOR_SAVE = 0xFF4A7BFF;

    private static de.robv.android.xposed.XSharedPreferences xp;
    private static long lastReload;

    /** 设置页广播过来的最新值：优先于 XSharedPreferences（后者在本机 LSPosed 上 reload 不生效） */
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> SNAP =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static void applySnapshot(android.os.Bundle b) {
        if (b == null) return;
        for (String k : b.keySet()) {
            Object v = b.get(k);
            if (v != null) SNAP.put(k, v);
        }
    }

    private Prefs() {
    }

    public static SharedPreferences open(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    private static void reloadIfNeeded() {
        try {
            if (xp == null) {
                xp = new de.robv.android.xposed.XSharedPreferences("com.baisu.oplusbeauty", NAME);
            }
            long now = System.currentTimeMillis();
            if (now - lastReload > 500) {
                xp.reload();
                lastReload = now;
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean b(String key, boolean def) {
        Object sv = SNAP.get(key);
        if (sv instanceof Boolean) return (Boolean) sv;
        reloadIfNeeded();
        try {
            return xp == null ? def : xp.getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static int i(String key, int def) {
        Object sv = SNAP.get(key);
        if (sv instanceof Integer) return (Integer) sv;
        reloadIfNeeded();
        try {
            return xp == null ? def : xp.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }
}



