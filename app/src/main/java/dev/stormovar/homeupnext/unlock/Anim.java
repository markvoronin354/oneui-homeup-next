package dev.stormovar.homeupnext.unlock;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;

/**
 * Animation styles and settings, shared by the hook (inside One UI Home) and the settings
 * app's preview, so the preview shows exactly what the unlock will look like.
 *
 * Time is in "design" milliseconds; the speed setting stretches or squeezes it.
 */
final class Anim {

    static final int STYLE_IOS = 0;      // iPhone: spring fly-in, centre first
    static final int STYLE_CLASSIC = 1;  // older iOS: bigger zoom, fade, smooth ease-out
    static final int STYLE_ZOOM = 2;     // subtle zoom and fade in place
    static final int STYLE_RISE = 3;     // icons rise and fade in, bottom row first
    static final int STYLE_CHECKER = 4;  // checkerboard cascade: diagonal wave, alternate cells lag

    static final String[] STYLE_NAMES = {"iOS", "Classic iOS", "Soft zoom", "Rise", "Checkered cascade"};
    static final String[] STYLE_INFO = {
            "Icons fly in from beyond the edges and land on a spring. The middle lands first, the edges follow. Timed from a real iPhone.",
            "Bigger zoom with a fade, smooth stop without the spring. Like iOS 4 to 6.",
            "Icons grow slightly into place while fading in. No travel.",
            "Icons slide up while fading in, bottom row first.",
            "A diagonal wave from the top left. Alternate cells drop from above or rise from below, and every other cell lands a beat later, like a checkerboard.",
    };

    /** User settings. Defaults match the iPhone. */
    static final class Config {
        boolean enabled = true;
        int style = STYLE_IOS;
        /** 1.0 = normal, 2.0 = twice as fast, 0.5 = half speed. */
        float speed = 1f;
        /** 1.0 = normal spread, 0 = everything together, 2.0 = twice the spread. */
        float stagger = 1f;
        /** 1.0 = normal, multiplies the starting zoom / travel. */
        float zoom = 1f;
        boolean dock = true;
        boolean debug = false;
        /** Fade-in length per icon, in seconds (0 = no fade). */
        float fade = 0.18f;

        Bundle toBundle() {
            Bundle b = new Bundle();
            b.putBoolean("enabled", enabled);
            b.putInt("style", style);
            b.putFloat("speed", speed);
            b.putFloat("stagger", stagger);
            b.putFloat("zoom", zoom);
            b.putBoolean("dock", dock);
            b.putBoolean("debug", debug);
            b.putFloat("fade", fade);
            return b;
        }

        static Config from(Bundle b) {
            Config c = new Config();
            if (b == null) return c;
            c.enabled = b.getBoolean("enabled", c.enabled);
            c.style = clampStyle(b.getInt("style", c.style));
            c.speed = b.getFloat("speed", c.speed);
            c.stagger = b.getFloat("stagger", c.stagger);
            c.zoom = b.getFloat("zoom", c.zoom);
            c.dock = b.getBoolean("dock", c.dock);
            c.debug = b.getBoolean("debug", c.debug);
            c.fade = b.getFloat("fade", c.fade);
            return c;
        }

        static Config from(SharedPreferences p) {
            Config c = new Config();
            c.enabled = p.getBoolean("enabled", c.enabled);
            c.style = clampStyle(p.getInt("style", c.style));
            c.speed = p.getFloat("speed", c.speed);
            c.stagger = p.getFloat("stagger", c.stagger);
            c.zoom = p.getFloat("zoom", c.zoom);
            c.dock = p.getBoolean("dock", c.dock);
            c.debug = p.getBoolean("debug", c.debug);
            c.fade = p.getFloat("fade", c.fade);
            return c;
        }

        void save(SharedPreferences p) {
            p.edit().putBoolean("enabled", enabled).putInt("style", style)
                    .putFloat("speed", speed).putFloat("stagger", stagger).putFloat("zoom", zoom)
                    .putBoolean("dock", dock).putBoolean("debug", debug).putFloat("fade", fade).apply();
        }

        private static int clampStyle(int s) {
            return s < 0 || s >= STYLE_NAMES.length ? STYLE_IOS : s;
        }
    }

    // ---- iOS model -------------------------------------------------------------------------
    // Fitted frame by frame to a real iPhone unlock recording (enzomanuelmangano/demos#90).
    // scale(x) = 1 + (A + B*x) * e^(-x/TAU), x = ms since the icon's own delay ended: a critically
    // damped spring released inward. ~1.44x at start, 1.0 at ~140 ms, dips to ~0.982, settled by
    // ~700 ms. Icons scale about the SCREEN centre, so bigger also means further out.
    static final float A = 0.438f;
    static final float B = -0.003197f;
    static final float TAU = 82.2f;
    static final float LEAD_MS = 13f;
    static final float MAX_SCALE = 12f;
    static final float SETTLE_IOS = 700f;
    /** Delay by distance from the screen centre (in screen heights), centre first. */
    static final float[] DELAY_DIST = {0f, 0.053f, 0.125f, 0.195f, 0.23f, 0.245f, 0.287f, 0.357f, 0.39f};
    static final float[] DELAY_MS   = {20f, 22f,   27f,    62f,    85f,   87f,    127f,   245f,   281f};
    static final float DOCK_DELAY_MS = 40f;

