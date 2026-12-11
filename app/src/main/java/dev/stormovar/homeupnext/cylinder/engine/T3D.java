package dev.stormovar.homeupnext.cylinder.engine;

/**
 * CATransform3D math, row-vector convention (p' = p · M), stored row-major as m11..m44, exactly
 * the layout Cylinder's scripts see in {@code view.layer.transform}. Pure Java so it runs in tests.
 */
public final class T3D {

    private T3D() {
    }

    public static double[] identity() {
        double[] m = new double[16];
        m[0] = m[5] = m[10] = m[15] = 1;
        return m;
    }

    public static boolean isIdentity(double[] m) {
        for (int i = 0; i < 16; i++) {
            double want = (i % 5 == 0) ? 1 : 0;
            if (m[i] != want) return false;
        }
        return true;
    }

    /** a · b */
    public static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                double s = 0;
                for (int k = 0; k < 4; k++) s += a[i * 4 + k] * b[k * 4 + j];
                r[i * 4 + j] = s;
            }
        }
        return r;
    }

    /** CATransform3DTranslate: translation applied first, in the layer's own space. */
    public static double[] translate(double[] t, double x, double y, double z) {
        double[] m = identity();
        m[12] = x;
        m[13] = y;
        m[14] = z;
        return mul(m, t);
    }

    public static double[] scale(double[] t, double x, double y, double z) {
        double[] m = identity();
        m[0] = x;
        m[5] = y;
        m[10] = z;
        return mul(m, t);
    }

    /** CATransform3DRotate: axis is normalised; a zero axis leaves the transform unchanged. */
    public static double[] rotate(double[] t, double angle, double x, double y, double z) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len == 0 || Double.isNaN(len)) return t;
        x /= len;
        y /= len;
        z /= len;
        double c = Math.cos(angle), s = Math.sin(angle), k = 1 - c;
        // Rodrigues in column form, transposed into Core Animation's row form.
        double[] m = identity();
        m[0] = c + x * x * k;
        m[1] = y * x * k + z * s;
        m[2] = z * x * k - y * s;
        m[4] = x * y * k - z * s;
        m[5] = c + y * y * k;
        m[6] = z * y * k + x * s;
        m[8] = x * z * k + y * s;
        m[9] = y * z * k - x * s;
        m[10] = c + z * z * k;
        return mul(m, t);
    }

    /**
     * The 2D projective map a flat layer gets on screen: local point (x, y) relative to the
     * layer's anchor goes to (X/W, Y/W) relative to its position. Returned in android.graphics.Matrix
     * order: {scaleX, skewX, transX, skewY, scaleY, transY, persp0, persp1, persp2}.
     */
    public static float[] homography(double[] m) {
        return new float[]{
                (float) m[0], (float) m[4], (float) m[12],
                (float) m[1], (float) m[5], (float) m[13],
                (float) m[3], (float) m[7], (float) m[15]};
    }

    /** Projects local point (x, y) (relative to the anchor) to {x, y}. */
    public static double[] project(double[] m, double x, double y) {
        double X = x * m[0] + y * m[4] + m[12];
        double Y = x * m[1] + y * m[5] + m[13];
        double W = x * m[3] + y * m[7] + m[15];
        if (Math.abs(W) < 1e-9) W = 1e-9;
        return new double[]{X / W, Y / W};
    }
}
