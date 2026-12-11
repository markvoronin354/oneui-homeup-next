package dev.stormovar.homeupnext.unlock;

import dev.stormovar.homeupnext.ui.*;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings screen with a live preview, in Material 3 Expressive: dynamic colour, big rounded
 * containers, bold type, springy shape-morphing controls. Built in code to keep the module tiny.
 * Settings are read by One UI Home through {@link SettingsProvider} at the next screen-off.
 */
public class SettingsActivity extends Activity {

    private static final int COLS = 4, ROWS = 5;
    private static final int[] ICON_COLORS = {
            0xFF34C759, 0xFF007AFF, 0xFFFF9500, 0xFFFF3B30, 0xFFAF52DE, 0xFF5AC8FA, 0xFFFFCC00,
            0xFFFF2D55, 0xFF5856D6, 0xFF30B0C7, 0xFFA2845E, 0xFF8E8E93,
    };

    private SharedPreferences prefs;
    private Anim.Config cfg;
    private M3.Colors col;

    private FrameLayout preview;
    private final List<View> gridIcons = new ArrayList<>();
    private final List<View> dockIcons = new ArrayList<>();
    private ValueAnimator running;
    private TextView previewStyle, previewOff, styleInfo;
    private View settingsBox;
    private final List<Runnable> refreshers = new ArrayList<>();

