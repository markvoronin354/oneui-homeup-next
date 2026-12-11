package dev.stormovar.homeupnext.ui;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.TextView;

/**
 * A tiny Material 3 Expressive kit built on framework views only (the app has no AndroidX, and
 * the APK doubles as the Xposed module, so it stays small). Colours come from the wallpaper
 * (dynamic colour) through the system's tonal palette; motion uses real damped springs.
 */
public final class M3 {

    private M3() {
    }

    // ---- colour ---------------------------------------------------------------------------------

    /** Material 3 colour roles, resolved from the system's dynamic palette. */
    public static final class Colors {
        public final boolean dark;
        public int primary, onPrimary, primaryContainer, onPrimaryContainer;
        public int secondary, secondaryContainer, onSecondaryContainer;
        public int tertiary, tertiaryContainer, onTertiaryContainer;
        public int surface, surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest;
        public int onSurface, onSurfaceVariant, outline, outlineVariant;

        public Colors(Context c) {
            dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            if (Build.VERSION.SDK_INT >= 34) fromRoles(c);
            else fromTones(c);
            oneUi();
        }

        /**
         * One UI look, like Good Lock's Home Up: Samsung blue accent on neutral greys (black
         * background and #252525 cards in dark mode) instead of wallpaper colours. Tertiary roles
         * keep the wallpaper's colour for the few accents that use it.
         */
        private void oneUi() {
            if (dark) {
                primary = 0xFF3E82F7;
                onPrimary = 0xFFFFFFFF;
                primaryContainer = 0xFF1C3561;
                onPrimaryContainer = 0xFFD9E5FF;
                secondary = 0xFF9DB4E0;
                secondaryContainer = 0xFF262B35;
                onSecondaryContainer = 0xFFDCE3F0;
                surface = 0xFF000000;
                surfaceContainerLow = 0xFF121212;
                surfaceContainer = 0xFF1C1C1C;
                surfaceContainerHigh = 0xFF252525;
                surfaceContainerHighest = 0xFF333333;
                onSurface = 0xFFFAFAFA;
                onSurfaceVariant = 0xFFA3A3A3;
                outline = 0xFF8C8C8C;
                outlineVariant = 0xFF3D3D3D;
            } else {
                primary = 0xFF0072DE;
                onPrimary = 0xFFFFFFFF;
                primaryContainer = 0xFFD8E6FF;
                onPrimaryContainer = 0xFF00285A;
                secondary = 0xFF4A6290;
                secondaryContainer = 0xFFE4E9F2;
                onSecondaryContainer = 0xFF1A2333;
                surface = 0xFFF4F4F4;
                surfaceContainerLow = 0xFFF9F9F9;
                surfaceContainer = 0xFFFCFCFC;
                surfaceContainerHigh = 0xFFFFFFFF;
                surfaceContainerHighest = 0xFFE6E6E6;
                onSurface = 0xFF111111;
                onSurfaceVariant = 0xFF6E6E6E;
                outline = 0xFF8A8A8A;
                outlineVariant = 0xFFE0E0E0;
            }
        }

        private void fromRoles(Context c) {
            if (dark) {
                primary = c.getColor(android.R.color.system_primary_dark);
                onPrimary = c.getColor(android.R.color.system_on_primary_dark);
                primaryContainer = c.getColor(android.R.color.system_primary_container_dark);
                onPrimaryContainer = c.getColor(android.R.color.system_on_primary_container_dark);
                secondary = c.getColor(android.R.color.system_secondary_dark);
                secondaryContainer = c.getColor(android.R.color.system_secondary_container_dark);
                onSecondaryContainer = c.getColor(android.R.color.system_on_secondary_container_dark);
                tertiary = c.getColor(android.R.color.system_tertiary_dark);
                tertiaryContainer = c.getColor(android.R.color.system_tertiary_container_dark);
                onTertiaryContainer = c.getColor(android.R.color.system_on_tertiary_container_dark);
                surface = c.getColor(android.R.color.system_surface_dark);
                surfaceContainerLow = c.getColor(android.R.color.system_surface_container_low_dark);
                surfaceContainer = c.getColor(android.R.color.system_surface_container_dark);
                surfaceContainerHigh = c.getColor(android.R.color.system_surface_container_high_dark);
                surfaceContainerHighest = c.getColor(android.R.color.system_surface_container_highest_dark);
                onSurface = c.getColor(android.R.color.system_on_surface_dark);
                onSurfaceVariant = c.getColor(android.R.color.system_on_surface_variant_dark);
                outline = c.getColor(android.R.color.system_outline_dark);
                outlineVariant = c.getColor(android.R.color.system_outline_variant_dark);
            } else {
                primary = c.getColor(android.R.color.system_primary_light);
                onPrimary = c.getColor(android.R.color.system_on_primary_light);
                primaryContainer = c.getColor(android.R.color.system_primary_container_light);
                onPrimaryContainer = c.getColor(android.R.color.system_on_primary_container_light);
                secondary = c.getColor(android.R.color.system_secondary_light);
                secondaryContainer = c.getColor(android.R.color.system_secondary_container_light);
                onSecondaryContainer = c.getColor(android.R.color.system_on_secondary_container_light);
                tertiary = c.getColor(android.R.color.system_tertiary_light);
                tertiaryContainer = c.getColor(android.R.color.system_tertiary_container_light);
                onTertiaryContainer = c.getColor(android.R.color.system_on_tertiary_container_light);
                surface = c.getColor(android.R.color.system_surface_light);
                surfaceContainerLow = c.getColor(android.R.color.system_surface_container_low_light);
                surfaceContainer = c.getColor(android.R.color.system_surface_container_light);
                surfaceContainerHigh = c.getColor(android.R.color.system_surface_container_high_light);
                surfaceContainerHighest = c.getColor(android.R.color.system_surface_container_highest_light);
                onSurface = c.getColor(android.R.color.system_on_surface_light);
                onSurfaceVariant = c.getColor(android.R.color.system_on_surface_variant_light);
                outline = c.getColor(android.R.color.system_outline_light);
                outlineVariant = c.getColor(android.R.color.system_outline_variant_light);
            }
        }

