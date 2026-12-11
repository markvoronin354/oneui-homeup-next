package dev.stormovar.homeupnext.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Material 3 Expressive switch: the thumb grows when it turns on, swells while pressed, and
 * slides on a bouncy spring. Drawn by hand so it needs no library.
 */
public final class M3Switch extends View {

    public interface Listener {
        void onChanged(boolean on);
    }

    private final M3.Colors col;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path check = new Path();
    private final RectF r = new RectF();
    private final M3.Value pos, press;
    private boolean on;
    private Listener listener;

    public M3Switch(Context c, M3.Colors col) {
        super(c);
        this.col = col;
        pos = new M3.Value(this, 0f, M3.FAST_SPATIAL_DAMPING, M3.FAST_SPATIAL_STIFFNESS);
        press = new M3.Value(this, 0f, M3.EFFECTS_DAMPING, M3.EFFECTS_STIFFNESS);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the row speaks for it
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public boolean isOn() {
        return on;
    }

    public void setOn(boolean v, boolean animate) {
        if (v == on && animate) return;
        on = v;
        if (animate) pos.animateTo(v ? 1f : 0f);
        else pos.snapTo(v ? 1f : 0f);
    }

    /** Called by the row that hosts the switch. */
    public void toggle() {
        setOn(!on, true);
        M3.haptic(this, on);
        if (listener != null) listener.onChanged(on);
    }

    public void setPressedLook(boolean p) {
        press.animateTo(p ? 1f : 0f);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(dp(52)), Math.round(dp(32)));
    }

    @Override
    protected void onDraw(Canvas c) {
        float p = pos.current, pr = press.current;
        float cp = Math.max(0f, Math.min(1f, p));
        float w = getWidth(), h = getHeight();

        // Track.
        r.set(0, 0, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(M3.mix(col.surfaceContainerHighest, col.primary, cp));
        c.drawRoundRect(r, h / 2f, h / 2f, paint);
        if (cp < 1f) {
            float sw = dp(2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setColor(M3.alpha(col.outline, 1f - cp));
            r.inset(sw / 2f, sw / 2f);
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
        }

        // Thumb: 16 dp off, 24 dp on, 28 dp pressed. Centre travels with a little overshoot.
        float d = dp(16) + (dp(24) - dp(16)) * cp;
        d += (dp(28) - d) * pr;
        float left = h / 2f, right = w - h / 2f;
        float cx = left + (right - left) * p, cy = h / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(M3.mix(col.outline, col.onPrimary, cp));
        c.drawCircle(cx, cy, d / 2f, paint);

        // Check mark grows in with the thumb.
        if (cp > 0.05f) {
            float s = dp(16) / 2f * cp;
            check.reset();
            check.moveTo(cx - s * 0.62f, cy + s * 0.02f);
            check.lineTo(cx - s * 0.18f, cy + s * 0.46f);
            check.lineTo(cx + s * 0.66f, cy - s * 0.44f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(dp(2));
            paint.setColor(M3.alpha(col.primary, cp));
            c.drawPath(check, paint);
        }
    }

    private float dp(float v) {
        return M3.dp(getContext(), v);
    }
}
