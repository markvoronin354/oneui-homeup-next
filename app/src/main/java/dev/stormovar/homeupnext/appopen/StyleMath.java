package dev.stormovar.homeupnext.appopen;

import android.animation.TimeInterpolator;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.view.animation.PathInterpolator;

import dev.stormovar.homeupnext.ui.M3;

/**
 * Geometry of the open/close styles, shared by the hook (on the real app window and home screen)
 * and the settings preview (on mock views), so both show the same motion.
 *
 * The app window is a SurfaceControl leash, which only takes an affine matrix (no perspective),
 * so 3D styles give the app face the closest flat rectangle. The home screen is a View and gets
 * the real perspective matrix.
 *
 * Progress {@code t}: 0 = app closed (home screen shown), 1 = app fully open. Closing runs from
 * 1 back to 0. Spring styles let t overshoot past 1 (open) or below 0 (close).
 */
final class StyleMath {

    static final int DEPTH = 0, GENIE = 1, CIRCLE = 2, FLIP = 3, CUBE = 4, ZOOM = 5, SLIDE = 6, FOLD = 7,
            FALL = 8, DISSOLVE = 9, BOUNCE = 10;

    static final String[] NAMES = {"Depth", "Genie", "Circular reveal", "Card flip", "Cube turn",
            "Zoom and blur", "Slide", "Fold", "Fall and bounce", "Dissolve", "Bounce into icon"};
    static final String[] HINTS = {
            "One UI's window from the icon, icons fly outward, home blurs",
            "Stretches out of its icon and shrinks back in, like a Mac",
            "Opens as a growing circle from the icon",
            "Home screen flips over to show the app",
            "Home and app are two sides of a 3D cube",
            "Grows from the icon while home blurs and dims",
            "App slides in, home drifts left behind it",
            "Home folds back like a page, app unfolds down",
            "Drops in from the top and bounces, falls away on close",
            "Fades in with a slight zoom, subtle",
            "Springs out of its icon and bounces back into it",
    };

    /**
     * Styles whose home screen stays changed (blurred, moved) while the app is open, like Depth,
     * and settles back however you go home, swipe up included.
     */
    static boolean keepsHomePose(int style) {
        return style == ZOOM || style == SLIDE || style == DISSOLVE;
    }

    static boolean springy(int style, boolean opening) {
        return style == BOUNCE || style == FALL && opening;
    }

    /** Duration of each style at speed 1 (springs: their own settle time), in ms. */
    static long durationMs(int style, float speed, boolean opening) {
        if (springy(style, opening)) return spring(style, speed).durationMs;
        int base;
        switch (style) {
            case GENIE: base = 520; break;
            case CIRCLE: base = 420; break;
            case FLIP: base = 600; break;
            case CUBE: base = 560; break;
            case FOLD: base = 560; break;
            case SLIDE: base = 420; break;
            case FALL: base = 380; break;
            case DISSOLVE: base = 300; break;
            default: base = Config.OPEN_MS;
        }
        long ms = Math.round(base / Math.max(0.2f, speed));
        return opening ? ms : ms * 9 / 10;   // closing a touch quicker, as One UI does
    }

    private static M3.Spring spring(int style, float speed) {
        float k = Math.max(0.2f, speed);
        return style == FALL ? new M3.Spring(0.5f, 260f * k * k) : new M3.Spring(0.55f, 330f * k * k);
    }

    static TimeInterpolator interpolator(int style, float speed, boolean opening) {
        if (springy(style, opening)) return spring(style, speed);
        switch (style) {
            case FLIP:
            case CUBE:
            case FOLD:
                return new PathInterpolator(0.45f, 0f, 0.25f, 1f);
            case FALL:
                return new PathInterpolator(0.5f, 0f, 0.9f, 0.6f);   // closing: falls, speeding up
            case GENIE:
                return new PathInterpolator(0.4f, 0f, 0.2f, 1f);    // even pace, no burst at the start
            default:
                return opening ? new PathInterpolator(0.3f, 0f, 0.1f, 1f) : new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        }
    }

    static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    static float lerp(float a, float b, float f) {
        return a + (b - a) * f;
    }