        /** Android 13: build the roles from the raw tonal palettes. */
        private void fromTones(Context c) {
            if (dark) {
                primary = c.getColor(android.R.color.system_accent1_200);
                onPrimary = c.getColor(android.R.color.system_accent1_800);
                primaryContainer = c.getColor(android.R.color.system_accent1_700);
                onPrimaryContainer = c.getColor(android.R.color.system_accent1_100);
                secondary = c.getColor(android.R.color.system_accent2_200);
                secondaryContainer = c.getColor(android.R.color.system_accent2_700);
                onSecondaryContainer = c.getColor(android.R.color.system_accent2_100);
                tertiary = c.getColor(android.R.color.system_accent3_200);
                tertiaryContainer = c.getColor(android.R.color.system_accent3_700);
                onTertiaryContainer = c.getColor(android.R.color.system_accent3_100);
                int n900 = c.getColor(android.R.color.system_neutral1_900);
                int n800 = c.getColor(android.R.color.system_neutral1_800);
                surface = mix(n900, 0xFF000000, 0.25f);
                surfaceContainerLow = n900;
                surfaceContainer = mix(n900, n800, 0.2f);
                surfaceContainerHigh = mix(n900, n800, 0.5f);
                surfaceContainerHighest = mix(n900, n800, 0.8f);
                onSurface = c.getColor(android.R.color.system_neutral1_100);
                onSurfaceVariant = c.getColor(android.R.color.system_neutral2_200);
                outline = c.getColor(android.R.color.system_neutral2_400);
                outlineVariant = c.getColor(android.R.color.system_neutral2_700);
            } else {
                primary = c.getColor(android.R.color.system_accent1_600);
                onPrimary = c.getColor(android.R.color.system_accent1_0);
                primaryContainer = c.getColor(android.R.color.system_accent1_100);
                onPrimaryContainer = c.getColor(android.R.color.system_accent1_900);
                secondary = c.getColor(android.R.color.system_accent2_600);
                secondaryContainer = c.getColor(android.R.color.system_accent2_100);
                onSecondaryContainer = c.getColor(android.R.color.system_accent2_900);
                tertiary = c.getColor(android.R.color.system_accent3_600);
                tertiaryContainer = c.getColor(android.R.color.system_accent3_100);
                onTertiaryContainer = c.getColor(android.R.color.system_accent3_900);
                int n10 = c.getColor(android.R.color.system_neutral1_10);
                int n50 = c.getColor(android.R.color.system_neutral1_50);
                int n100 = c.getColor(android.R.color.system_neutral1_100);
                surface = mix(n10, n50, 0.4f);
                surfaceContainerLow = mix(n10, n50, 0.7f);
                surfaceContainer = n50;
                surfaceContainerHigh = mix(n50, n100, 0.4f);
                surfaceContainerHighest = mix(n50, n100, 0.8f);
                onSurface = c.getColor(android.R.color.system_neutral1_900);
                onSurfaceVariant = c.getColor(android.R.color.system_neutral2_700);
                outline = c.getColor(android.R.color.system_neutral2_500);
                outlineVariant = c.getColor(android.R.color.system_neutral2_200);
            }
        }
    }

