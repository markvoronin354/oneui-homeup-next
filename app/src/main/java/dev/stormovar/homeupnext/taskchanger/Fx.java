package dev.stormovar.homeupnext.taskchanger;

import android.graphics.Camera;
import android.graphics.Matrix;

/**
 * The math behind every style and opening animation. Pure functions of a card's position, so the
 * hook inside One UI Home and the preview in the settings app draw exactly the same thing.
 *
 * Positions are in "steps": p = 0 is the card in the middle of the task changer, p = 1 the next
 * card along the scroll direction, p = -1 the previous one, with fractions while scrolling. Every
 * transform is built for a horizontal list in card-centred coordinates; vertical lists get the same
 * transform turned a quarter turn (see {@link #transform}).
 */
public final class Fx {

    private Fx() {
    }

    // ---- styles ---------------------------------------------------------------------------------

    public static final int NONE = 0, COVER_FLOW = 1, CAROUSEL = 2, CUBE = 3, ARC = 4, FAN = 5,
            DEPTH = 6, WAVE = 7, TUMBLE = 8, SPIRAL = 9;

    public static final String[] STYLE_NAMES = {
            "None", "Cover flow", "Carousel", "Cube", "Arc", "Fan", "Depth", "Wave", "Tumble", "Spiral",
    };
    public static final String[] STYLE_HINTS = {
            "One UI's own layout, untouched",
            "Side cards turn away like album covers",
            "Cards line the inside of a ring around you",
            "Cards fold over each other like faces of a cube",
            "Cards ride a gentle smile-shaped curve",
            "Cards spread like a hand of playing cards",
            "Cards sink into the distance away from the middle",
            "Cards bob up and down on a wave as you scroll",
            "Side cards tip back like a flip chart",
            "Cards twist around their centre as they pass",
    };

    // ---- opening animations ---------------------------------------------------------------------

    public static final int OPEN_NONE = 0, OPEN_SPREAD = 1, OPEN_RISE = 2, OPEN_POP = 3, OPEN_SWING = 4,
            OPEN_DEAL = 5;

    public static final String[] OPEN_NAMES = {"None", "Spread", "Rise", "Pop", "Swing", "Deal"};
    public static final String[] OPEN_HINTS = {
            "Cards appear the way One UI shows them",
            "Cards start stacked in the middle and fan out",
            "Cards float up from below, one after another",
            "Cards pop in with a little bounce",
            "Cards swing down from their top edge",
            "Cards fly in from the side like a dealt deck",
    };

    /** Delay between neighbouring cards in an opening animation. */
    public static final long STAGGER_MS = 55;

    // ---- result ---------------------------------------------------------------------------------

    /** What to do to one card: a transform about its centre, and how its colours change. */
    public static final class Result {
        public final Matrix matrix = new Matrix();
        /** 1 = normal brightness, 0 = black. */
        public float brightness = 1f;
        /** 1 = full colour, 0 = black and white. */
        public float saturation = 1f;
        public float alpha = 1f;
        /** Blur radius in pixels. */
        public float blurPx = 0f;
    }

    // ---- 3D helpers -----------------------------------------------------------------------------

    private static final Camera CAM = new Camera();
    private static final Matrix TMP = new Matrix(), ROT = new Matrix();
    /** Sign of Camera.rotateY that makes the right edge go away from you (and rotateX the bottom). */
    private static final float RIGHT_AWAY_Y, BOTTOM_AWAY_X;

    static {
        RIGHT_AWAY_Y = edgeAwaySign(true);
        BOTTOM_AWAY_X = edgeAwaySign(false);
    }

    /** Works the sign out numerically, so no assumption about Camera's conventions is needed. */
    private static float edgeAwaySign(boolean yAxis) {
        Camera c = new Camera();
        c.save();
        if (yAxis) c.rotateY(20);
        else c.rotateX(20);
        Matrix m = new Matrix();
        c.getMatrix(m);
        c.restore();
        // Length of the right (or bottom) edge versus the left (or top) edge after the turn.
        float[] pts = yAxis
                ? new float[]{100, -100, 100, 100, -100, -100, -100, 100}
                : new float[]{-100, 100, 100, 100, -100, -100, 100, -100};
        m.mapPoints(pts);
        float far = Math.abs(yAxis ? pts[3] - pts[1] : pts[2] - pts[0]);
        float near = Math.abs(yAxis ? pts[7] - pts[5] : pts[6] - pts[4]);
        return far < near ? 1f : -1f;
    }