    // ---- lifecycle ------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        prefs = getSharedPreferences(SettingsProvider.PREFS, MODE_PRIVATE);
        cfg = Anim.Config.from(prefs);
        col = new M3.Colors(this);
        setupWindow();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);

        content.addView(hero());
        content.addView(buildPreview(), lp(-1, dp(420), 20));
        content.addView(masterCard(), lp(-1, -2, 12));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        settingsBox = box;

        box.addView(sectionLabel("Style"));
        box.addView(styleGrid());
        styleInfo = M3.text(this, "", 15, 400, col.onSecondaryContainer);
        styleInfo.setLineSpacing(0, 1.2f);
        styleInfo.setPadding(dp(20), dp(18), dp(20), dp(18));
        styleInfo.setBackground(M3.rounded(col.secondaryContainer, dp(24)));
        box.addView(styleInfo, lp(-1, -2, 8));

        box.addView(sectionLabel("Timing"));
        List<View> timing = new ArrayList<>();
        timing.add(slider("Speed", 50, 200, () -> cfg.speed, v -> cfg.speed = v,
                v -> String.format(Locale.US, "%.2f×", v), v -> v < 0.99f ? "Slower than iPhone" : v > 1.01f ? "Faster than iPhone" : "Same as iPhone"));
        timing.add(slider("Spread", 0, 200, () -> cfg.stagger, v -> cfg.stagger = v,
                v -> v < 0.01f ? "Off" : String.format(Locale.US, "%.0f%%", v * 100),
                v -> v < 0.01f ? "Every icon lands together" : "Icons land one after another"));
        timing.add(slider("Zoom & travel", 30, 200, () -> cfg.zoom, v -> cfg.zoom = v,
                v -> String.format(Locale.US, "%.0f%%", v * 100), v -> "How far icons start from their place"));
        timing.add(slider("Fade in", 0, 60, () -> cfg.fade, v -> cfg.fade = v,
                v -> v < 0.005f ? "Off" : String.format(Locale.US, "%.0f ms", v * 1000),
                v -> v < 0.005f ? "Icons appear at full opacity" : "Each icon fades in as it moves"));
        box.addView(group(timing));

        box.addView(sectionLabel("More"));
        List<View> more = new ArrayList<>();
        more.add(switchRow("Animate the dock", "Dock icons join in just after the grid",
                () -> cfg.dock, v -> cfg.dock = v));
        more.add(switchRow("Debug popups", "Show toasts from One UI Home while testing",
                () -> cfg.debug, v -> cfg.debug = v));
        box.addView(group(more));

        box.addView(resetButton(), lp(-1, dp(64), 28));

        TextView foot = M3.text(this, "Changes apply the next time you unlock.\nTap the preview to replay it.",
                13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        box.addView(foot, lp(-1, -2, 20));

        content.addView(box);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(col.surface);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.addView(content, new ViewGroup.LayoutParams(-1, -2));
        int side = dp(16);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(side + b.left, b.top + dp(12), side + b.right, b.bottom + dp(32));
            return WindowInsets.CONSUMED;
        });
        setContentView(sv);

        updateStyleInfo(false);
        updateEnabled(false);
        enter(content);
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setBackgroundColor(col.surface);
        WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(col.dark ? 0 : light, light);
        }
    }

    /** Sections rise into place one after another on a spring. */
    private void enter(LinearLayout content) {
        M3.Spring s = new M3.Spring(0.8f, 300f);
        int i = 0;
        for (int k = 0; k < content.getChildCount(); k++) {
            View v = content.getChildAt(k);
            List<View> parts = new ArrayList<>();
            if (v == settingsBox) {
                LinearLayout b = (LinearLayout) v;
                for (int j = 0; j < b.getChildCount(); j++) parts.add(b.getChildAt(j));
            } else parts.add(v);
            for (View p : parts) {
                p.setAlpha(0f);
                p.setTranslationY(dp(48));
                p.animate().alpha(1f).setDuration(260).setStartDelay(i * 35L).start();
                p.animate().translationY(0f).setInterpolator(s).setDuration(s.durationMs)
                        .setStartDelay(i * 35L).start();
                i++;
            }
        }
    }

    // ---- header ---------------------------------------------------------------------------------

    private View hero() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(dp(8), dp(28), dp(8), 0);

        String version = "";
        try {
            version = " · v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView chip = M3.text(this, "HomeUp Next" + version, 13, 600, col.onTertiaryContainer);
        chip.setPadding(dp(14), dp(8), dp(14), dp(8));
        chip.setBackground(M3.rounded(col.tertiaryContainer, dp(50)));
        h.addView(chip, new LinearLayout.LayoutParams(-2, -2));

        TextView title = M3.text(this, "Unlock\nanimation", 52, 800, col.onSurface);
        title.setLetterSpacing(-0.03f);
        title.setLineSpacing(0, 0.92f);
        title.setPadding(0, dp(18), 0, 0);
        h.addView(title);

        TextView sub = M3.text(this, "Home screen icons fly in, iPhone style, every time you unlock.",
                17, 400, col.onSurfaceVariant);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(12), dp(24), 0);
        h.addView(sub);
        return h;
    }

    private TextView sectionLabel(String s) {
        TextView t = M3.text(this, s, 22, 700, col.primary);
        t.setPadding(dp(8), dp(36), dp(8), dp(14));
        return t;
    }

    // ---- preview --------------------------------------------------------------------------------

    private View buildPreview() {
        preview = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                M3.mix(col.primary, 0xFF000000, 0.55f),
                M3.mix(col.tertiary, 0xFF000000, 0.5f),
                M3.mix(col.secondary, 0xFF000000, 0.6f)});
        bg.setCornerRadius(dp(40));
        preview.setBackground(bg);
        preview.setClipToOutline(true);
        preview.setOnClickListener(v -> playPreview());
        preview.setContentDescription("Animation preview. Tap to replay.");

        int n = 0;
        for (int i = 0; i < COLS * ROWS; i++) gridIcons.add(icon(ICON_COLORS[n++ % ICON_COLORS.length]));
        for (int i = 0; i < COLS; i++) dockIcons.add(icon(ICON_COLORS[(n++ + 5) % ICON_COLORS.length]));
        for (View v : gridIcons) preview.addView(v);
        for (View v : dockIcons) preview.addView(v);

        // Frosted dock shelf behind the dock icons.
        View shelf = new View(this);
        shelf.setBackground(M3.rounded(0x33FFFFFF, dp(28)));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, dp(72), Gravity.BOTTOM);
        slp.setMargins(dp(10), 0, dp(10), dp(10));
        preview.addView(shelf, 0, slp);

        previewStyle = M3.text(this, "", 14, 700, Color.WHITE);
        previewStyle.setPadding(dp(14), dp(9), dp(14), dp(9));
        previewStyle.setBackground(M3.rounded(0x40FFFFFF, dp(50)));
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        pl.setMargins(dp(16), dp(16), 0, 0);
        preview.addView(previewStyle, pl);

        ReplayButton replay = new ReplayButton(this, col.primaryContainer, col.onPrimaryContainer);
        replay.setOnClickListener(v -> {
            M3.confirm(v);
            playPreview();
        });
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        rl.setMargins(0, dp(10), dp(10), 0);
        preview.addView(replay, rl);

        previewOff = M3.text(this, "Animation is off", 18, 700, col.onSurface);
        previewOff.setPadding(dp(22), dp(14), dp(22), dp(14));
        previewOff.setBackground(M3.rounded(col.surfaceContainerHighest, dp(50)));
        preview.addView(previewOff, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        preview.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l == or - ol && b - t == ob - ot) return;
                placeIcons(r - l, b - t);
                v.postDelayed(SettingsActivity.this::playPreview, 250);
            }
        });
        return preview;
    }

    private View icon(int color) {
        View v = new View(this);
        v.setBackground(M3.rounded(color, dp(13)));
        v.setElevation(dp(2));
        return v;
    }

    private void placeIcons(int w, int h) {
        int size = dp(46);
        float cellW = (w - dp(16)) / (float) COLS;
        float top = dp(76), gridH = h - top - dp(100);
        float cellH = gridH / ROWS;
        for (int i = 0; i < gridIcons.size(); i++) {
            int c = i % COLS, r = i / COLS;
            place(gridIcons.get(i), size, dp(8) + cellW * (c + 0.5f), top + cellH * (r + 0.5f));
        }
        float dockY = h - dp(46);
        for (int i = 0; i < dockIcons.size(); i++)
            place(dockIcons.get(i), size, dp(8) + cellW * (i + 0.5f), dockY);
    }

    private static void place(View v, int size, float cx, float cy) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.leftMargin = Math.round(cx - size / 2f);
        lp.topMargin = Math.round(cy - size / 2f);
        v.setLayoutParams(lp);
    }

    private void playPreview() {
        if (running != null) running.end();
        running = null;
        if (!cfg.enabled || preview.getWidth() == 0) return;
        float cx = preview.getWidth() / 2f, cy = preview.getHeight() / 2f, h = preview.getHeight();
        List<View> views = new ArrayList<>(gridIcons);
        if (cfg.dock) views.addAll(dockIcons);
        int n = views.size();
        float[] xs = new float[n], ys = new float[n], ws = new float[n];
        boolean[] docks = new boolean[n];
        for (int i = 0; i < n; i++) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) views.get(i).getLayoutParams();
            xs[i] = lp.leftMargin + lp.width / 2f;
            ys[i] = lp.topMargin + lp.height / 2f;
            ws[i] = lp.width;
            docks[i] = i >= gridIcons.size();
        }
        List<Anim.Item> items = Anim.build(views, xs, ys, ws, docks, cx, cy, h, cfg);
        final Anim.Config c = cfg;
        for (Anim.Item it : items) it.apply(c, 0f);
        running = Anim.run(items, c, null);
    }

    // ---- master switch --------------------------------------------------------------------------

    private View masterCard() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(22), dp(20), dp(22));
        GradientDrawable bg = M3.rounded(cfg.enabled ? col.primaryContainer : col.surfaceContainerHighest, dp(32));
        row.setBackground(bg);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = M3.text(this, "Use unlock animation", 20, 700, col.onSurface);
        TextView sub = M3.text(this, "", 14, 400, col.onSurfaceVariant);
        sub.setPadding(0, dp(6), 0, 0);
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);

        final int[] curBg = {bg.getColor() != null ? bg.getColor().getDefaultColor() : col.primaryContainer};
        final ValueAnimator[] colorAnim = {null};
        Runnable paint = () -> {
            boolean on = cfg.enabled;
            int fg = on ? col.onPrimaryContainer : col.onSurface;
            title.setTextColor(fg);
            sub.setTextColor(on ? M3.alpha(col.onPrimaryContainer, 0.8f) : col.onSurfaceVariant);
            sub.setText(on ? "On · applies at your next unlock" : "Off · One UI's own unlock is used");
            row.setStateDescription(on ? "On" : "Off");
            int from = curBg[0], to = on ? col.primaryContainer : col.surfaceContainerHighest;
            if (colorAnim[0] != null) colorAnim[0].cancel();
            colorAnim[0] = M3.spring(0f, 1f, M3.EFFECTS_DAMPING, 400f, p -> {
                curBg[0] = M3.mix(from, to, p);
                bg.setColor(curBg[0]);
            });
        };
        sw.setOn(cfg.enabled, false);
        paint.run();
        refreshers.add(() -> {
            sw.setOn(cfg.enabled, true);
            paint.run();
        });
        sw.setListener(on -> {
            cfg.enabled = on;
            paint.run();
            changed();
            updateEnabled(true);
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, bg, dp(32), dp(20), sw);
        return row;
    }

    private void updateEnabled(boolean animate) {
        float a = cfg.enabled ? 1f : 0.55f;
        if (animate) settingsBox.animate().alpha(a).setStartDelay(0).setDuration(220).start();
        else settingsBox.setAlpha(a);
        previewOff.animate().alpha(cfg.enabled ? 0f : 1f).scaleX(cfg.enabled ? 0.8f : 1f)
                .scaleY(cfg.enabled ? 0.8f : 1f).setDuration(animate ? 220 : 0).start();
        previewStyle.animate().alpha(cfg.enabled ? 1f : 0f).setDuration(animate ? 200 : 0).start();
    }

    // ---- style picker ---------------------------------------------------------------------------

    private View styleGrid() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        int n = Anim.STYLE_NAMES.length;
        List<Runnable> tiles = new ArrayList<>();
        LinearLayout line = null;
        for (int i = 0; i < n; i++) {
            if (i % 2 == 0) {
                line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setClipChildren(false);
                grid.addView(line, lp(-1, -2, i == 0 ? 0 : 8));
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(96), 1f);
            if (i % 2 == 1) tlp.leftMargin = dp(8);
            line.addView(styleTile(i, tiles), tlp);
        }
        Runnable all = () -> {
            for (Runnable r : tiles) r.run();
        };
        refreshers.add(all);
        return grid;
    }

    private View styleTile(int index, List<Runnable> tiles) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.BOTTOM);
        t.setPadding(dp(20), dp(14), dp(16), dp(16));
        boolean sel0 = cfg.style == index;
        float rSel = dp(48), rOff = dp(20);
        GradientDrawable bg = M3.rounded(sel0 ? col.primary : col.surfaceContainerHigh, sel0 ? rSel : rOff);
        t.setBackground(bg);

        TextView num = M3.text(this, String.format(Locale.US, "%02d", index + 1), 13, 700,
                sel0 ? M3.alpha(col.onPrimary, 0.75f) : col.onSurfaceVariant);
        TextView name = M3.text(this, Anim.STYLE_NAMES[index], 19, 700, sel0 ? col.onPrimary : col.onSurface);
        name.setPadding(0, dp(6), 0, 0);
        t.addView(num);
        t.addView(name);
        t.setContentDescription(Anim.STYLE_NAMES[index] + " style");

        final float[] state = {sel0 ? 1f : 0f};
        final ValueAnimator[] anim = {null};
        final boolean[] wasSel = {sel0};
        Runnable refresh = () -> {
            boolean sel = cfg.style == index;
            t.setSelected(sel);
            if (sel == wasSel[0]) return;
            wasSel[0] = sel;
            if (anim[0] != null) anim[0].cancel();
            float from = state[0], to = sel ? 1f : 0f;
            anim[0] = M3.spring(0f, 1f, 0.55f, 500f, p -> {
                float s = from + (to - from) * p;
                state[0] = s;
                float cs = Math.max(0f, Math.min(1f, s));
                bg.setCornerRadius(Math.max(dp(8), rOff + (rSel - rOff) * s));
                bg.setColor(M3.mix(col.surfaceContainerHigh, col.primary, cs));
                name.setTextColor(M3.mix(col.onSurface, col.onPrimary, cs));
                num.setTextColor(M3.mix(col.onSurfaceVariant, M3.alpha(col.onPrimary, 0.75f), cs));
            });
            if (sel) {
                t.setScaleX(0.92f);
                t.setScaleY(0.92f);
                t.animate().scaleX(1f).scaleY(1f).setInterpolator(new M3.Spring(0.45f, 500f))
                        .setDuration(new M3.Spring(0.45f, 500f).durationMs).setStartDelay(0).start();
            }
        };
        tiles.add(refresh);
        t.setOnClickListener(v -> {
            if (cfg.style == index) {
                playPreview();
                return;
            }
            M3.tick(v);
            cfg.style = index;
            for (Runnable r : tiles) r.run();
            changed();
        });
        return t;
    }

    private void updateStyleInfo(boolean animate) {
        String name = Anim.STYLE_NAMES[cfg.style], info = Anim.STYLE_INFO[cfg.style];
        previewStyle.setText(name);
        if (!animate || info.contentEquals(styleInfo.getText())) {
            styleInfo.setText(info);
            return;
        }
        styleInfo.animate().alpha(0f).translationY(dp(6)).setDuration(90).setStartDelay(0).withEndAction(() -> {
            styleInfo.setText(info);
            styleInfo.animate().alpha(1f).translationY(0f).setDuration(180).start();
        }).start();
    }

    // ---- rows -----------------------------------------------------------------------------------

    interface FloatGet { float get(); }
    interface FloatSet { void set(float v); }
    interface BoolGet { boolean get(); }
    interface BoolSet { void set(boolean v); }
    interface Fmt { String fmt(float v); }

    /** Stacks cards into a connected group: large outer corners, small inner ones, thin gaps. */
    private View group(List<View> rows) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < rows.size(); i++) {
            View r = rows.get(i);
            GradientDrawable bg = (GradientDrawable) r.getBackground();
            bg.setCornerRadii(M3.groupRadii(dp(28), dp(8), i == 0, i == rows.size() - 1));
            g.addView(r, lp(-1, -2, i == 0 ? 0 : 3));
        }
        return g;
    }

    private View slider(String label, int minPct, int maxPct, FloatGet get, FloatSet set, Fmt fmt, Fmt hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(16), dp(10));
        box.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = M3.text(this, label, 17, 600, col.onSurface);
        TextView h = M3.text(this, "", 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), 0, 0);
        texts.addView(t);
        texts.addView(h);
        top.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = M3.text(this, "", 15, 700, col.onPrimaryContainer);
        badge.setPadding(dp(14), dp(8), dp(14), dp(8));
        badge.setBackground(M3.rounded(col.primaryContainer, dp(50)));
        top.addView(badge);
        box.addView(top);

        M3Slider sb = new M3Slider(this, col);
        sb.setMax(maxPct - minPct);
        if (minPct <= 100 && maxPct >= 100 && maxPct > 100) sb.setDefaultProgress(100 - minPct);
        Runnable labels = () -> {
            badge.setText(fmt.fmt(get.get()));
            h.setText(hint.fmt(get.get()));
            box.setContentDescription(label + ", " + fmt.fmt(get.get()));
        };
        sb.setProgress(Math.round(get.get() * 100) - minPct, false);
        labels.run();
        refreshers.add(() -> {
            sb.setProgress(Math.round(get.get() * 100) - minPct, true);
            labels.run();
        });
        sb.setListener(new M3Slider.Listener() {
            @Override
            public void onChange(int p) {
                float v = (p + minPct) / 100f;
                if (maxPct > 100 && Math.abs(v - 1f) < 0.04f) {   // snap to default
                    v = 1f;
                    sb.setProgress(100 - minPct, true);
                }
                set.set(v);
                labels.run();
            }

            @Override
            public void onRelease() {
                badge.setScaleX(1.12f);
                badge.setScaleY(1.12f);
                M3.Spring s = new M3.Spring(0.5f, 600f);
                badge.animate().scaleX(1f).scaleY(1f).setInterpolator(s).setDuration(s.durationMs)
                        .setStartDelay(0).start();
                changed();
            }
        });
        LinearLayout.LayoutParams sl = lp(-1, -2, 6);
        sl.leftMargin = -dp(4);
        box.addView(sb, sl);
        return box;
    }

    private View switchRow(String label, String hint, BoolGet get, BoolSet set) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        GradientDrawable bg = M3.rounded(col.surfaceContainerHigh, dp(8));
        row.setBackground(bg);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(M3.text(this, label, 17, 600, col.onSurface));
        TextView h = M3.text(this, hint, 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        texts.addView(h);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);
        sw.setOn(get.get(), false);
        row.setStateDescription(get.get() ? "On" : "Off");
        row.setContentDescription(label);
        refreshers.add(() -> {
            sw.setOn(get.get(), true);
            row.setStateDescription(get.get() ? "On" : "Off");
        });
        sw.setListener(on -> {
            set.set(on);
            row.setStateDescription(on ? "On" : "Off");
            changed();
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, null, 0, 0, sw);
        return row;
    }

    /** Press feedback for a card hosting a switch: the thumb swells, and the card squishes. */
    private void hookPress(View row, GradientDrawable bg, float rest, float pressed, M3Switch sw) {
        View.OnTouchListener morph = bg != null ? M3.morphListener(row, bg, rest, pressed) : null;
        row.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) sw.setPressedLook(true);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) sw.setPressedLook(false);
            if (morph != null) morph.onTouch(v, e);
            return false;
        });
    }

    private View resetButton() {
        TextView b = M3.text(this, "↺  Reset to iPhone defaults", 17, 700, col.onSecondaryContainer);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = M3.rounded(col.secondaryContainer, dp(32));
        b.setBackground(bg);
        b.setClickable(true);
        M3.pressMorph(b, bg, dp(32), dp(14));
        b.setOnClickListener(v -> {
            M3.confirm(v);
            cfg = new Anim.Config();
            for (Runnable r : refreshers) r.run();
            changed();
            updateEnabled(true);
        });
        return b;
    }

    // ---- settings plumbing ----------------------------------------------------------------------

    private void changed() {
        cfg.save(prefs);
        updateStyleInfo(true);
        playPreview();
    }

    private LinearLayout.LayoutParams lp(int w, int h, int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = dp(topDp);
        return l;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        if (running != null) running.end();
        super.onDestroy();
    }
}
