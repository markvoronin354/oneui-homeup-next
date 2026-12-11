package dev.stormovar.homeupnext.gravitation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.SensorManager;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

/** A mock home page of coloured icons running the same physics, for trying the settings. */
public class PreviewView extends View implements Choreographer.FrameCallback {
    private static final int COLS = 4, ROWS = 4;
    private static final int[] COLORS = {
            0xFF3E82F7, 0xFF34C759, 0xFFFF9F0A, 0xFFFF375F, 0xFFAF52DE, 0xFF5AC8FA, 0xFFFFD60A, 0xFF30D158,
            0xFFFF6482, 0xFF64D2FF, 0xFFBF5AF2, 0xFFFF453A, 0xFF0A84FF, 0xFFFFCC00, 0xFF8E8E93, 0xFF32ADE6,
    };
    private static final String LETTERS = "PMCSGWNFTKBHLYQR";

    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Physics world;
    private Prefs prefs = new Prefs();
    private boolean active, attached;
    private float settle = 0f; // 1 = at physics position, animates to 0 on restore
    private long lastFrame;
    private float sx, sy = SensorManager.GRAVITY_EARTH;
    private int rotation;

    public PreviewView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    public void setPrefs(Prefs p) {
        prefs = p;
        if (!active && settle == 0f) build();
        else if (world != null) p.apply(world, dp);
        invalidate();
    }

    public void setSensor(float x, float y, int displayRotation) {
        sx = x;
        sy = y;
        rotation = displayRotation;
    }

    public boolean isActive() { return active; }

    public void toggle() {
        if (world == null) return;
        active = !active;
        if (active) {
            build();
            world.kick(500f * dp, System.nanoTime());
            settle = 1f;
        }
        loop();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        build();
    }

    private void build() {
        if (getWidth() == 0) return;
        world = new Physics(getWidth(), getHeight());
        prefs.apply(world, dp);
        float cw = getWidth() / (float) COLS, ch = getHeight() / (float) ROWS;
        float r = Math.min(cw, ch) * prefs.size / 200f;
        for (int i = 0; i < COLS * ROWS; i++) {
            world.add(i, cw * (i % COLS + 0.5f), ch * (i / COLS + 0.5f), r);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        loop();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        Choreographer.getInstance().removeFrameCallback(this);
        super.onDetachedFromWindow();
    }

    private void loop() {
        lastFrame = 0;
        Choreographer.getInstance().removeFrameCallback(this);
        if (attached) Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long t) {
        float dt = lastFrame == 0 ? 1f / 120f : (t - lastFrame) / 1e9f;
        lastFrame = t;
        if (world != null && active) {
            float[] g = Physics.screenGravity(sx, sy, rotation);
            float s = prefs.gravity(dp) / SensorManager.GRAVITY_EARTH;
            world.gx = g[0] * s;
            world.gy = g[1] * s;
            world.advance(dt);
        } else if (settle > 0f) {
            settle = Math.max(0f, settle - dt / 0.6f);
        }
        invalidate();
        if (attached && (active || settle > 0f)) Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!active || !prefs.finger || world == null) return super.onTouchEvent(e);
        int a = e.getActionMasked();
        world.fingerDown = a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL;
        world.fingerX = e.getX();
        world.fingerY = e.getY();
        getParent().requestDisallowInterceptTouchEvent(world.fingerDown);
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (world == null) return;
        float cw = getWidth() / (float) COLS, ch = getHeight() / (float) ROWS;
        float half = Math.min(cw, ch) * 0.36f;
        text.setTextSize(half * 0.8f);
        // ease back like the launcher's overshoot restore
        float f = active ? 1f : ease(settle);
        for (Physics.Body b : world.bodies) {
            int i = (Integer) b.tag;
            float x = b.homeX + b.dx() * f, y = b.homeY + b.dy() * f;
            c.save();
            c.rotate((float) Math.toDegrees(b.angle) * f % 360f, x, y);
            fill.setColor(COLORS[i % COLORS.length]);
            rect.set(x - half, y - half, x + half, y + half);
            c.drawRoundRect(rect, half * 0.55f, half * 0.55f, fill);
            c.drawText(String.valueOf(LETTERS.charAt(i)), x, y + half * 0.28f, text);
            c.restore();
        }
    }

    private static float ease(float s) {
        // s goes 1 -> 0; overshoot a little below 0 like OvershootInterpolator
        float t = 1f - s;
        float k = 1.1f;
        t -= 1f;
        float o = t * t * ((k + 1) * t + k) + 1f;
        return 1f - o;
    }
}
