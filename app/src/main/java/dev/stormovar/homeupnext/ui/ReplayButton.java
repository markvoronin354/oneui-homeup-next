package dev.stormovar.homeupnext.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/**
 * Replay button in a Material 3 Expressive "cookie" shape (a scalloped circle). It squishes when
 * pressed and spins a little on a spring when tapped.
 */
public final class ReplayButton extends View {

    private static final int LOBES = 9;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path(), glyph = new Path();
    private final M3.Value press, spin;
    private final int fill, ink;
    private float turns;

    public ReplayButton(Context c, int fill, int ink) {
        super(c);
        this.fill = fill;
        this.ink = ink;
        press = new M3.Value(this, 0f, M3.FAST_SPATIAL_DAMPING, M3.FAST_SPATIAL_STIFFNESS);
        spin = new M3.Value(this, 0f, 0.55f, 260f);
        setContentDescription("Replay preview");
        setClickable(true);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int s = Math.round(M3.dp(getContext(), 56));
        setMeasuredDimension(s, s);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                press.animateTo(1f);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                press.animateTo(0f);
                break;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        turns += 1f;
        spin.animateTo(turns);
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float scale = 1f - 0.1f * press.current;
        float r = Math.min(w, h) / 2f * scale;
        float depth = 0.07f + 0.05f * press.current; // deeper scallops while pressed
        float rot = (float) (spin.current * Math.PI * 2 / LOBES);

        shape.reset();
        int n = 144;
        for (int i = 0; i <= n; i++) {
            double a = i * 2 * Math.PI / n;
            double rr = r * (1 - depth + depth * Math.cos(LOBES * (a - rot)));
            float x = (float) (cx + rr * Math.cos(a)), y = (float) (cy + rr * Math.sin(a));
            if (i == 0) shape.moveTo(x, y);
            else shape.lineTo(x, y);
        }
        shape.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        c.drawPath(shape, paint);

        // Play triangle with soft corners.
        float g = r * 0.38f;
        glyph.reset();
        glyph.moveTo(cx - g * 0.55f, cy - g * 0.8f);
        glyph.lineTo(cx + g * 0.85f, cy);
        glyph.lineTo(cx - g * 0.55f, cy + g * 0.8f);
        glyph.close();
        paint.setColor(ink);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(M3.dp(getContext(), 3));
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        c.drawPath(glyph, paint);
    }
}
