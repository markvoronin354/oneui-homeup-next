package dev.stormovar.homeupnext.cylinder;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

import dev.stormovar.homeupnext.cylinder.engine.Cylinder;
import dev.stormovar.homeupnext.cylinder.engine.PageContext;

/**
 * A small mock home screen with three pages that runs the selected effects through the very same
 * engine the hook uses. Swipe it, or tap it for a demo swipe.
 */
final class PreviewPager extends FrameLayout {

    static final int COLS = 4, ROWS = 5, PAGES = 3;
    private static final int[] ICON_COUNTS = {20, 17, 9};
    private static final int[] COLORS = {
            0xFF34C759, 0xFF007AFF, 0xFFFF9500, 0xFFFF3B30, 0xFFAF52DE, 0xFF5AC8FA, 0xFFFFCC00,
            0xFFFF2D55, 0xFF5856D6, 0xFF30B0C7, 0xFFA2845E, 0xFF8E8E93,
    };
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final List<FrameLayout> pages = new ArrayList<>();
    private final List<List<View>> icons = new ArrayList<>();
    private final PageContext[] contexts = new PageContext[PAGES];
    private final float density;
    private Cylinder engine;
    private boolean enabled = true;
    private float scroll;       // px, 0 = first page
    private ValueAnimator anim;
    private int seed;

    private float downX, downY, downScroll;
    private boolean dragging;
    private VelocityTracker vt;
    private final int touchSlop;

    PreviewPager(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClipChildren(true);
        for (int p = 0; p < PAGES; p++) {
            FrameLayout page = new FrameLayout(c);
            page.setClipChildren(false);
            page.setClipToPadding(false);
            List<View> list = new ArrayList<>();
            for (int i = 0; i < ICON_COUNTS[p]; i++) {
                View v = new View(c);
                v.setBackground(rounded(COLORS[(i * 5 + p * 3) % COLORS.length], 13 * density));
                int size = Math.round(46 * density);
                page.addView(v, new LayoutParams(size, size));
                list.add(v);
            }
            addView(page, new LayoutParams(-1, -1));
            pages.add(page);
            icons.add(list);
        }
    }

    private static GradientDrawable rounded(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(r);
        return d;
    }

    void setEngine(Cylinder e, boolean on) {
        restore();
        engine = e;
        enabled = on;
        seed = (int) (Math.random() * Integer.MAX_VALUE);
        update();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        int size = Math.round(46 * density);
        float cellW = (w - 16 * density) / COLS;
        float top = 70 * density, gridH = h - top - 16 * density;   // top clears the replay button
        float cellH = gridH / ROWS;
        for (int p = 0; p < PAGES; p++) {
            List<View> list = icons.get(p);
            for (int i = 0; i < list.size(); i++) {
                int c = i % COLS, row = i / COLS;
                LayoutParams lp = new LayoutParams(size, size);
                lp.leftMargin = Math.round(8 * density + cellW * (c + 0.5f) - size / 2f);
                lp.topMargin = Math.round(top + cellH * (row + 0.5f) - size / 2f);
                list.get(i).setLayoutParams(lp);
            }
        }
        restore();
        for (int p = 0; p < PAGES; p++) contexts[p] = null;
        // New layout params set during layout only apply on the next pass: ask for it, then
        // run the effects on the laid-out icons.
        post(() -> {
            for (FrameLayout page : pages) page.requestLayout();
            post(this::update);
        });
    }

    private PageContext context(int p) {
        if (contexts[p] == null) {
            List<ViewNode> nodes = new ArrayList<>();
            for (View v : icons.get(p)) nodes.add(new ViewNode(v, pages.get(p)));
            contexts[p] = new PageContext(new ViewNode(pages.get(p), pages.get(p)), nodes, density, COLS, ROWS);
        }
        return contexts[p];
    }

    private void restore() {
        for (PageContext c : contexts) if (c != null) c.restore();
    }

    /** Places the pages for the current scroll and runs the effects on the visible ones. */
    private void update() {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        for (int p = 0; p < PAGES; p++) pages.get(p).setTranslationX(p * w - scroll);
        if (engine != null) engine.setScreen(w, h, density);
        boolean moving = Math.abs(scroll - Math.round(scroll / w) * w) > 0.5f;
        for (int p = 0; p < PAGES; p++) {
            float offset = scroll - p * w;
            if (!enabled || engine == null || !moving || Math.abs(offset) >= w) {
                if (contexts[p] != null) contexts[p].restore();
                continue;
            }
            PageContext ctx = context(p);
            ctx.begin();
            engine.manipulate(ctx, offset, w, h, seed);
            ctx.finish();
        }
    }

    private void setScroll(float s) {
        scroll = s;
        update();
    }

    /** Demo: swipe to the next page and back. */
    void demo() {
        int w = getWidth();
        if (w == 0) return;
        if (anim != null) anim.cancel();
        int from = Math.round(scroll / w);
        int to = from + 1 < PAGES ? from + 1 : from - 1;
        seed = (int) (Math.random() * Integer.MAX_VALUE);
        ValueAnimator a = ValueAnimator.ofFloat(scroll, to * w);
        a.setDuration(900);
        a.setInterpolator(new PathInterpolator(0.45f, 0f, 0.2f, 1f));
        a.addUpdateListener(v -> setScroll((float) v.getAnimatedValue()));
        anim = a;
        a.start();
    }

    private void settle(float velocity) {
        int w = getWidth();
        int page = Math.round(scroll / w);
        if (Math.abs(velocity) > 600 * density) page = velocity < 0 ? (int) Math.ceil(scroll / w) : (int) Math.floor(scroll / w);
        page = Math.max(0, Math.min(PAGES - 1, page));
        if (anim != null) anim.cancel();
        ValueAnimator a = ValueAnimator.ofFloat(scroll, page * w);
        a.setDuration(380);
        a.setInterpolator(EASE);
        a.addUpdateListener(v -> setScroll((float) v.getAnimatedValue()));
        anim = a;
        a.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int w = getWidth();
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (anim != null) anim.cancel();
                downX = e.getX();
                downY = e.getY();
                downScroll = scroll;
                dragging = false;
                seed = (int) (Math.random() * Integer.MAX_VALUE);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(e.getY() - downY)) {
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    float s = downScroll - dx;
                    float max = (PAGES - 1) * w;
                    if (s < 0) s = s / 3f;
                    if (s > max) s = max + (s - max) / 3f;
                    setScroll(s);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                vt.computeCurrentVelocity(1000);
                float v = vt.getXVelocity();
                vt.recycle();
                vt = null;
                if (dragging) settle(v);
                else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    performClick();
                    demo();
                }
                dragging = false;
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    void stop() {
        if (anim != null) anim.cancel();
    }
}
