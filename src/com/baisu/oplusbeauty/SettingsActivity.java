package com.baisu.oplusbeauty;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** 可视化设置页：全部开关与参数即时写入，SystemUI 侧 1 秒内生效。 */
public class SettingsActivity extends Activity {
    public static final String SYNC_ACTION = "com.baisu.oplusbeauty.SYNC";
    private SharedPreferences sp;

    private static final int BG = 0xFFF4F5F7;
    private static final int CARD = 0xFFFFFFFF;
    private static final int TEXT = 0xFF1A1A1A;
    private static final int SUB = 0xFF8A8A8E;
    private static final int ACCENT = 0xFF2AA45A;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = Prefs.open(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setText("OplusBeauty");
        title.setTextSize(26);
        title.setTextColor(TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("ColorOS 16 状态栏美化　·　改动即时生效");
        sub.setTextSize(13);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        // ---------------- 侧滑返回
        LinearLayout g1 = card(root);
        sectionTitle(g1, "侧滑返回");
        switchRow(g1, "猫爪图标", "返回手势跟手图标换成粉色猫爪", Prefs.SIDE_PAW, Prefs.DEF_SIDE_PAW);
        hint(g1, "关掉即恢复系统原箭头");


        // ---------------- 状态栏光环
        LinearLayout g2 = card(root);
        sectionTitle(g2, "状态栏光环");
        switchRow(g2, "启用光晕", "灵动岛与摄像头孔外圈发光", Prefs.GLOW_ON, Prefs.DEF_GLOW_ON);
        switchRow(g2, "粒子", "轮廓上漂浮的极细光点", Prefs.PARTICLES, Prefs.DEF_PARTICLES);

        final TextView spreadVal = new TextView(this);
        seekRow(g2, "光带宽度", spreadVal, 4, 18, Prefs.SPREAD_DP, Prefs.DEF_SPREAD_DP, "dp");

        final TextView scaleVal = new TextView(this);
        seekRow(g2, "孔环大小", scaleVal, 90, 160, Prefs.HOLE_SCALE, Prefs.DEF_HOLE_SCALE, "%");

        final TextView dxVal = new TextView(this);
        seekRow(g2, "左右偏移", dxVal, -20, 20, Prefs.HOLE_DX, 0, "dp");
        final TextView dyVal = new TextView(this);
        seekRow(g2, "上下偏移", dyVal, -20, 20, Prefs.HOLE_DY, 0, "dp");

        hint(g2, "光带越宽，外扩越明显；孔环大小跟随摄像头挖孔直径；"
                + "偏移按 dp 微调，正值往右/往下，对上摄像头黑孔就行");

        // ---------------- 动效节奏
        LinearLayout g2c = card(root);
        sectionTitle(g2c, "动效节奏");
        final TextView breathVal = new TextView(this);
        seekRow(g2c, "呼吸速度", breathVal, 40, 250, Prefs.BREATH_PCT, Prefs.DEF_BREATH_PCT, "%");
        final TextView pspdVal = new TextView(this);
        seekRow(g2c, "粒子速度", pspdVal, 0, 300, Prefs.PART_SPEED_PCT, Prefs.DEF_PART_SPEED_PCT, "%");
        final TextView flickVal = new TextView(this);
        seekRow(g2c, "粒子闪烁", flickVal, 0, 300, Prefs.PART_FLICKER_PCT, Prefs.DEF_PART_FLICKER_PCT, "%");
        hint(g2c, "100% 为默认；呼吸调高更急促，粒子速度 0 则固定在轮廓上只闪烁");

        // ---------------- 锁屏指纹
        LinearLayout g2b = card(root);
        sectionTitle(g2b, "锁屏指纹");
        switchRow(g2b, "指纹圈特效", "锁屏和屏下指纹圈换成同款粒子光带", Prefs.FP_RING, Prefs.DEF_FP_RING);
        hint(g2b, "配色与状态色同上");

// ---------------- 颜色（按状态分别取色）
        LinearLayout g3 = card(root);
        sectionTitle(g3, "颜色");
        switchRow(g3, "跟随状态自动变色", "充电 / 省电 / 低电量 各自一个颜色", Prefs.COLOR_AUTO, Prefs.DEF_COLOR_AUTO);
        colorRow(g3, "默认状态", Prefs.COLOR_NORMAL, Prefs.DEF_COLOR_NORMAL);
        colorRow(g3, "充电中", Prefs.COLOR_CHARGING, Prefs.DEF_COLOR_CHARGING);
        colorRow(g3, "低电量（≤20%）", Prefs.COLOR_LOW, Prefs.DEF_COLOR_LOW);
        colorRow(g3, "省电模式", Prefs.COLOR_SAVE, Prefs.DEF_COLOR_SAVE);
        hint(g3, "同时满足多个条件时优先级：充电 > 省电模式 > 低电量 > 默认；关掉自动变色则一直用默认状态的颜色");

        TextView foot = new TextView(this);
        foot.setText("设置写在模块自身的 SharedPreferences 里，SystemUI 侧每 0.5 秒读一次，"
                + "所以改完不用重启，最多 1 秒就能看到变化。");
        foot.setTextSize(12);
        foot.setTextColor(SUB);
        foot.setPadding(0, dp(18), 0, 0);
        root.addView(foot);

        syncToSystemUI();
        setContentView(scroll);
    }

    // ------------------------------------------------------------ UI 小工具

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(18));
        card.setBackground(bg);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(card, lp);
        return card;
    }

    private void sectionTitle(LinearLayout card, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(ACCENT);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, 0, 0, dp(6));
        card.addView(t);
    }

    private void hint(LinearLayout card, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(SUB);
        t.setPadding(0, dp(4), 0, 0);
        card.addView(t);
    }

    private void switchRow(LinearLayout card, String title, String desc,
                           final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(texts, tlp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTextColor(TEXT);
        texts.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(SUB);
        d.setPadding(0, dp(2), dp(8), 0);
        texts.addView(d);

        Switch sw = new Switch(this);
        sw.setChecked(sp.getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                put(key, isChecked);
            }
        });
        row.addView(sw);
        card.addView(row);
    }

    private void seekRow(LinearLayout card, String title, final TextView valueView,
                         final int min, final int max, final String key,
                         final int def, final String unit) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setPadding(0, dp(12), 0, 0);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTextColor(TEXT);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

        final int init = sp.getInt(key, def);
        valueView.setText(init + unit);
        valueView.setTextSize(15);
        valueView.setTextColor(ACCENT);
        valueView.setGravity(Gravity.END);
        head.addView(valueView);
        card.addView(head);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, init - min)));
        sb.setPadding(0, dp(6), 0, 0);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                valueView.setText(v + unit);
                if (fromUser) put(key, v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        card.addView(sb);
    }

    private void colorRow(LinearLayout card, final String title, final String key, final int def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTextColor(TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

        final View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(sp.getInt(key, def) | 0xFF000000);
        dot.setBackground(dg);
        row.addView(dot, new LinearLayout.LayoutParams(dp(28), dp(28)));

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showColorDialog(title, key, def, dot);
            }
        });
        card.addView(row);
    }

    /** 取色对话框：预设色 + RGB 滑杆，点"确定"才写入 */
    private void showColorDialog(String title, final String key, int def, final View dot) {
        final int[] cur = {sp.getInt(key, def) | 0xFF000000};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(6));

        final View preview = new View(this);
        GradientDrawable pv = new GradientDrawable();
        pv.setShape(GradientDrawable.OVAL);
        pv.setColor(cur[0]);
        preview.setBackground(pv);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(56), dp(56));
        plp.bottomMargin = dp(10);
        box.addView(preview, plp);

        final SeekBar[] sbs = new SeekBar[3];
        final TextView[] vals = new TextView[3];
        final int[] shifts = {16, 8, 0};

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] presets = {0xFFFF3B5C, 0xFFFF8A3D, 0xFFFFD24A, 0xFF39FF8E,
                0xFF00E5FF, 0xFF4A7BFF, 0xFFB45CFF, 0xFFFF5CC8, 0xFFFFFFFF};
        for (final int pc : presets) {
            View d = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(0xFF000000 | pc);
            d.setBackground(dg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(24), dp(24));
            lp.rightMargin = dp(7);
            d.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cur[0] = 0xFF000000 | pc;
                    refreshSwatch(preview, cur[0]);
                    for (int k = 0; k < 3; k++) {
                        if (sbs[k] == null) continue;
                        int vv = (cur[0] >> shifts[k]) & 0xFF;
                        sbs[k].setProgress(vv);
                        vals[k].setText(String.valueOf(vv));
                    }
                }
            });
            swRow.addView(d, lp);
        }
        box.addView(swRow);

        String[] chans = {"R", "G", "B"};
        for (int c = 0; c < 3; c++) {
            final int shift = shifts[c];
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setPadding(0, dp(8), 0, 0);
            TextView lab = new TextView(this);
            lab.setText(chans[c]);
            lab.setTextSize(15);
            lab.setTextColor(TEXT);
            head.addView(lab, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView val = new TextView(this);
            val.setText(String.valueOf((cur[0] >> shift) & 0xFF));
            val.setTextSize(15);
            val.setTextColor(ACCENT);
            head.addView(val);
            box.addView(head);

            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress((cur[0] >> shift) & 0xFF);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    val.setText(String.valueOf(progress));
                    int cc = (cur[0] & ~(0xFF << shift)) | (progress << shift);
                    cur[0] = cc;
                    refreshSwatch(preview, cc);
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                }
            });
            box.addView(sb);
            sbs[c] = sb;
            vals[c] = val;
        }

        new android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        put(key, cur[0]);
                        refreshSwatch(dot, cur[0]);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void refreshSwatch(View v, int color) {
        if (v.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) v.getBackground()).setColor(color);
        }
    }

    /** 设置页改动 → 广播到 SystemUI，绕开本机上不可靠的 XSharedPreferences.reload */
    private void syncToSystemUI() {
        try {
            android.os.Bundle b = new android.os.Bundle();
            b.putBoolean(Prefs.SIDE_PAW, sp.getBoolean(Prefs.SIDE_PAW, Prefs.DEF_SIDE_PAW));
            b.putBoolean(Prefs.GLOW_ON, sp.getBoolean(Prefs.GLOW_ON, Prefs.DEF_GLOW_ON));
            b.putBoolean(Prefs.PARTICLES, sp.getBoolean(Prefs.PARTICLES, Prefs.DEF_PARTICLES));
            b.putBoolean(Prefs.FP_RING, sp.getBoolean(Prefs.FP_RING, Prefs.DEF_FP_RING));
            b.putInt(Prefs.SPREAD_DP, sp.getInt(Prefs.SPREAD_DP, Prefs.DEF_SPREAD_DP));
            b.putInt(Prefs.HOLE_SCALE, sp.getInt(Prefs.HOLE_SCALE, Prefs.DEF_HOLE_SCALE));
            b.putInt(Prefs.HOLE_DX, sp.getInt(Prefs.HOLE_DX, 0));
            b.putInt(Prefs.HOLE_DY, sp.getInt(Prefs.HOLE_DY, 0));
            b.putBoolean(Prefs.COLOR_AUTO, sp.getBoolean(Prefs.COLOR_AUTO, Prefs.DEF_COLOR_AUTO));
            b.putInt(Prefs.COLOR_NORMAL, sp.getInt(Prefs.COLOR_NORMAL, Prefs.DEF_COLOR_NORMAL));
            b.putInt(Prefs.COLOR_CHARGING, sp.getInt(Prefs.COLOR_CHARGING, Prefs.DEF_COLOR_CHARGING));
            b.putInt(Prefs.COLOR_LOW, sp.getInt(Prefs.COLOR_LOW, Prefs.DEF_COLOR_LOW));
            b.putInt(Prefs.COLOR_SAVE, sp.getInt(Prefs.COLOR_SAVE, Prefs.DEF_COLOR_SAVE));
            b.putInt(Prefs.BREATH_PCT, sp.getInt(Prefs.BREATH_PCT, Prefs.DEF_BREATH_PCT));
            b.putInt(Prefs.PART_SPEED_PCT, sp.getInt(Prefs.PART_SPEED_PCT, Prefs.DEF_PART_SPEED_PCT));
            b.putInt(Prefs.PART_FLICKER_PCT, sp.getInt(Prefs.PART_FLICKER_PCT, Prefs.DEF_PART_FLICKER_PCT));
            android.content.Intent i = new android.content.Intent(SYNC_ACTION);
            i.setPackage("com.android.systemui");
            i.putExtras(b);
            sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    private void put(String key, Object value) {
        SharedPreferences.Editor e = sp.edit();
        if (value instanceof Boolean) e.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) e.putInt(key, (Integer) value);
        e.apply();
        syncToSystemUI();
    }
}



