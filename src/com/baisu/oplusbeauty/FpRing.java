package com.baisu.oplusbeauty;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

/**
 * 锁屏 / 屏下指纹圈的替换层。
 *
 * 原生指纹圈是 ImageView 贴的位图（有时是逐帧动画），onDraw 是继承自 ImageView 的，
 * 钩不住。所以这里把位图整个包一层 Drawable：开着特效时只画我们的粒子光带，
 * 关掉时原样交回给原生位图。
 *
 * 注意：ColorOS 的 OnScreenFingerprintUiMech 会周期性 setVisibility(INVISIBLE)（省电），
 * 那一瞬间整个圈会消失，看起来就是「一闪一闪」。这个隐藏由 HookEntry 里的
 * setVisibility 钩子在锁屏期间挡掉，这里只负责按 60fps 稳稳地画。
 */
class FpRing extends Drawable {

    private static final Handler H = new Handler(Looper.getMainLooper());

    private final Drawable inner;
    private final float density;
    private boolean pending;
    private int nDraw;

    private void schedule(long delay) {
        if (pending) return;
        pending = true;
        H.postDelayed(tick, delay);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            pending = false;
            Callback cb = getCallback();
            if (cb != null) cb.invalidateDrawable(FpRing.this);
        }
    };

    FpRing(Drawable inner, float density) {
        this.inner = inner;
        this.density = density;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        // 只处理指纹圈这个尺寸的画布；整屏的（按压 / 淡出整屏图）原样交给原生
        if (b.width() <= 8 || b.height() <= 8 || b.width() > 520 || b.height() > 520) {
            if (inner != null) inner.draw(canvas);
            return;
        }
        if (!Prefs.b(Prefs.FP_RING, Prefs.DEF_FP_RING)) {
            if (inner != null) {
                inner.setBounds(b);
                inner.draw(canvas);
            }
            return;
        }
        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        // 位图四周留白：实测原生描边只占位图约 59%，取同比例才能跟原来一样大
        float r = Math.min(b.width(), b.height()) / 2f * 0.52f;
        Glow.draw(canvas, cx, cy, r, r, density, System.nanoTime() / 1e9f, 1f, 1.5f, 1f, 1f);
        // 粒子亮度的微光在缓慢流动，按 30fps 重绘；只让 drawable 自己失效，不整屏刷
        if (getCallback() != null) schedule(33);
    }

    @Override
    public void setBounds(int left, int top, int right, int bottom) {
        super.setBounds(left, top, right, bottom);
        if (inner != null) inner.setBounds(left, top, right, bottom);
    }

    @Override
    public int getIntrinsicWidth() {
        return inner == null ? -1 : inner.getIntrinsicWidth();
    }

    @Override
    public int getIntrinsicHeight() {
        return inner == null ? -1 : inner.getIntrinsicHeight();
    }

    @Override
    public void setAlpha(int alpha) {
        if (inner != null) inner.setAlpha(alpha);
    }

    @Override
    public int getAlpha() {
        return inner == null ? 255 : inner.getAlpha();
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        if (inner != null) inner.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return android.graphics.PixelFormat.TRANSLUCENT;
    }
}

