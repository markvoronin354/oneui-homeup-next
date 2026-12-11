package dev.stormovar.homeupnext.taskchanger;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Applies the styles to the cards of one task changer, once per frame. Shared by the hook (on One
 * UI Home's real cards) and the settings preview (on drawn ones), so both look the same.
 *
 * It never touches the properties One UI animates (translation, scale, rotation, alpha). The style
 * goes into each card's animation matrix and the colours into its render effect: two extra layers
 * the system composes on top, which One UI doesn't use, so nothing fights over them and switching
 * off restores the card exactly.
 */
public final class CardEngine {

    /** Says which direct children of the container are cards. */
    /** Logs every card's geometry each frame to logcat (tag TaskFx), for the debug option. */
    public static volatile boolean trace;

    public interface CardTest {
        boolean isCard(View child);
    }

    private static final class Applied {
        final Matrix matrix = new Matrix();
        boolean hasMatrix;
        long effectKey = Long.MIN_VALUE;
    }

    private final Map<View, Applied> touched = new WeakHashMap<>();
    private final Fx.Result res = new Fx.Result();
    private final Matrix anim = new Matrix(), whole = new Matrix(), viewMat = new Matrix();
    private final float[] pt = new float[2];
    private final Map<View, Integer> openRank = new HashMap<>();
    private long openStart = -1;
    private final Fx.Motion motion = new Fx.Motion();
    private final Fx.Sway sway = new Fx.Sway();
    private float vel, lastScroll;
    private long lastNs;
    private final Matrix own = new Matrix(), ownInv = new Matrix();
    private int lastCards;
    private boolean lastVertical;
    private float lastStep;

    public void startOpen(long now) {
        openStart = now;
        openRank.clear();
        // A fresh look: no leftover speed or sway from the last time.
        vel = 0;
        lastNs = 0;
        sway.reset();
    }

    public boolean opening(Config cfg, long now) {
        return openStart >= 0 && now - openStart < Fx.openTotalMs(cfg, Math.max(lastCards, 1)) + 32;
    }

    public int cardCount() {
        return lastCards;
    }

    public boolean vertical() {
        return lastVertical;
    }

    public float step() {
        return lastStep;
    }

    private static final class Card {
        View v;
        float cx, cy, w, h; // centre in the container's content coordinates, visual size
        float p;
        float push;         // the card's own translation across the list (swipe to close)
        int index;
    }

    private final List<Card> cards = new ArrayList<>();
    private final List<Card> pool = new ArrayList<>();

    private Card card(int i) {
        while (pool.size() <= i) pool.add(new Card());
        return pool.get(i);
    }

    private void measure(View v, Card c) {
        pt[0] = v.getWidth() / 2f;
        pt[1] = v.getHeight() / 2f;
        v.getMatrix().mapPoints(pt);
        c.v = v;
        c.cx = v.getLeft() + pt[0];
        c.cy = v.getTop() + pt[1];
        c.w = v.getWidth() * Math.abs(v.getScaleX());
        c.h = v.getHeight() * Math.abs(v.getScaleY());
        c.push = 0f;
    }

    /**
     * One frame. {@code density} converts the blur setting (dp) to pixels.
     *
     * @return true while something is still animating on its own (the opening), so the caller
     * keeps frames coming
     */
    public boolean frame(ViewGroup container, CardTest test, Config cfg, long now, float density) {
        cards.clear();
        int n = container.getChildCount();
        List<View> others = null;
        for (int i = 0; i < n; i++) {
            View ch = container.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
            if (test.isCard(ch)) {
                Card c = card(cards.size());
                measure(ch, c);
                c.index = cards.size();
                cards.add(c);
            } else if (cfg.satellites) {
                if (others == null) others = new ArrayList<>();
                others.add(ch);
            }
        }
        lastCards = cards.size();
        if (cards.isEmpty() || !cfg.enabled) {
            resetAll();
            return false;
        }

        // Which way the list runs, and how far apart the cards are.
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Card c : cards) {
            minX = Math.min(minX, c.cx);
            maxX = Math.max(maxX, c.cx);
            minY = Math.min(minY, c.cy);
            maxY = Math.max(maxY, c.cy);
        }
        boolean vertical = cards.size() > 1 ? (maxY - minY) > (maxX - minX) : lastVertical;
        float[] axis = new float[cards.size()];
        for (int i = 0; i < axis.length; i++) axis[i] = vertical ? cards.get(i).cy : cards.get(i).cx;
        Arrays.sort(axis);
        Card first = cards.get(0);
        float size = vertical ? first.h : first.w;
        float step = size;
        if (axis.length > 1) {
            float[] gaps = new float[axis.length - 1];
            for (int i = 0; i < gaps.length; i++) gaps[i] = axis[i + 1] - axis[i];
            Arrays.sort(gaps);
            step = gaps[gaps.length / 2];
        }
        step = Math.max(step, size * 0.15f);
        if (step <= 1f) step = 1f;
        lastVertical = vertical;
        lastStep = step;

        float ref = vertical ? container.getScrollY() + container.getHeight() / 2f
                : container.getScrollX() + container.getWidth() / 2f;
        for (Card c : cards) c.p = ((vertical ? c.cy : c.cx) - ref) / step;

        if (trace) {
            StringBuilder sb = new StringBuilder(96 + cards.size() * 90);
            sb.append("f ").append(System.nanoTime() / 1_000_000 % 100_000)
                    .append(" scroll ").append(container.getScrollX()).append(',').append(container.getScrollY())
                    .append(" step ").append(Math.round(step)).append(vertical ? " V" : " H");
            for (Card c : cards) {
                View v = c.v;
                sb.append(String.format(java.util.Locale.US, " | #%d %s l%d t%d tx%.0f ty%.0f s%.2f r%.1f ry%.1f a%.2f z%.1f cx%.0f p%.2f",
                        container.indexOfChild(v), Integer.toHexString(System.identityHashCode(v) & 0xfff),
                        v.getLeft(), v.getTop(), v.getTranslationX(), v.getTranslationY(), v.getScaleX(),
                        v.getRotation(), v.getRotationY(), v.getAlpha(), v.getZ(), c.cx, c.p));
            }
            android.util.Log.d("TaskFx", sb.toString());
        }

        // Swipe speed in cards per second (+ = cards moving right or down), smoothed.
        float scroll = vertical ? container.getScrollY() : container.getScrollX();
        long ns = System.nanoTime();
        if (lastNs != 0) {
            float dt = (ns - lastNs) / 1e9f;
            if (dt > 0f && dt < 0.1f) {
                float inst = -(scroll - lastScroll) / step / dt;
                vel += (inst - vel) * Math.min(1f, dt * 16f);
                if (inst == 0f && Math.abs(vel) < 0.02f) vel = 0f;
                if (cfg.sway) sway.step(vel, dt, cfg.intensity);
            }
        }
        lastNs = ns;
        lastScroll = scroll;
        if (!cfg.sway) sway.reset();

        // Swipe to close: a card pushed across the list (up, or sideways in a vertical list),
        // measured against the median so a layout that offsets every card doesn't count.
        float[] push = new float[cards.size()];
        for (int i = 0; i < push.length; i++) {
            View v = cards.get(i).v;
            push[i] = vertical ? v.getTranslationX() : v.getTranslationY();
        }
        float[] sorted = push.clone();
        Arrays.sort(sorted);
        float median = sorted.length >= 3 ? sorted[sorted.length / 2] : 0f;
        for (int i = 0; i < push.length; i++) {
            float off = push[i] - median;
            Card c = cards.get(i);
            float across = vertical ? c.w : c.h;
            // Horizontal lists close upward; vertical ones either way.
            float amount = vertical ? Math.abs(off) : -off;
            c.push = amount > 0f ? Math.min(1f, amount / Math.max(1f, across * 0.9f)) : 0f;
        }

        // Opening: rank cards by distance from the middle when it starts.
        boolean opening = openStart >= 0;
        if (opening && openRank.isEmpty()) {
            List<Card> byDist = new ArrayList<>(cards);
            byDist.sort((x, y) -> Float.compare(Math.abs(x.p), Math.abs(y.p)));
            for (int i = 0; i < byDist.size(); i++) openRank.put(byDist.get(i).v, i);
        }
        long since = opening ? now - openStart : Long.MAX_VALUE / 4;
        if (opening && since > Fx.openTotalMs(cfg, cards.size()) + 32) {
            openStart = -1;
            openRank.clear();
            opening = false;
        }

        for (Card c : cards) {
            float e = 1f;
            if (opening) {
                Integer rank = openRank.get(c.v);
                e = Fx.openProgress(cfg, since, rank == null ? 0 : rank);
            }
            float along = vertical ? c.h : c.w, across = vertical ? c.w : c.h;
            motion.index = c.index;
            motion.vel = vel;
            motion.sway = sway.angle;
            motion.close = c.push;
            Fx.transform(cfg, c.p, along, across, step, vertical, e, motion, res);
            // Card-centred transform -> the container's coordinates.
            whole.set(res.matrix);
            whole.preTranslate(-c.cx, -c.cy);
            whole.postTranslate(c.cx, c.cy);
            apply(c.v, whole, res, density);
        }

        // Icons and labels that sit on or just above a card move with it.
        if (others != null) {
            for (View o : others) {
                Card owner = ownerOf(o, vertical);
                if (owner == null) {
                    reset(o);
                    continue;
                }
                float e = 1f;
                if (opening) {
                    Integer rank = openRank.get(owner.v);
                    e = Fx.openProgress(cfg, since, rank == null ? 0 : rank);
                }
                float along = vertical ? owner.h : owner.w, across = vertical ? owner.w : owner.h;
                motion.index = owner.index;
                motion.vel = vel;
                motion.sway = sway.angle;
                motion.close = owner.push;
                Fx.transform(cfg, owner.p, along, across, step, vertical, e, motion, res);
                whole.set(res.matrix);
                whole.preTranslate(-owner.cx, -owner.cy);
                whole.postTranslate(owner.cx, owner.cy);
                apply(o, whole, res, density);
            }
        }

        // Views that were cards before but aren't now (dismissed, recycled).
        if (touched.size() > cards.size() + (others == null ? 0 : others.size())) {
            for (View v : new ArrayList<>(touched.keySet())) {
                if (v.getParent() != container) reset(v);
            }
        }
        return opening || vel != 0f || !sway.settled();
    }

    private final Card probe = new Card();

    private Card ownerOf(View o, boolean vertical) {
        measure(o, probe);
        Card best = null;
        float bestD = Float.MAX_VALUE;
        for (Card c : cards) {
            // Small next to the card, centred over it along the list, and on it or just above it.
            if (probe.w * probe.h > 0.35f * c.w * c.h) continue;
            float alongD = vertical ? Math.abs(probe.cy - c.cy) : Math.abs(probe.cx - c.cx);
            float alongHalf = (vertical ? c.h : c.w) / 2f;
            if (alongD > alongHalf) continue;
            if (vertical) {
                float left = c.cx - c.w / 2f, right = c.cx + c.w / 2f;
                if (probe.cx < left - c.w * 0.25f || probe.cx > right) continue;
            } else {
                float top = c.cy - c.h / 2f, bottom = c.cy + c.h / 2f;
                if (probe.cy < top - c.h * 0.25f || probe.cy > bottom) continue;
            }
            if (alongD < bestD) {
                bestD = alongD;
                best = c;
            }
        }
        return best;
    }

    private void apply(View v, Matrix inContainer, Fx.Result r, float density) {
        Applied a = touched.get(v);
        if (a == null) {
            a = new Applied();
            touched.put(v, a);
        }
        // The animation matrix works in the view's own frame, offset by its left/top.
        viewMat.set(inContainer);
        viewMat.preTranslate(v.getLeft(), v.getTop());
        viewMat.postTranslate(-v.getLeft(), -v.getTop());
        // RenderNode applies the animation matrix before the card's own transform (One UI's
        // translation, scale and rotation, e.g. Home Up's Tilt stack or a card being swiped away),
        // so conjugate by it: the style then lands on top of what One UI draws, around the card's
        // real centre.
        own.set(v.getMatrix());
        if (!own.isIdentity() && own.invert(ownInv)) {
            viewMat.preConcat(own);
            viewMat.postConcat(ownInv);
        }
        if (viewMat.isIdentity()) {
            if (a.hasMatrix) {
                v.setAnimationMatrix(null);
                a.hasMatrix = false;
            }
        } else if (!a.hasMatrix || !a.matrix.equals(viewMat)) {
            a.matrix.set(viewMat);
            anim.set(viewMat);
            v.setAnimationMatrix(new Matrix(anim));
            a.hasMatrix = true;
        }

        // Colours, quantised so a slow scroll doesn't rebuild the effect every frame.
        int qb = Math.round(r.brightness * 64), qs = Math.round(r.saturation * 64),
                qa = Math.round(r.alpha * 64), qr = Math.round(r.blurPx * density * 2);
        long key = ((long) qb << 48) | ((long) qs << 32) | ((long) qa << 16) | (qr & 0xFFFF);
        if (key == a.effectKey) return;
        a.effectKey = key;
        boolean plain = qb == 64 && qs == 64 && qa == 64 && qr == 0;
        if (plain) {
            v.setRenderEffect(null);
            return;
        }
        RenderEffect fx = null;
        if (qr > 0) {
            float rad = qr / 2f;
            fx = RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.DECAL);
        }
        if (qb != 64 || qs != 64 || qa != 64) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(qs / 64f);
            float b = qb / 64f;
            ColorMatrix dim = new ColorMatrix(new float[]{
                    b, 0, 0, 0, 0,
                    0, b, 0, 0, 0,
                    0, 0, b, 0, 0,
                    0, 0, 0, qa / 64f, 0});
            cm.postConcat(dim);
            ColorMatrixColorFilter f = new ColorMatrixColorFilter(cm);
            fx = fx == null ? RenderEffect.createColorFilterEffect(f) : RenderEffect.createColorFilterEffect(f, fx);
        }
        v.setRenderEffect(fx);
    }

    public void reset(View v) {
        Applied a = touched.remove(v);
        if (a == null) return;
        if (a.hasMatrix) v.setAnimationMatrix(null);
        if (a.effectKey != Long.MIN_VALUE) v.setRenderEffect(null);
    }

    /** Puts every card back exactly as One UI left it. */
    public void resetAll() {
        for (View v : new ArrayList<>(touched.keySet())) reset(v);
        touched.clear();
    }

    public boolean hasTouched() {
        return !touched.isEmpty();
    }
}