    public static int mix(int a, int b, float t) {
        int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    public static int alpha(int color, float a) {
        return (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | (color & 0xFFFFFF);
    }

    // ---- motion ---------------------------------------------------------------------------------
    // Material 3 Expressive motion scheme: spatial springs may overshoot, effect springs never do.

    public static final float FAST_SPATIAL_DAMPING = 0.6f, FAST_SPATIAL_STIFFNESS = 800f;
    public static final float SPATIAL_DAMPING = 0.8f, SPATIAL_STIFFNESS = 380f;
    public static final float EFFECTS_DAMPING = 1f, EFFECTS_STIFFNESS = 1600f;

    /** A damped spring (unit mass) running from 0 to 1, as an interpolator over its settle time. */
    public static final class Spring implements TimeInterpolator {
        public final float damping, omega;
        public final long durationMs;

        public Spring(float damping, float stiffness) {
            this.damping = damping;
            this.omega = (float) Math.sqrt(stiffness);
            // Settled within ~0.1 % of the distance.
            float decay = damping * omega;
            durationMs = Math.max(120, Math.min(1400, Math.round(7f / decay * 1000f)));
        }

        @Override
        public float getInterpolation(float input) {
            if (input >= 1f) return 1f;
            double t = input * durationMs / 1000.0;
            double z = damping, w = omega;
            if (z < 1) {
                double wd = w * Math.sqrt(1 - z * z);
                return (float) (1 - Math.exp(-z * w * t) * (Math.cos(wd * t) + z * w / wd * Math.sin(wd * t)));
            }
            return (float) (1 - Math.exp(-w * t) * (1 + w * t));
        }
    }

    public interface FloatSink {
        void set(float v);
    }

    /** Animates from {@code from} to {@code to} on a spring. Cancel the returned animator to stop. */
    public static ValueAnimator spring(float from, float to, float damping, float stiffness, FloatSink sink) {
        Spring s = new Spring(damping, stiffness);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(s.durationMs);
        a.setInterpolator(s);
        a.addUpdateListener(v -> sink.set(from + (to - from) * (float) v.getAnimatedValue()));
        a.start();
        return a;
    }

    /** One-dimensional animated value that retargets smoothly when interrupted. */
    public static final class Value {
        public float current;
        private ValueAnimator anim;
        private final float damping, stiffness;
        private final View owner;

        public Value(View owner, float initial, float damping, float stiffness) {
            this.owner = owner;
            this.current = initial;
            this.damping = damping;
            this.stiffness = stiffness;
        }

        public void animateTo(float target) {
            if (anim != null) anim.cancel();
            anim = spring(current, target, damping, stiffness, v -> {
                current = v;
                owner.invalidate();
            });
        }

        public void snapTo(float v) {
            if (anim != null) anim.cancel();
            current = v;
            owner.invalidate();
        }
    }

    // ---- shape ----------------------------------------------------------------------------------

    public static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    /** Corner radii for a card inside a connected group: big outside corners, small inside ones. */
    public static float[] groupRadii(float outer, float inner, boolean first, boolean last) {
        float t = first ? outer : inner, b = last ? outer : inner;
        return new float[]{t, t, t, t, b, b, b, b};
    }

    /** Press feedback: the shape squishes (corners shrink) and the view gives a little. */
    public static void pressMorph(View v, GradientDrawable bg, float rest, float pressed) {
        v.setOnTouchListener(morphListener(v, bg, rest, pressed));
    }

    /** The touch listener behind {@link #pressMorph}, for views that need to add their own. */
    public static View.OnTouchListener morphListener(View v, GradientDrawable bg, float rest, float pressed) {
        final float[] cur = {rest};
        final ValueAnimator[] run = {null};
        return (view, e) -> {
            float target;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    target = pressed;
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    target = rest;
                    break;
                default:
                    return false;
            }
            if (run[0] != null) run[0].cancel();
            float from = cur[0];
            float s0 = v.getScaleX(), s1 = target == pressed ? 0.97f : 1f;
            run[0] = spring(0f, 1f, FAST_SPATIAL_DAMPING, FAST_SPATIAL_STIFFNESS, p -> {
                cur[0] = from + (target - from) * p;
                bg.setCornerRadius(Math.max(0, cur[0]));
                float sc = s0 + (s1 - s0) * p;
                v.setScaleX(sc);
                v.setScaleY(sc);
            });
            return false;
        };
    }

    // ---- type -----------------------------------------------------------------------------------

    public static Typeface font(int weight) {
        return Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false);
    }

    public static TextView text(Context c, CharSequence s, float sp, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(font(weight));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    // ---- haptics --------------------------------------------------------------------------------

    public static void haptic(View v, boolean on) {
        v.performHapticFeedback(Build.VERSION.SDK_INT >= 34
                ? (on ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF)
                : HapticFeedbackConstants.CLOCK_TICK);
    }

    public static void tick(View v) {
        v.performHapticFeedback(Build.VERSION.SDK_INT >= 34
                ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK : HapticFeedbackConstants.CLOCK_TICK);
    }

    public static void confirm(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    public static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }
}
