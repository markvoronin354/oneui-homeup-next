package dev.stormovar.homeupnext.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;

/**
 * Material 3 Expressive slider: a thick rounded track split by a tall, thin handle with a gap on
 * each side, a stop dot at the end, and an optional mark at the default value. The handle
 * narrows while held and glides on a spring when you tap somewhere on the track.
 */
public final class M3Slider extends View {

    public interface Listener {
        void onChange(int progress);

        void onRelease();
    }

    private final M3.Colors col;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final float[] radii = new float[8];
    private final M3.Value frac, held;
    private final int slop;
    private int max = 100, progress, defaultProgress = -1;
    private Listener listener;
    private float downX, downY;
    private boolean dragging;

    public M3Slider(Context c, M3.Colors col) {
        super(c);
        this.col = col;
        frac = new M3.Value(this, 0f, M3.SPATIAL_DAMPING, 700f);
        held = new M3.Value(this, 0f, M3.EFFECTS_DAMPING, M3.EFFECTS_STIFFNESS);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setMax(int m) {
        max = Math.max(1, m);
    }

    public void setDefaultProgress(int p) {
        defaultProgress = p;
        invalidate();
    }

    public int getProgress() {
        return progress;
    }

    public void setProgress(int p, boolean animate) {
        progress = Math.max(0, Math.min(max, p));
        if (animate) frac.animateTo(progress / (float) max);
        else frac.snapTo(progress / (float) max);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(dp(48)));
    }

    private float pad() {
        return dp(4);
    }

    private int progressAt(float x) {
        float f = (x - pad()) / (getWidth() - 2 * pad());
        return Math.round(Math.max(0f, Math.min(1f, f)) * max);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragging = false;
                held.animateTo(1f);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) {
                    float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                    if (dx > slop && dx > dy) {
                        dragging = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        M3.tick(this);
                    }
                }
                if (dragging) {
                    update(progressAt(e.getX()));
                    frac.snapTo(progress / (float) max);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) update(progressAt(e.getX()));
                // Settle on the value actually chosen (it may have snapped).
                frac.animateTo(progress / (float) max);
                held.animateTo(0f);
                dragging = false;
                if (listener != null) listener.onRelease();
                return true;
            case MotionEvent.ACTION_CANCEL:
                held.animateTo(0f);
                frac.animateTo(progress / (float) max);
                dragging = false;
                return true;
        }
        return false;
    }

    private void update(int p) {
        if (p == progress) return;
        int old = progress;
        progress = p;
        if (listener != null) listener.onChange(p);
        if (progress == defaultProgress || old / 10 != progress / 10) M3.tick(this);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), pad = pad();
        float trackH = dp(16), cy = h / 2f, top = cy - trackH / 2f, bottom = cy + trackH / 2f;
        float x = pad + (w - 2 * pad) * frac.current;
        float handleW = dp(4) - dp(2) * held.current, gap = dp(6);
        float outer = trackH / 2f, inner = dp(2);
        float alphaMul = isEnabled() ? 1f : 0.38f;

        // Active part, left of the handle.
        float aEnd = x - handleW / 2f - gap;
        if (aEnd > pad + dp(1)) {
            r.set(pad, top, aEnd, bottom);
            setRadii(Math.min(outer, (aEnd - pad) / 2f), inner);
            fill(c, col.primary, alphaMul);
        }
        // Inactive part, right of the handle.
        float iStart = x + handleW / 2f + gap;
        if (iStart < w - pad - dp(1)) {
            r.set(iStart, top, w - pad, bottom);
            setRadii(inner, Math.min(outer, (w - pad - iStart) / 2f));
            fill(c, col.secondaryContainer, alphaMul);
            // Stop indicator.
            float sx = w - pad - outer;
            if (sx > iStart + dp(4)) {
                paint.setColor(M3.alpha(col.primary, alphaMul));
                c.drawCircle(sx, cy, dp(2), paint);
            }
        }
        // Default-value mark.
        if (defaultProgress >= 0) {
            float dx = pad + (w - 2 * pad) * defaultProgress / (float) max;
            if (Math.abs(dx - x) > handleW / 2f + gap + dp(3)) {
                boolean active = dx < x;
                paint.setColor(M3.alpha(active ? col.onPrimary : col.onSecondaryContainer, 0.9f * alphaMul));
                c.drawCircle(dx, cy, dp(2), paint);
            }
        }
        // Handle.
        float hh = dp(44);
        r.set(x - handleW / 2f, cy - hh / 2f, x + handleW / 2f, cy + hh / 2f);
        paint.setColor(M3.alpha(col.primary, alphaMul));
        c.drawRoundRect(r, handleW / 2f, handleW / 2f, paint);
    }

    private void setRadii(float left, float right) {
        radii[0] = radii[1] = radii[6] = radii[7] = left;
        radii[2] = radii[3] = radii[4] = radii[5] = right;
    }

    private void fill(Canvas c, int color, float a) {
        path.reset();
        path.addRoundRect(r, radii, Path.Direction.CW);
        paint.setColor(M3.alpha(color, (color >>> 24) / 255f * a));
        c.drawPath(path, paint);
    }

    private float dp(float v) {
        return M3.dp(getContext(), v);
    }
}