    /** One animated view: its offset from the centre of the "screen" and its own delay. */
    static final class Item {
        final View view;
        final float dx, dy, height;
        final float delay;
        /** Grid cell (row and column rank on the page; the dock is the row after the grid). */
        final int row, col;

        Item(View v, float dx, float dy, float height, boolean dock, Config c) {
            this(v, dx, dy, height, dock, c, 0, 0);
        }

        Item(View v, float dx, float dy, float height, boolean dock, Config c, int row, int col) {
            view = v;
            this.dx = dx;
            this.dy = dy;
            this.height = Math.max(1f, height);
            this.row = row;
            this.col = col;
            delay = c.style == STYLE_CHECKER
                    ? checkerDelay(row, col) * c.stagger
                    : delayFor(c, (float) Math.hypot(dx, dy) / this.height, dy / this.height, dock);
        }

        boolean odd() {
            return ((row + col) & 1) == 1;
        }

        /** Apply the state at design time t (ms since the animation started). */
        void apply(Config c, float t) {
            float x = t - LEAD_MS - delay;
            float s = 1f, tx = 0f, ty = 0f, alpha = 1f;
            switch (c.style) {
                case STYLE_CLASSIC: {
                    float e = easeOut(x / 450f);
                    s = 1f + 0.65f * c.zoom * (1f - e);
                    tx = dx * (s - 1f);
                    ty = dy * (s - 1f);
                    alpha = Math.min(1f, e * 1.6f);
                    break;
                }
                case STYLE_ZOOM: {
                    float e = easeOut(x / 380f);
                    s = 1f + 0.14f * c.zoom * (1f - e);
                    alpha = e;
                    break;
                }
                case STYLE_RISE: {
                    float e = easeOut(x / 480f);
                    ty = (1f - e) * height * 0.06f * c.zoom;
                    alpha = e;
                    break;
                }
                case STYLE_CHECKER: {
                    // Same spring as the iOS style, but each icon springs in place: it grows
                    // from small and slides in vertically, alternate cells from opposite sides.
                    float f = x < SETTLE_IOS
                            ? Math.max(-0.2f, (A + B * Math.max(0f, x)) * (float) Math.exp(-Math.max(0f, x) / TAU) / A)
                            : 0f;
                    s = 1f - 0.32f * c.zoom * f;
                    ty = (odd() ? 1f : -1f) * f * height * 0.035f * c.zoom;
                    break;
                }
                default: { // STYLE_IOS
                    if (x < SETTLE_IOS) {
                        s = Math.min(MAX_SCALE, 1f + c.zoom * (A + B * x) * (float) Math.exp(-x / TAU));
                    }
                    tx = dx * (s - 1f);
                    ty = dy * (s - 1f);
                }
            }
            // Fade in from the moment this icon starts moving (its LEAD before the delay ends).
            if (c.fade > 0.001f) {
                float p = (x + LEAD_MS) / (c.fade * 1000f);
                alpha *= p <= 0f ? 0f : p >= 1f ? 1f : p * p * (3f - 2f * p); // smoothstep
            }
            view.setScaleX(s);
            view.setScaleY(s);
            view.setTranslationX(tx);
            view.setTranslationY(ty);
            view.setAlpha(alpha);
        }

        void clear() {
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
            view.setAlpha(1f);
        }
    }

    /** How long an icon takes after its delay, per style. */
    static float settleMs(Config c) {
        switch (c.style) {
            case STYLE_CLASSIC: return 450f;
            case STYLE_ZOOM: return 380f;
            case STYLE_RISE: return 480f;
            default: return SETTLE_IOS; // iOS and checkered both use the spring
        }
    }

    /**
     * @param dist distance from the centre in screen heights
     * @param relY vertical offset from the centre in screen heights (-0.5 top, +0.5 bottom)
     */
    static float delayFor(Config c, float dist, float relY, boolean dock) {
        float d;
        switch (c.style) {
            case STYLE_CLASSIC:
                d = dock ? 60f : 160f * Math.min(1f, dist / 0.39f);
                break;
            case STYLE_ZOOM:
                d = dock ? 30f : 90f * Math.min(1f, dist / 0.39f);
                break;
            case STYLE_RISE:
                // bottom row first, top row last
                d = 260f * Math.max(0f, Math.min(1f, 0.5f - relY));
                break;
            default:
                d = dock ? DOCK_DELAY_MS : table(dist);
        }
        return d * c.stagger;
    }

