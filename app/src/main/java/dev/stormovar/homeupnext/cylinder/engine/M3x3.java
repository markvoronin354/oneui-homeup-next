package dev.stormovar.homeupnext.cylinder.engine;

/** 3x3 projective matrices in android.graphics.Matrix value order (row-major, column vectors). */
public final class M3x3 {

    private M3x3() {
    }

    public static float[] mul(float[] a, float[] b) {
        float[] r = new float[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
            }
        }
        return r;
    }

    public static float[] translate(float x, float y) {
        return new float[]{1, 0, x, 0, 1, y, 0, 0, 1};
    }

    public static float[] scale(float s) {
        return new float[]{s, 0, 0, 0, s, 0, 0, 0, 1};
    }

    /** Maps (x, y). */
    public static float[] map(float[] m, float x, float y) {
        float X = m[0] * x + m[1] * y + m[2];
        float Y = m[3] * x + m[4] * y + m[5];
        float W = m[6] * x + m[7] * y + m[8];
        return new float[]{X / W, Y / W};
    }
}
