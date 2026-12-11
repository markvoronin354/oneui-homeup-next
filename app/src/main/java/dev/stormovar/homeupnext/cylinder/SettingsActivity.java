package dev.stormovar.homeupnext.cylinder;

import dev.stormovar.homeupnext.ui.*;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.stormovar.homeupnext.cylinder.engine.Cylinder;

/**
 * Settings: pick and combine effects, with a live preview that runs the same Lua engine as the
 * hook. Material 3 Expressive on framework views (same kit as the sibling modules). One UI Home
 * reads the settings when the home screen comes back to the front.
 */
public class SettingsActivity extends Activity {

    private SharedPreferences prefs;
    private Config cfg;
    private M3.Colors col;

    private PreviewPager pager;
    private TextView previewOff, summary;
    private View settingsBox;
    private final List<Runnable> refreshers = new ArrayList<>();
    private final Map<String, Runnable> effectRefreshers = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();
    /** Effects by author folder, in folder order. */
    private final Map<String, List<String>> catalog = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        prefs = getSharedPreferences(SettingsProvider.PREFS, MODE_PRIVATE);
        cfg = Config.from(prefs);
        col = new M3.Colors(this);
        setupWindow();
        loadCatalog();
        loadErrors();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);

        content.addView(hero());
        content.addView(buildPreview(), lp(-1, dp(460), 20));
        content.addView(masterCard(), lp(-1, -2, 12));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        settingsBox = box;

        box.addView(sectionLabel("Effects"));
        summary = M3.text(this, "", 14, 400, col.onSurfaceVariant);
        summary.setPadding(dp(8), 0, dp(8), dp(14));
        summary.setLineSpacing(0, 1.2f);
        box.addView(summary);
        List<View> opts = new ArrayList<>();
        opts.add(switchRow("Randomize", "Each swipe uses one of the selected effects at random, instead of combining them",
                () -> cfg.random, v -> cfg.random = v));
        opts.add(switchRow("Apps screen too", "Also animate the pages of the Apps screen",
                () -> cfg.appsScreen, v -> cfg.appsScreen = v));
        box.addView(group(opts));
        box.addView(selectButtons(), lp(-1, dp(56), 16));

        for (Map.Entry<String, List<String>> e : catalog.entrySet()) {
            TextView author = M3.text(this, e.getKey(), 15, 700, col.onSurfaceVariant);
            author.setPadding(dp(12), dp(22), dp(8), dp(10));
            box.addView(author);
            List<View> rows = new ArrayList<>();
            for (String name : e.getValue()) rows.add(effectRow(e.getKey() + "/" + name, name));
            box.addView(group(rows));
        }

        box.addView(sectionLabel("Debug"));
        List<View> dbg = new ArrayList<>();
        dbg.add(switchRow("Debug popups and log", "One UI Home shows what it does and keeps a log here",
                () -> cfg.debug, v -> cfg.debug = v));
        dbg.add(actionRow("Save debug log to Downloads", "Saves OneUICylinder-debug.txt to attach in chat",
                this::saveDebugLog));
        dbg.add(actionRow("Clear debug log", "Start a fresh log before the next test", this::clearDebugLog));
        box.addView(group(dbg));

        box.addView(resetButton(), lp(-1, dp(64), 28));

        TextView foot = M3.text(this, "Changes apply when you go back to the home screen.\n"
                + "Effects are the Lua scripts of Cylinder Reborn (MIT) by Reed Weichler, Ryan Nair "
                + "and the script authors named above.", 13, 400, col.onSurfaceVariant);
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
        updateEnabled(false);
        updateSummary();
        reloadPreview(false);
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

    // ---- effects catalog ----------------------------------------------------------------------------

    private void loadCatalog() {
        try {
            String[] folders = getAssets().list(SettingsProvider.SCRIPTS);
            if (folders == null) return;
            Arrays.sort(folders, String.CASE_INSENSITIVE_ORDER);
            // Cylinder's own effects first.
            List<String> order = new ArrayList<>(Arrays.asList(folders));
            if (order.remove("rweichler")) order.add(0, "rweichler");
            for (String f : order) {
                String[] files = getAssets().list(SettingsProvider.SCRIPTS + "/" + f);
                if (files == null) continue;
                List<String> names = new ArrayList<>();
                for (String n : files) if (n.endsWith(".lua")) names.add(n.substring(0, n.length() - 4));
                names.sort(String.CASE_INSENSITIVE_ORDER);
                if (!names.isEmpty()) catalog.put(f, names);
            }
        } catch (IOException ignored) {
        }
    }

    private void loadErrors() {
        errors.clear();
        java.io.File f = new java.io.File(getFilesDir(), SettingsProvider.ERROR_FILE);
        if (!f.exists()) return;
        try {
            for (String line : java.nio.file.Files.readAllLines(f.toPath())) {
                int tab = line.indexOf('\t');
                if (tab > 0) errors.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } catch (IOException ignored) {
        }
    }

    private static String pretty(String effect) {
        int slash = effect.indexOf('/');
        return slash >= 0 ? effect.substring(slash + 1) : effect;
    }

    private void updateSummary() {
        if (cfg.effects.isEmpty()) {
            summary.setText("Nothing selected: pages swipe the normal way. Tap effects below to pick one or more.");
            return;
        }
        StringBuilder sb = new StringBuilder(cfg.random ? "Random each swipe from: " : cfg.effects.size() > 1 ? "Combined, in this order: " : "Selected: ");
        for (int i = 0; i < cfg.effects.size(); i++) {
            if (i > 0) sb.append(cfg.random ? ", " : " + ");
            sb.append(pretty(cfg.effects.get(i)));
        }
        sb.append(". Tap more to ").append(cfg.random ? "add them to the mix." : "combine them.");
        summary.setText(sb);
    }

    // ---- preview --------------------------------------------------------------------------------

    private View buildPreview() {
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(M3.rounded(0xFF000000, dp(40)));
        preview.setClipToOutline(true);

        View wallpaper = new View(this);
        wallpaper.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                M3.mix(col.primary, 0xFF000000, 0.45f),
                M3.mix(col.tertiary, 0xFF000000, 0.35f),
                M3.mix(col.secondary, 0xFF000000, 0.6f)}));
        preview.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));

        pager = new PreviewPager(this);
        pager.setContentDescription("Effect preview. Swipe it, or tap for a demo swipe.");
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -1);
        pl.bottomMargin = dp(84);
        preview.addView(pager, pl);

        // Dock: stays put, like on the phone.
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(14), dp(12), dp(14), dp(12));
        dock.setBackground(M3.rounded(0x33FFFFFF, dp(28)));
        int[] dockColors = {0xFF34C759, 0xFF007AFF, 0xFFFF9500, 0xFF8E8E93};
        for (int c : dockColors) {
            View v = new View(this);
            v.setBackground(M3.rounded(c, dp(13)));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(46), dp(46));
            l.leftMargin = l.rightMargin = dp(12);
            dock.addView(v, l);
        }
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dl.bottomMargin = dp(14);
        preview.addView(dock, dl);

        ReplayButton replay = new ReplayButton(this, col.primaryContainer, col.onPrimaryContainer);
        replay.setOnClickListener(v -> {
            M3.confirm(v);
            pager.demo();
        });
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        rl.setMargins(0, dp(10), dp(10), 0);
        preview.addView(replay, rl);

        previewOff = M3.text(this, "Effects are off", 18, 700, col.onSurface);
        previewOff.setPadding(dp(22), dp(14), dp(22), dp(14));
        previewOff.setBackground(M3.rounded(col.surfaceContainerHighest, dp(50)));
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        previewOff.setClickable(false);
        preview.addView(previewOff, ol);
        return preview;
    }

    /** New engine with the selected effects, for the preview. */
    private void reloadPreview(boolean demo) {
        Cylinder e = new Cylinder(path -> SettingsProvider.readScript(this, path), new Cylinder.Listener() {
            @Override
            public void onScriptError(String script, String message) {
                errors.put(script, message);
                Runnable r = effectRefreshers.get(script);
                if (r != null) pager.post(r);
            }

            @Override
            public void onPrint(String text, boolean popup) {
                if (popup) pager.post(() -> Toast.makeText(SettingsActivity.this, text, Toast.LENGTH_SHORT).show());
            }
        });
        e.load(cfg.effects, cfg.random);
        pager.setEngine(e, cfg.enabled);
        if (demo) pager.postDelayed(pager::demo, 120);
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
        TextView title = M3.text(this, "Use page effects", 20, 700, col.onSurface);
        TextView sub = M3.text(this, "", 14, 400, col.onSurfaceVariant);
        sub.setPadding(0, dp(6), 0, 0);
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);
        final int[] curBg = {cfg.enabled ? col.primaryContainer : col.surfaceContainerHighest};
        final ValueAnimator[] colorAnim = {null};
        Runnable paint = () -> {
            boolean on = cfg.enabled;
            title.setTextColor(on ? col.onPrimaryContainer : col.onSurface);
            sub.setTextColor(on ? M3.alpha(col.onPrimaryContainer, 0.8f) : col.onSurfaceVariant);
            sub.setText(on ? "On · swipe your home screen to see it" : "Off · One UI's normal page swipe");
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
            changed(true);
            updateEnabled(true);
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, bg, dp(32), dp(20), sw);
        return row;
    }

    private void updateEnabled(boolean animate) {
        float a = cfg.enabled ? 1f : 0.55f;
        if (animate) settingsBox.animate().alpha(a).setDuration(220).start();
        else settingsBox.setAlpha(a);
        previewOff.animate().alpha(cfg.enabled ? 0f : 1f).scaleX(cfg.enabled ? 0.8f : 1f)
                .scaleY(cfg.enabled ? 0.8f : 1f).setDuration(animate ? 220 : 0).start();
    }

    // ---- rows -----------------------------------------------------------------------------------

    interface BoolGet { boolean get(); }
    interface BoolSet { void set(boolean v); }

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
        TextView title = M3.text(this, "Cylinder\nfor One UI", 52, 800, col.onSurface);
        title.setLetterSpacing(-0.03f);
        title.setLineSpacing(0, 0.92f);
        title.setPadding(0, dp(18), 0, 0);
        h.addView(title);
        TextView sub = M3.text(this, "Animate your icons when you swipe between home screen pages: cube, stairs, spin, "
                + "wave and " + countEffects() + " effects in all, alone or combined.", 17, 400, col.onSurfaceVariant);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(12), dp(24), 0);
        h.addView(sub);
        return h;
    }

    private int countEffects() {
        int n = 0;
        for (List<String> l : catalog.values()) n += l.size();
        return n;
    }

    private TextView sectionLabel(String s) {
        TextView t = M3.text(this, s, 22, 700, col.primary);
        t.setPadding(dp(8), dp(36), dp(8), dp(14));
        return t;
    }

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

    /** "Select all" and "Clear" pills above the effect list. */
    private View selectButtons() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(pill("Select all", col.primary, col.onPrimary, () -> {
            // Keep the current order, then add the rest in list order. Combining every effect at
            // once is a mess, so all of them means one at random per swipe.
            for (Map.Entry<String, List<String>> e : catalog.entrySet())
                for (String name : e.getValue()) {
                    String id = e.getKey() + "/" + name;
                    if (!cfg.effects.contains(id)) cfg.effects.add(id);
                }
            cfg.random = true;
        }), new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -1, 1f);
        cl.setMarginStart(dp(8));
        row.addView(pill("Clear", col.secondaryContainer, col.onSecondaryContainer, () -> cfg.effects.clear()), cl);
        return row;
    }

    private View pill(String label, int fill, int ink, Runnable action) {
        TextView b = M3.text(this, label, 16, 700, ink);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = M3.rounded(fill, dp(28));
        b.setBackground(bg);
        b.setClickable(true);
        M3.pressMorph(b, bg, dp(28), dp(12));
        b.setOnClickListener(v -> {
            M3.confirm(v);
            action.run();
            errors.clear();
            for (Runnable r : refreshers) r.run();
            updateSummary();
            changed(true);
        });
        return b;
    }

    /** An effect: tap to add it to (or take it out of) the selection. The badge shows its order. */
    private View effectRow(String id, String name) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(16), dp(18), dp(16));
        GradientDrawable bg = M3.rounded(col.surfaceContainerHigh, dp(8));
        row.setBackground(bg);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = M3.text(this, name, 17, 600, col.onSurface);
        TextView h = M3.text(this, "", 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        texts.addView(t);
        texts.addView(h);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        OrderBadge badge = new OrderBadge(this);
        row.addView(badge, new LinearLayout.LayoutParams(dp(30), dp(30)));
        Runnable paint = () -> {
            int idx = cfg.effects.indexOf(id);
            boolean on = idx >= 0;
            badge.set(on ? (cfg.random || cfg.effects.size() == 1 ? 0 : idx + 1) : -1);
            bg.setColor(on ? col.secondaryContainer : col.surfaceContainerHigh);
            t.setTextColor(on ? col.onSecondaryContainer : col.onSurface);
            String err = errors.get(id);
            h.setVisibility(err != null ? View.VISIBLE : View.GONE);
            boolean warn = err != null && err.startsWith("warning:");
            h.setText(err == null ? "" : warn ? "Note: " + err.substring(8).trim() : "Error: " + err);
            h.setTextColor(err != null && !warn ? 0xFFE5484D : col.onSurfaceVariant);
            row.setStateDescription(on ? "Selected" : "Not selected");
        };
        paint.run();
        effectRefreshers.put(id, paint);
        refreshers.add(paint);
        row.setContentDescription(name);
        row.setClickable(true);
        M3.pressMorph(row, bg, dp(8), dp(20));
        row.setOnClickListener(v -> {
            if (cfg.effects.contains(id)) cfg.effects.remove(id);
            else cfg.effects.add(id);
            errors.remove(id);
            M3.tick(v);
            for (Runnable r : effectRefreshers.values()) r.run();
            updateSummary();
            changed(true);
        });
        return row;
    }

    /** Circle: empty when not selected, filled with a tick or the combine order when selected. */
    private final class OrderBadge extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int value = -1;

        OrderBadge(android.content.Context c) {
            super(c);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(M3.font(700));
            p.setTextSize(dp(14));
        }

        void set(int v) {
            if (v == value) return;
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - dp(2);
            if (value < 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2));
                p.setColor(col.outline);
                c.drawCircle(cx, cy, r, p);
                return;
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(col.primary);
            c.drawCircle(cx, cy, r, p);
            p.setColor(col.onPrimary);
            if (value == 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2.5f));
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - r * 0.42f, cy, cx - r * 0.1f, cy + r * 0.32f, p);
                c.drawLine(cx - r * 0.1f, cy + r * 0.32f, cx + r * 0.45f, cy - r * 0.3f, p);
            } else {
                Paint.FontMetrics fm = p.getFontMetrics();
                c.drawText(String.valueOf(value), cx, cy - (fm.ascent + fm.descent) / 2, p);
            }
        }
    }

    private View switchRow(String label, String hint, BoolGet get, BoolSet set) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        row.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));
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
            for (Runnable r : effectRefreshers.values()) r.run();
            updateSummary();
            changed(false);
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, null, 0, 0, sw);
        return row;
    }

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

    private View actionRow(String label, String hint, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        GradientDrawable bg = M3.rounded(col.surfaceContainerHigh, dp(8));
        row.setBackground(bg);
        row.addView(M3.text(this, label, 17, 600, col.primary));
        TextView h = M3.text(this, hint, 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        row.addView(h);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            M3.confirm(v);
            action.run();
        });
        return row;
    }

    // ---- debug ----------------------------------------------------------------------------------

    private String readFile(String name) {
        java.io.File f = new java.io.File(getFilesDir(), name);
        if (!f.exists()) return "(none)";
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "(could not read: " + e + ")";
        }
    }

    private void saveDebugLog() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        String launcher = "";
        try {
            launcher = getPackageManager().getPackageInfo("com.sec.android.app.launcher", 0).versionName;
        } catch (Exception ignored) {
        }
        String text = "Cylinder for One UI " + version + ", One UI Home " + launcher
                + ", Android " + Build.VERSION.RELEASE + ", " + Build.MODEL + "\n"
                + "Effects: " + String.join(", ", cfg.effects) + (cfg.random ? " (random)" : "") + "\n\n==== LOG ====\n"
                + readFile(SettingsProvider.LOG_FILE) + "\n\n==== SCRIPT ERRORS ====\n"
                + readFile(SettingsProvider.ERROR_FILE) + "\n\n==== VIEW TREE ====\n"
                + readFile(SettingsProvider.DUMP_FILE);
        try {
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "OneUICylinder-debug.txt");
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException("MediaStore refused the file");
            try (java.io.OutputStream o = getContentResolver().openOutputStream(uri)) {
                o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "Saved to Downloads", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void clearDebugLog() {
        new java.io.File(getFilesDir(), SettingsProvider.LOG_FILE).delete();
        new java.io.File(getFilesDir(), SettingsProvider.DUMP_FILE).delete();
        new java.io.File(getFilesDir(), SettingsProvider.ERROR_FILE).delete();
        errors.clear();
        for (Runnable r : effectRefreshers.values()) r.run();
        Toast.makeText(this, "Debug log cleared", Toast.LENGTH_SHORT).show();
    }

    private View resetButton() {
        TextView b = M3.text(this, "↺  Reset to Cube (inside)", 17, 700, col.onSecondaryContainer);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = M3.rounded(col.secondaryContainer, dp(32));
        b.setBackground(bg);
        b.setClickable(true);
        M3.pressMorph(b, bg, dp(32), dp(14));
        b.setOnClickListener(v -> {
            M3.confirm(v);
            cfg = new Config();
            for (Runnable r : refreshers) r.run();
            updateSummary();
            changed(true);
            updateEnabled(true);
        });
        return b;
    }

    private void changed(boolean demo) {
        cfg.save(prefs);
        reloadPreview(demo && cfg.enabled);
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
        if (pager != null) pager.stop();
        super.onDestroy();
    }
}
