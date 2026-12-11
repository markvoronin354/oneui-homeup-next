package dev.stormovar.homeupnext.cylinder.engine;

/**
 * A view the effects can move: a page or an icon. Sizes and positions are in pixels.
 * Implemented over android.view.View in the app and the hook, and by fakes in tests.
 */
public interface Node {

    /** Natural (untransformed) left edge, in the page's coordinates (a page: its parent's). */
    float left();

    float top();

    float width();

    float height();

    float alpha();

    void setAlpha(float a);

    /**
     * Extra projective transform in the view's own pixel coordinates, applied on top of its layout
     * position (android.graphics.Matrix value order), or null to remove it.
     */
    void setMatrix(float[] m);
}
