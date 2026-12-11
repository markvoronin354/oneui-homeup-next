package dev.stormovar.homeupnext.cylinder.engine;

/**
 * One page or icon as a script sees it, following Cylinder Reborn's CylinderEntry: each frame starts
 * from the view's natural state, the scripts stage a transform, a position and an alpha, and the
 * frame end writes what was staged and puts back anything a script stopped touching.
 *
 * Scripts work in points, like on iOS: one unit = one dp, so hard-coded distances in the scripts
 * look the same as on an iPhone. {@link #density} converts.
 */
public final class Entry {

    static final int TRANSFORM = 1, POSITION = 2, ALPHA = 4;

    public final Node node;
    final PageContext context;
    final float density;

    int touched, dirty;
    double[] transform = T3D.identity();
    double posX, posY;
    float alpha, savedAlpha;
    /** Extra x shift in points, added to the position (pages: removes the gap between pages). */
    double shiftX;
    private boolean matrixSet;

    // grid, filled by PageContext
    int row = -1, column = -1;

    Entry(Node node, PageContext context, float density) {
        this.node = node;
        this.context = context;
        this.density = density;
    }

    // ---- natural geometry (points) ----

    double natLeft() {
        return node.left() / density;
    }

    double natTop() {
        return node.top() / density;
    }

    double natWidth() {
        return node.width() / density;
    }

    double natHeight() {
        return node.height() / density;
    }

    // ---- staged values ----

    double[] transform() {
        return (touched & TRANSFORM) != 0 ? transform : T3D.identity();
    }

    void setTransform(double[] t) {
        touched |= TRANSFORM;
        transform = t;
    }

    double[] position() {
        if ((touched & POSITION) != 0) return new double[]{posX, posY};
        return new double[]{natLeft() + natWidth() / 2, natTop() + natHeight() / 2};
    }

    void setPosition(double x, double y) {
        touched |= POSITION;
        posX = x;
        posY = y;
    }

    float alpha() {
        if ((touched & ALPHA) != 0) return alpha;
        if ((dirty & ALPHA) != 0) return savedAlpha;
        return node.alpha();
    }

    void setAlpha(double a) {
        if ((touched & ALPHA) == 0 && (dirty & ALPHA) == 0) savedAlpha = node.alpha();
        touched |= ALPHA;
        alpha = (float) Math.max(0, Math.min(1, a));
    }

    /** view.x, view.y, view.width, view.height: bounding box of the transformed view (points). */
    double[] frame() {
        double w = natWidth(), h = natHeight();
        if ((touched & (TRANSFORM | POSITION)) == 0) return new double[]{natLeft(), natTop(), w, h};
        double[] m = transform(), p = position();
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[][] corners = {{-w / 2, -h / 2}, {w / 2, -h / 2}, {-w / 2, h / 2}, {w / 2, h / 2}};
        for (double[] c : corners) {
            double[] q = T3D.project(m, c[0], c[1]);
            minX = Math.min(minX, q[0]);
            maxX = Math.max(maxX, q[0]);
            minY = Math.min(minY, q[1]);
            maxY = Math.max(maxY, q[1]);
        }
        return new double[]{p[0] + minX, p[1] + minY, maxX - minX, maxY - minY};
    }

    /** Cylinder's CylinderEntrySize: the untransformed size, signed by a mirroring scale. */
    double[] size() {
        double[] m = transform();
        boolean planar = m[1] == 0 && m[2] == 0 && m[3] == 0 && m[4] == 0 && m[6] == 0 && m[7] == 0
                && m[8] == 0 && m[9] == 0 && m[11] == 0 && m[15] == 1;
        if (planar) return new double[]{Math.copySign(natWidth(), m[0]), Math.copySign(natHeight(), m[5])};
        double[] f = frame();
        return new double[]{f[2] / m[0], f[3] / m[5]};
    }

    // ---- frame lifecycle ----

    void begin() {
        touched = 0;
    }

    /** Writes this frame's values and restores the ones no script touched this frame. */
    void finish() {
        boolean geometry = (touched & (TRANSFORM | POSITION)) != 0 || shiftX != 0;
        if (geometry) {
            node.setMatrix(buildMatrix());
            matrixSet = true;
        } else if (matrixSet) {
            node.setMatrix(null);
            matrixSet = false;
        }
        if ((touched & ALPHA) != 0) {
            node.setAlpha(alpha);
            dirty |= ALPHA;
        } else if ((dirty & ALPHA) != 0) {
            node.setAlpha(savedAlpha);
            dirty &= ~ALPHA;
        }
        touched = 0;
    }

    /** Back to the natural state. */
    void restore() {
        if (matrixSet) node.setMatrix(null);
        matrixSet = false;
        if ((dirty & ALPHA) != 0) node.setAlpha(savedAlpha);
        dirty = 0;
        touched = 0;
        shiftX = 0;
    }

    /** Local pixel matrix: p -> (pos - topLeft) + H(p - anchor), converted from points to pixels. */
    float[] buildMatrix() {
        double w = natWidth(), h = natHeight();
        double[] p = position();
        float[] H = T3D.homography(transform());
        float[] a = M3x3.translate((float) (p[0] + shiftX - natLeft()), (float) (p[1] - natTop()));
        a = M3x3.mul(a, H);
        a = M3x3.mul(a, M3x3.translate((float) (-w / 2), (float) (-h / 2)));
        float d = density;
        a = M3x3.mul(M3x3.scale(d), M3x3.mul(a, M3x3.scale(1 / d)));
        return a;
    }
}