    /** Checkered cascade: diagonal wave by cell, and the "black" squares a beat behind. */
    static final float CHECKER_WAVE_MS = 38f;
    static final float CHECKER_ODD_MS = 95f;

    static float checkerDelay(int row, int col) {
        return (row + col) * CHECKER_WAVE_MS + (((row + col) & 1) == 1 ? CHECKER_ODD_MS : 0f);
    }

    /**
     * Turns positions into grid ranks: values closer than tol are the same row/column.
     * Uses ranks rather than dividing by a cell size, so icon padding, widgets and empty
     * columns cannot break the alternating pattern.
     */
    static int[] ranks(float[] v, float tol) {
        int[] out = new int[v.length];
        if (v.length == 0) return out;
        float[] sorted = v.clone();
        java.util.Arrays.sort(sorted);
        java.util.List<Float> starts = new java.util.ArrayList<>();
        for (float x : sorted) {
            if (starts.isEmpty() || x - starts.get(starts.size() - 1) > tol) starts.add(x);
        }
        for (int i = 0; i < v.length; i++) {
            int r = 0;
            for (int k = 0; k < starts.size(); k++) if (v[i] >= starts.get(k) - 0.01f) r = k;
            out[i] = r;
        }
        return out;
    }

    /**
     * Builds the items for a page. cx/cy are view centres in the same space as centreX/centreY,
     * w the view widths (to set the rank tolerance), dock marks dock views.
     */
    static java.util.List<Item> build(java.util.List<View> views, float[] cx, float[] cy, float[] w,
                                      boolean[] dock, float centreX, float centreY, float height,
                                      Config c) {
        int n = views.size();
        int[] row = new int[n], col = new int[n];
        int gridRows = 0;
        for (int pass = 0; pass < 2; pass++) { // pass 0: grid, pass 1: dock
            boolean wantDock = pass == 1;
            java.util.List<Integer> idx = new java.util.ArrayList<>();
            float minW = Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (dock[i] == wantDock) {
                    idx.add(i);
                    minW = Math.min(minW, w[i]);
                }
            }
            if (idx.isEmpty()) continue;
            float tol = Math.max(4f, minW * 0.45f);
            float[] xs = new float[idx.size()], ys = new float[idx.size()];
            for (int k = 0; k < idx.size(); k++) {
                xs[k] = cx[idx.get(k)];
                ys[k] = cy[idx.get(k)];
            }
            int[] cr = ranks(xs, tol), rr = ranks(ys, tol);
            int maxRow = 0;
            for (int k = 0; k < idx.size(); k++) {
                col[idx.get(k)] = cr[k];
                row[idx.get(k)] = wantDock ? gridRows + rr[k] : rr[k];
                maxRow = Math.max(maxRow, rr[k]);
            }
            if (!wantDock) gridRows = maxRow + 1;
        }
        java.util.List<Item> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Item(views.get(i), cx[i] - centreX, cy[i] - centreY, height, dock[i], c,
                    row[i], col[i]));
        }
        return out;
    }

    private static float table(float dist) {
        if (dist <= DELAY_DIST[0]) return DELAY_MS[0];
        for (int i = 1; i < DELAY_DIST.length; i++) {
            if (dist <= DELAY_DIST[i]) {
                float f = (dist - DELAY_DIST[i - 1]) / (DELAY_DIST[i] - DELAY_DIST[i - 1]);
                return DELAY_MS[i - 1] + f * (DELAY_MS[i] - DELAY_MS[i - 1]);
            }
        }
        return DELAY_MS[DELAY_MS.length - 1];
    }

    private static float easeOut(float p) {
        if (p <= 0f) return 0f;
        if (p >= 1f) return 1f;
        float q = 1f - p;
        return 1f - q * q * q;
    }

    /** Runs a list of items from start to settled, then clears them. */
    static android.animation.ValueAnimator run(final java.util.List<Item> items, final Config c,
                                               final Runnable onEnd) {
        float maxDelay = 0f;
        for (Item it : items) maxDelay = Math.max(maxDelay, it.delay);
        final float total = LEAD_MS + maxDelay + settleMs(c);
        for (Item it : items) it.view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, total);
        va.setDuration((long) (total / Math.max(0.1f, c.speed)));
        va.setInterpolator(new android.view.animation.LinearInterpolator());
        va.addUpdateListener(a -> {
            float t = (Float) a.getAnimatedValue();
            for (Item it : items) it.apply(c, t);
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                for (Item it : items) {
                    it.clear();
                    it.view.setLayerType(View.LAYER_TYPE_NONE, null);
                }
                if (onEnd != null) onEnd.run();
            }
        });
        va.start();
        return va;
    }

    private Anim() {
    }
}
