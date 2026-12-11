package dev.stormovar.homeupnext.appopen;

import android.graphics.Matrix;
import android.graphics.RectF;

/**
 * Geometry of the open/close styles, shared by the hook (on the real app window and home screen)
 * and the settings preview (on mock views), so both show the same motion.
 *
 * The app window is a SurfaceControl leash, which only takes an affine matrix (no perspective),
 * so 3D styles give the app face the closest flat rectangle. The home screen is a View and gets
 * the real perspective matrix.
 *
 * Progress {@code t}: 0 = app closed (home screen shown), 1 = app fully open. Closing runs the
 * same mapping from 1 back to 0.
 */
final class StyleMath {

    static final int DEPTH = 0, GENIE = 1, CIRCLE = 2, FLIP = 3, CUBE = 4;

    static final String[] NAMES = {"Depth", "Genie", "Circular reveal", "Card flip", "Cube turn"};
    static final String[] HINTS = {
            "One UI's window from the icon, icons fly outward, home blurs",
            "Stretches out of its icon and shrinks back in, like a Mac",
            "Opens as a growing circle from the icon",
            "Home screen flips over to show the app",
            "Home and app are two sides of a 3D cube",
    };

    /** Base duration of each style at speed 1, in ms. */
    static long durationMs(int style, float speed) {
        int base;
        switch (style) {
            case GENIE: base = 480; break;
            case CIRCLE: base = 420; break;
            case FLIP: base = 600; break;
            case CUBE: base = 560; break;
            default: base = Config.OPEN_MS;
        }
        return Math.round(base / Math.max(0.2f, speed));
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

    private static float decel(float x) {
        x = clamp(x, 0f, 1f);
        float i = 1f - x;
        return 1f - i * i * i;
    }

    // ---- Genie ----------------------------------------------------------------------------------

    /**
     * Genie: the window's length shoots out of the icon first, its width follows later, and the
     * end away from the icon swings to the screen's middle before the end at the icon does (a
     * skew), so it pours out of the icon. Closing reverses it: the window narrows and leans into
     * the icon, then gets sucked in.
     *
     * @param out matrix for a window of size w x h at (0,0); maps it into the animated shape
     * @return the window's alpha
     */
    static float genie(Matrix out, float w, float h, RectF icon, float t) {
        float len = decel(t / 0.7f);                    // along the axis away from the icon
        float wid = smooth((t - 0.14f) / 0.86f);       // across
        boolean fromBottom = icon.centerY() > h / 2f;
        float top = lerp(icon.top, 0f, fromBottom ? len : wid * 0.5f + len * 0.5f);
        float bottom = lerp(icon.bottom, h, fromBottom ? wid * 0.5f + len * 0.5f : len);
        float sx = Math.max(0.001f, lerp(icon.width(), w, wid) / w);
        float sy = Math.max(0.001f, (bottom - top) / h);
        // Centre of the far end moves to the screen's middle faster than the end at the icon.
        float cNear = lerp(icon.centerX(), w / 2f, wid);
        float cFar = lerp(icon.centerX(), w / 2f, Math.max(wid, len * 0.85f));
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

    /** Corner radius to draw the genie/circle window with, in screen pixels. */
    static float cornerPx(RectF icon, float t) {
        return icon.width() * 0.28f * (1f - t);
    }

    // ---- Circular reveal --------------------------------------------------------------------------

    /** Radius of the reveal circle around the icon's centre at progress t, on a w x h screen. */
    static float circleRadius(float w, float h, RectF icon, float t) {
        float cx = icon.centerX(), cy = icon.centerY();
        float far = 0f;
        float[] xs = {0f, w}, ys = {0f, h};
        for (float x : xs) for (float y : ys) far = Math.max(far, (float) Math.hypot(x - cx, y - cy));
        float r0 = icon.width() / 2f;
        // Ease in a little so it starts as the icon, then accelerates out to the corners.
        float e = t * t * (1.6f - 0.6f * t);
        return lerp(r0, far + 2f, e);
    }

    static float circleAlpha(float t) {
        return clamp(t * 7f, 0f, 1f);
    }

    // ---- Card flip and cube turn --------------------------------------------------------------------

    /** Result of {@link #faces}: home perspective matrix and the app's flat rectangle. */
    static final class Faces {
        final Matrix home = new Matrix();
        boolean homeShown;
        /** App window rectangle on screen. */
        final RectF app = new RectF();
        boolean appShown;
        /** 0..1 darkening of the turned-away faces. */
        float homeShade, appShade;
    }

    private static final float[] SRC = new float[8], DST = new float[8];

    /**
     * Both faces at progress t. Flip: home turns 0 -> 90° about the screen's vertical middle, then
     * the app turns -90 -> 0°, the card lifting back a little mid-flip. Cube: home and app are
     * neighbouring faces of a cube whose axis sits w/2 behind the screen; home turns left while
     * the app comes in from the right, sharing the edge between them.
     */
    static void faces(int style, float w, float h, float t, Faces out) {
        float d = Math.max(w, h) * 3.2f;               // camera distance, as the task changer cube
        if (style == FLIP) {
            float back = (float) Math.sin(t * Math.PI) * w * 0.35f;
            float hDeg = t < 0.5f ? 180f * t : 90f;
            float aDeg = t >= 0.5f ? 180f * t - 180f : -90f;
            out.homeShown = t < 0.5f && face(out.home, w, h, hDeg, 0f, back, d);
            out.appShown = t >= 0.5f && appRect(out.app, w, h, aDeg, 0f, back, d, false);
            out.homeShade = 1f - (float) Math.cos(Math.toRadians(hDeg));
            out.appShade = 1f - (float) Math.cos(Math.toRadians(aDeg));
        } else {
            float back = (float) Math.sin(t * Math.PI) * w * 0.25f;
            float hDeg = -90f * t, aDeg = 90f * (1f - t);
            out.homeShown = t < 0.995f && face(out.home, w, h, hDeg, w / 2f, back, d);
            out.appShown = t > 0.005f && appRect(out.app, w, h, aDeg, w / 2f, back, d, true);
            out.homeShade = 1f - (float) Math.cos(Math.toRadians(hDeg));
            out.appShade = 1f - (float) Math.cos(Math.toRadians(aDeg));
        }
    }

    /**
     * Projects a point of a face. The face is turned {@code deg} about a vertical axis at the
     * screen's horizontal middle, {@code off} behind the face (0 = axis in the face), then pushed
     * {@code back} away. Positive angles send the right edge away from you.
     */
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

    /**
     * Flat stand-in for the app face: spans the projected left to right edge; its height is the
     * left (shared, for the cube) edge's, else the average of both edges, centred.
     */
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

    /** Maps a w x h window onto rectangle r. */
    static void rectMatrix(Matrix out, float w, float h, RectF r) {
        out.setScale(r.width() / w, r.height() / h);
        out.postTranslate(r.left, r.top);
    }
}