    /**
     * Turns the card about the vertical axis through x = pivotX so that the edge on side
     * {@code awaySide} (+1 right, -1 left) moves away from you by {@code deg} degrees.
     */
    private static void turnY(Matrix out, float awaySide, float deg, float pivotX, float dist) {
        if (deg == 0f) return;
        CAM.save();
        CAM.setLocation(0, 0, -dist / 72f);
        CAM.rotateY(deg * awaySide * RIGHT_AWAY_Y);
        CAM.getMatrix(ROT);
        CAM.restore();
        ROT.preTranslate(-pivotX, 0);
        ROT.postTranslate(pivotX, 0);
        out.postConcat(ROT);
    }

    /** Same about the horizontal axis through y = pivotY; {@code awaySide} +1 bottom, -1 top. */
    private static void turnX(Matrix out, float awaySide, float deg, float pivotY, float dist) {
        if (deg == 0f) return;
        CAM.save();
        CAM.setLocation(0, 0, -dist / 72f);
        CAM.rotateX(deg * awaySide * BOTTOM_AWAY_X);
        CAM.getMatrix(ROT);
        CAM.restore();
        ROT.preTranslate(0, -pivotY);
        ROT.postTranslate(0, pivotY);
        out.postConcat(ROT);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ---- the transform --------------------------------------------------------------------------

    /**
     * Fills {@code r} for a card at position {@code p}.
     *
     * @param w        card size along the scroll direction (px)
     * @param h        card size across it (px)
     * @param step     distance between neighbouring card centres (px)
     * @param vertical the list scrolls up and down
     * @param openE    opening animation progress for this card, 0..1 (may overshoot), or 1 when done
     */
    public static void transform(Config cfg, float p, float w, float h, float step, boolean vertical,
                                 float openE, Result r) {
        Matrix m = r.matrix;
        m.reset();
        r.brightness = 1f;
        r.saturation = 1f;
        r.alpha = 1f;
        r.blurPx = 0f;
        if (!cfg.enabled) return;

        float k = cfg.intensity / 100f;
        float ap = Math.abs(p), s = Math.signum(p), a1 = Math.min(ap, 1f), a2 = Math.min(ap, 2f);
        float dist = Math.max(w, h) * 3.2f; // camera distance: mild, natural perspective

        switch (cfg.style) {
            case COVER_FLOW: {
                turnY(m, s, a1 * 55f * k, 0, dist);
                float sc = 1f - 0.08f * a2 * k;
                m.postScale(sc, sc);
                m.postTranslate(-s * w * 0.10f * a1 * k, 0);
                break;
            }
            case CAROUSEL: {
                turnY(m, -s, clamp(ap * 30f * k, 0f, 75f), 0, dist);
                float sc = 1f - 0.06f * a2 * k;
                m.postScale(sc, sc);
                break;
            }
            case CUBE: {
                // Hinged on the edge that faces the middle card.
                turnY(m, s, Math.min(a1 * 70f * k, 85f), -s * w / 2f, dist);
                break;
            }
            case ARC: {
                float pc = clamp(p, -3f, 3f);
                m.postRotate(pc * 7f * k);
                m.postTranslate(0, pc * pc * h * 0.05f * k);
                break;
            }
            case FAN: {
                m.postRotate(clamp(p, -4f, 4f) * 6f * k, 0, h * 1.25f);
                break;
            }
            case DEPTH: {
                float sc = Math.max(0.3f, 1f - Math.min(ap, 2.5f) * 0.13f * k);
                m.postScale(sc, sc);
                break;
            }
            case WAVE: {
                // Zig-zag at rest (up, down, up...), a rolling wave with a wobble while scrolling.
                m.postRotate((float) Math.sin(p * Math.PI) * 4f * k);
                m.postTranslate(0, (float) -Math.sin(p * Math.PI / 2) * h * 0.07f * k);
                break;
            }
            case TUMBLE: {
                turnX(m, -1f, a1 * 35f * k, 0, dist);
                float sc = 1f - 0.05f * a1;
                m.postScale(sc, sc);
                break;
            }
            case SPIRAL: {
                m.postRotate(clamp(p, -4f, 4f) * 20f * k);
                float sc = 1f - 0.10f * a2 * k;
                m.postScale(sc, sc);
                break;
            }
            default:
                break;
        }

        // Opening animation on top of the style.
        if (openE < 1f || openE > 1f) {
            float inv = 1f - openE;
            switch (cfg.open) {
                case OPEN_SPREAD: {
                    m.postTranslate(-p * step * inv, 0);
                    float sc = 0.9f + 0.1f * openE;
                    m.postScale(sc, sc);
                    r.alpha = ap < 0.5f ? 1f : clamp(openE * 1.6f, 0f, 1f);
                    break;
                }
                case OPEN_RISE: {
                    // "Rise" is along the cross axis: up in a horizontal list.
                    m.postTranslate(0, inv * h * 0.45f);
                    r.alpha = clamp(openE * 1.4f, 0f, 1f);
                    break;
                }
                case OPEN_POP: {
                    float sc = Math.max(0.05f, 0.55f + 0.45f * openE);
                    m.postScale(sc, sc);
                    r.alpha = clamp(openE * 2f, 0f, 1f);
                    break;
                }
                case OPEN_SWING: {
                    turnX(m, -1f, clamp(inv, 0f, 1f) * 75f, h / 2f, dist);
                    r.alpha = clamp(openE * 1.8f, 0f, 1f);
                    break;
                }
                case OPEN_DEAL: {
                    m.postRotate(inv * -14f);
                    m.postTranslate(inv * -(w * 1.6f + Math.abs(p) * step), inv * h * 0.15f);
                    r.alpha = clamp(openE * 2.5f, 0f, 1f);
                    break;
                }
                default:
                    break;
            }
        }

        // Colour: dim, black and white, and blur grow with distance from the middle.
        float far = Math.min(ap, 1.5f) / 1.5f;
        r.brightness = 1f - cfg.dim / 100f * far;
        if (cfg.mono) r.saturation = 1f - a1;
        if (cfg.blur > 0) r.blurPx = cfg.blur * a1; // dp, the caller converts

        if (vertical) {
            // The horizontal transform, turned a quarter turn: x (scroll axis) becomes y.
            TMP.setRotate(-90);
            TMP.postConcat(m);
            TMP.postRotate(90);
            m.set(TMP);
        }
    }

    /** Opening animation progress for a card {@code rank} places from the middle. */
    public static float openProgress(Config cfg, long sinceOpenMs, int rank) {
        if (cfg.open == OPEN_NONE) return 1f;
        android.animation.TimeInterpolator spring = springFor(cfg.open);
        long dur = durationFor(cfg.open);
        long t = sinceOpenMs - rank * STAGGER_MS;
        if (t <= 0) return 0f;
        if (t >= dur) return 1f;
        return spring.getInterpolation(t / (float) dur);
    }

    /** How long the whole opening runs with {@code cards} cards. */
    public static long openTotalMs(Config cfg, int cards) {
        if (cfg.open == OPEN_NONE) return 0;
        return durationFor(cfg.open) + Math.min(cards, 8) * STAGGER_MS;
    }

    private static dev.stormovar.homeupnext.ui.M3.Spring SPRING_SOFT, SPRING_BOUNCY;

    private static android.animation.TimeInterpolator springFor(int open) {
        if (SPRING_SOFT == null) {
            SPRING_SOFT = new dev.stormovar.homeupnext.ui.M3.Spring(0.82f, 220f);
            SPRING_BOUNCY = new dev.stormovar.homeupnext.ui.M3.Spring(0.5f, 320f);
        }
        return open == OPEN_POP || open == OPEN_SWING ? SPRING_BOUNCY : SPRING_SOFT;
    }

    private static long durationFor(int open) {
        springFor(open);
        return open == OPEN_POP || open == OPEN_SWING ? SPRING_BOUNCY.durationMs : SPRING_SOFT.durationMs;
    }
}