    private static float smooth(float x) {
        x = clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    // ---- one frame ------------------------------------------------------------------------------

    /** Everything a style changes at one moment. */
    static final class Pose {
        /** App window: affine matrix for a w x h window at (0,0), alpha, corner radius on screen. */
        final Matrix app = new Matrix();
        float appAlpha;
        float appCorner;
        /** Circular reveal: crop the app to this circle. */
        boolean circle;
        float cx, cy, r;
        /** Home screen view: perspective matrix (null-like when identity), alpha, blur, dim. */
        final Matrix home = new Matrix();
        float homeAlpha;
        float homeBlurDp, homeDim;
        /** 0..1, how much to blur the wallpaper (times the Blur setting). */
        float wallBlur;

        void reset() {
            app.reset();
            appAlpha = 1f;
            appCorner = 0f;
            circle = false;
            home.reset();
            homeAlpha = 1f;
            homeBlurDp = 0f;
            homeDim = 0f;
            wallBlur = 0f;
        }
    }

    private static final Faces FACES = new Faces();

    /**
     * @param t       progress, see the class comment
     * @param opening true while opening (some styles close differently)
     * @param lin     plain time fraction 0..1 of the running animation
     */
    static void frame(int style, float w, float h, RectF icon, float t, boolean opening, float lin, Pose o) {
        o.reset();
        switch (style) {
            case GENIE:
                o.appAlpha = genie(o.app, w, h, icon, t);
                o.appCorner = icon.width() * 0.28f * (1f - clamp(t, 0f, 1f));
                break;
            case CIRCLE:
                o.circle = true;
                o.cx = icon.centerX();
                o.cy = icon.centerY();
                o.r = circleRadius(w, h, icon, t);
                o.appAlpha = clamp(t * 7f, 0f, 1f);
                break;
            case FLIP:
            case CUBE:
                faces(style, w, h, t, FACES);
                if (FACES.appShown) rectMatrix(o.app, w, h, FACES.app);
                o.appAlpha = FACES.appShown ? 1f : 0f;
                o.home.set(FACES.home);
                o.homeAlpha = FACES.homeShown ? 1f : 0f;
                o.wallBlur = (float) Math.sin(Math.PI * clamp(t, 0f, 1f));
                break;
            case ZOOM: {
                float e = clamp(t, 0f, 1f);
                RectF r = new RectF(lerp(icon.left, 0f, t), lerp(icon.top, 0f, t),
                        lerp(icon.right, w, t), lerp(icon.bottom, h, t));
                rectMatrix(o.app, w, h, r);
                o.appAlpha = clamp(t * 5f, 0f, 1f);
                o.appCorner = lerp(icon.width() * 0.28f, 0f, e);
                o.homeBlurDp = 26f * e;
                o.homeDim = 0.3f * e;
                o.home.setScale(1f + 0.06f * e, 1f + 0.06f * e, w / 2f, h / 2f);
                o.wallBlur = e;
                break;
            }
            case SLIDE: {
                o.app.setTranslate(w * (1f - t), 0f);
                float e = clamp(t, 0f, 1f);
                o.home.setTranslate(-w * 0.3f * t, 0f);
                o.homeDim = 0.4f * e;
                o.appCorner = 0f;
                break;
            }
            case FOLD: {
                float e = clamp(t, 0f, 1f);
                // App unfolds down from the top edge, in creases: a slight step in the motion.
                float s = Math.max(0.001f, e + 0.04f * (float) Math.sin(e * Math.PI * 4f) * (1f - e));
                o.app.setScale(1f, s, w / 2f, 0f);
                o.appAlpha = clamp(e * 4f, 0f, 1f);
                float deg = 75f * e;
                o.homeAlpha = deg < 74f ? 1f : 0f;
                foldBack(o.home, w, h, deg);
                o.homeDim = 0.45f * e;
                o.wallBlur = e * 0.6f;
                break;
            }
            case FALL: {
                if (opening) {
                    o.app.setTranslate(0f, -h * (1f - t));      // t overshoots: bounces at the bottom
                    o.appAlpha = 1f;
                } else {
                    // Falls off the bottom, tipping a little.
                    float f = 1f - clamp(t, 0f, 1f);
                    o.app.setRotate(6f * f, w / 2f, h);
                    o.app.postTranslate(0f, h * 1.1f * f);
                    o.appAlpha = 1f;
                }
                o.homeDim = 0.25f * clamp(t, 0f, 1f);
                break;
            }
            case DISSOLVE: {
                float e = clamp(t, 0f, 1f);
                float s = 0.94f + 0.06f * e;
                o.app.setScale(s, s, w / 2f, h / 2f);
                o.appAlpha = e;
                o.home.setScale(1f + 0.04f * e, 1f + 0.04f * e, w / 2f, h / 2f);
                o.homeBlurDp = 8f * e;
                o.homeDim = 0.15f * e;
                break;
            }
            case BOUNCE: {
                // Spring t: past 1 on open (a little bigger than the screen), below 0 on close
                // (a little smaller than the icon), then settles. Fades out as it lands in the icon.
                float iw = icon.width(), ih = icon.height();
                float cw = Math.max(iw * 0.2f, lerp(iw, w, t)), ch = Math.max(ih * 0.2f, lerp(ih, h, t));
                float cx = lerp(icon.centerX(), w / 2f, t), cy = lerp(icon.centerY(), h / 2f, t);
                rectMatrix(o.app, w, h, new RectF(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f));
                o.appCorner = lerp(iw * 0.3f, 0f, clamp(t, 0f, 1f));
                o.appAlpha = opening ? clamp(lin * 8f, 0f, 1f) : clamp((1f - lin) * 4f, 0f, 1f);
                o.homeDim = 0.2f * clamp(t, 0f, 1f);
                break;
            }
            default:
                break;
        }
    }

    // ---- Genie ----------------------------------------------------------------------------------

    /**
     * Genie: the window's length shoots out of the icon first, its width follows later, and the
     * end away from the icon swings to the screen's middle before the end at the icon does (a
     * skew), so it pours out of the icon. Closing reverses it.
     */
    static float genie(Matrix out, float w, float h, RectF icon, float t) {
        // Length and width grow together on the same smooth curve; width only trails a little,
        // so the lean toward the icon stays without a sudden burst in height.
        float len = smooth(t / 0.92f);
        float wid = smooth((t - 0.08f) / 0.92f);
        boolean fromBottom = icon.centerY() > h / 2f;
        float top = lerp(icon.top, 0f, fromBottom ? len : wid * 0.5f + len * 0.5f);
        float bottom = lerp(icon.bottom, h, fromBottom ? wid * 0.5f + len * 0.5f : len);
        float sx = Math.max(0.001f, lerp(icon.width(), w, wid) / w);
        float sy = Math.max(0.001f, (bottom - top) / h);
        float cNear = lerp(icon.centerX(), w / 2f, wid);
        float cFar = lerp(icon.centerX(), w / 2f, len);
        float cTop = fromBottom ? cFar : cNear, cBot = fromBottom ? cNear : cFar;
        float[] v = new float[9];
        v[Matrix.MSCALE_X] = sx;
        v[Matrix.MSKEW_X] = (cBot - cTop) / h;
        v[Matrix.MTRANS_X] = cTop - sx * w / 2f;
        v[Matrix.MSKEW_Y] = 0f;
        v[Matrix.MSCALE_Y] = sy;
        v[Matrix.MTRANS_Y] = top;
        v[Matrix.MPERSP_2] = 1f;
        out.setValues(v);
        return clamp(t * 6f, 0f, 1f);
    }

    // ---- Circular reveal --------------------------------------------------------------------------

    static float circleRadius(float w, float h, RectF icon, float t) {
        float cx = icon.centerX(), cy = icon.centerY();
        float far = 0f;
        float[] xs = {0f, w}, ys = {0f, h};
        for (float x : xs) for (float y : ys) far = Math.max(far, (float) Math.hypot(x - cx, y - cy));
        float r0 = icon.width() / 2f;
        float e = t * t * (1.6f - 0.6f * t);
        return lerp(r0, far + 2f, e);
    }

    // ---- Card flip, cube turn, fold ---------------------------------------------------------------

    static final class Faces {
        final Matrix home = new Matrix();
        boolean homeShown;
        final RectF app = new RectF();
        boolean appShown;
    }

    private static final float[] SRC = new float[8], DST = new float[8];

    static void faces(int style, float w, float h, float t, Faces out) {
        float d = Math.max(w, h) * 3.2f;               // camera distance, as the task changer cube
        out.home.reset();
        if (style == FLIP) {
            float back = (float) Math.sin(t * Math.PI) * w * 0.35f;
            float hDeg = t < 0.5f ? 180f * t : 90f;
            float aDeg = t >= 0.5f ? 180f * t - 180f : -90f;
            out.homeShown = t < 0.5f && face(out.home, w, h, hDeg, 0f, back, d);
            out.appShown = t >= 0.5f && appRect(out.app, w, h, aDeg, 0f, back, d, false);
        } else {
            float back = (float) Math.sin(t * Math.PI) * w * 0.25f;
            float hDeg = -90f * t, aDeg = 90f * (1f - t);
            out.homeShown = t < 0.995f && face(out.home, w, h, hDeg, w / 2f, back, d);
            out.appShown = t > 0.005f && appRect(out.app, w, h, aDeg, w / 2f, back, d, true);
        }
    }

    /** Positive angles send the right edge away from you. */
    private static void project(float[] dst, int i, float w, float h, float deg, float off, float back,
                                float dist, float xl, float y) {
        double a = Math.toRadians(deg);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        float x = xl * cos + off * sin;
        float z = off + xl * sin - off * cos + back;
        float s = dist / Math.max(1f, dist + z);
        dst[i] = w / 2f + x * s;
        dst[i + 1] = h / 2f + (y - h / 2f) * s;
    }

    private static boolean face(Matrix m, float w, float h, float deg, float off, float back, float dist) {
        if (Math.abs(deg) > 89.5f) return false;
        SRC[0] = 0; SRC[1] = 0; SRC[2] = w; SRC[3] = 0; SRC[4] = w; SRC[5] = h; SRC[6] = 0; SRC[7] = h;
        project(DST, 0, w, h, deg, off, back, dist, -w / 2f, 0f);
        project(DST, 2, w, h, deg, off, back, dist, w / 2f, 0f);
        project(DST, 4, w, h, deg, off, back, dist, w / 2f, h);
        project(DST, 6, w, h, deg, off, back, dist, -w / 2f, h);
        return m.setPolyToPoly(SRC, 0, DST, 0, 4);
    }

    /** Home tips back about its bottom edge, top edge going away by {@code deg}. */
    private static void foldBack(Matrix m, float w, float h, float deg) {
        if (deg <= 0f) return;
        float dist = Math.max(w, h) * 3.2f;
        double a = Math.toRadians(deg);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        SRC[0] = 0; SRC[1] = 0; SRC[2] = w; SRC[3] = 0; SRC[4] = w; SRC[5] = h; SRC[6] = 0; SRC[7] = h;
        // Top edge: y local -h from the hinge; after the turn it is h*cos above, h*sin away.
        float zTop = h * sin, yTop = h - h * cos;
        float s = dist / (dist + zTop);
        float cx = w / 2f, cy = h / 2f;
        DST[0] = cx + (0 - cx) * s; DST[1] = cy + (yTop - cy) * s;
        DST[2] = cx + (w - cx) * s; DST[3] = DST[1];
        DST[4] = w; DST[5] = h;
        DST[6] = 0; DST[7] = h;
        if (!m.setPolyToPoly(SRC, 0, DST, 0, 4)) m.reset();
    }

    private static boolean appRect(RectF r, float w, float h, float deg, float off, float back, float dist,
                                   boolean matchLeft) {
        if (Math.abs(deg) > 89.5f) return false;
        project(DST, 0, w, h, deg, off, back, dist, -w / 2f, 0f);
        project(DST, 2, w, h, deg, off, back, dist, -w / 2f, h);
        project(DST, 4, w, h, deg, off, back, dist, w / 2f, 0f);
        project(DST, 6, w, h, deg, off, back, dist, w / 2f, h);
        float left = DST[0], right = DST[4];
        float hl = DST[3] - DST[1], hr = DST[7] - DST[5];
        float hh = matchLeft ? hl : (hl + hr) / 2f;
        float top = matchLeft ? DST[1] : h / 2f - hh / 2f;
        r.set(Math.min(left, right), top, Math.max(left, right), top + hh);
        return r.width() > 0.5f;
    }

    static void rectMatrix(Matrix out, float w, float h, RectF r) {
        out.setScale(r.width() / w, r.height() / h);
        out.postTranslate(r.left, r.top);
    }
}
