package dev.stormovar.homeupnext.cylinder;

import android.graphics.Matrix;
import android.view.View;
import android.view.ViewParent;

import dev.stormovar.homeupnext.cylinder.engine.Node;

/**
 * A real view for the effect engine. Positions are measured relative to {@code page} (for the
 * page itself: in its parent). The effect is applied with View.setAnimationMatrix, a full 3x3
 * projective matrix that RenderNode applies on top of the view's own properties, so One UI Home's
 * own translation/alpha animations keep working underneath.
 */
final class ViewNode implements Node {

    final View view;
    private final View page;
    private final Matrix matrix = new Matrix();

    ViewNode(View view, View page) {
        this.view = view;
        this.page = page;
    }

    @Override
    public float left() {
        if (view == page) return view.getLeft() + view.getTranslationX();
        float x = 0;
        View v = view;
        while (v != null && v != page) {
            x += v.getLeft() + v.getTranslationX();
            ViewParent p = v.getParent();
            if (!(p instanceof View)) break;
            v = (View) p;
            if (v != page) x -= v.getScrollX();
        }
        return x - (page != null ? page.getScrollX() : 0);
    }

    @Override
    public float top() {
        if (view == page) return view.getTop() + view.getTranslationY();
        float y = 0;
        View v = view;
        while (v != null && v != page) {
            y += v.getTop() + v.getTranslationY();
            ViewParent p = v.getParent();
            if (!(p instanceof View)) break;
            v = (View) p;
            if (v != page) y -= v.getScrollY();
        }
        return y - (page != null ? page.getScrollY() : 0);
    }

    @Override
    public float width() {
        return view.getWidth();
    }

    @Override
    public float height() {
        return view.getHeight();
    }

    @Override
    public float alpha() {
        return view.getAlpha();
    }

    @Override
    public void setAlpha(float a) {
        view.setAlpha(a);
    }

    @Override
    public void setMatrix(float[] m) {
        if (m == null) {
            view.setAnimationMatrix(null);
            return;
        }
        // The engine's matrix is relative to where the view shows (layout + translation). RenderNode
        // applies the animation matrix before the view's translation, so move it into that space.
        float tx = view.getTranslationX(), ty = view.getTranslationY();
        matrix.setValues(m);
        if (tx != 0 || ty != 0) {
            matrix.preTranslate(-tx, -ty);
            matrix.postTranslate(tx, ty);
        }
        view.setAnimationMatrix(matrix);
    }
}
