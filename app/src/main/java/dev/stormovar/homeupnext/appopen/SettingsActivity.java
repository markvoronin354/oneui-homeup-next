package dev.stormovar.homeupnext.appopen;

import dev.stormovar.homeupnext.ui.*;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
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
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings screen with a live preview, Material 3 Expressive, framework views only (same kit
 * as the unlock animation module). Settings reach One UI Home through {@link SettingsProvider}
 * the next time an app is opened.
 */
public class SettingsActivity extends Activity {

    private static final int COLS = 4, ROWS = 5;
    private static final int[] ICON_COLORS = {
            0xFF34C759, 0xFF007AFF, 0xFFFF9500, 0xFFFF3B30, 0xFFAF52DE, 0xFF5AC8FA, 0xFFFFCC00,
            0xFFFF2D55, 0xFF5856D6, 0xFF30B0C7, 0xFFA2845E, 0xFF8E8E93,
    };
    private static final PathInterpolator DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    private SharedPreferences prefs;
    private Config cfg;
    private M3.Colors col;

    private FrameLayout preview, home;
    private View wallpaper, appWindow;
    private GradientDrawable appBg;
    private final List<View> icons = new ArrayList<>();
    private View launchIcon;
    private float[] pushX = new float[0], pushY = new float[0];
    private AnimatorSet running;
    private TextView previewOff;
    private View settingsBox;
    /** Rows shown in the header's ⋮ menu instead of on the page (debug, reset). */
    private final List<View> menuRows = new ArrayList<>();
    private final List<Runnable> refreshers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        prefs = getSharedPreferences(SettingsProvider.PREFS, MODE_PRIVATE);
        cfg = Config.from(prefs);
        col = new M3.Colors(this);
        setupWindow();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);

        content.addView(Page.header(this, col, "App open animation", menuRows));
        content.addView(masterCard(), lp(-1, -2, 0));
        content.addView(buildPreview(), lp(-1, dp(440), 16));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        settingsBox = box;

        box.addView(sectionLabel("Depth"));
        List<View> depth = new ArrayList<>();
        depth.add(slider("Blur", 0, 60, () -> cfg.blur, v -> cfg.blur = v,
                v -> v < 0.005f ? "Off" : String.format(Locale.US, "%.0f dp", v * 100),
                v -> v < 0.005f ? "Home screen stays sharp" : "How blurry the home screen gets behind an app"));
        depth.add(slider("Push", 0, 150, () -> cfg.push, v -> cfg.push = v,
                v -> v < 0.005f ? "Off" : String.format(Locale.US, "%.0f%%", v * 100),
                v -> v < 0.005f ? "Icons stay in place" : "Icons around the app fly outward, nearest ones most"));
        depth.add(slider("Zoom", 0, 25, () -> cfg.zoom, v -> cfg.zoom = v,
                v -> v < 0.005f ? "Off" : String.format(Locale.US, "%.0f%%", v * 100),
                v -> v < 0.005f ? "Home screen keeps its size" : "Home screen grows as it goes behind the app"));
        box.addView(group(depth));

        box.addView(sectionLabel("Motion"));
        List<View> motion = new ArrayList<>();
        motion.add(slider("Speed", 50, 200, () -> cfg.speed, v -> cfg.speed = v,
                v -> String.format(Locale.US, "%.2f×", v),
                v -> v < 0.99f ? "Slower than the concept" : v > 1.01f ? "Faster than the concept" : "Same as the concept"));
        motion.add(slider("Bounce", 0, 100, () -> cfg.bounce, v -> cfg.bounce = v,
                v -> v < 0.005f ? "Off" : String.format(Locale.US, "%.0f%%", v * 100),
                v -> v < 0.005f ? "Home screen settles without overshoot" : "Springy settle when you go back home"));
        box.addView(group(motion));

        box.addView(sectionLabel("Wallpaper"));
        List<View> more = new ArrayList<>();
        more.add(switchRow("Blur the wallpaper", "Needs blur effects on (Reduce transparency off)",
                () -> cfg.wallpaperBlur, v -> cfg.wallpaperBlur = v));
        more.add(switchRow("Push the wallpaper back", "Experimental: wallpaper zoom, may do nothing on One UI",
                () -> cfg.wallpaperZoom, v -> cfg.wallpaperZoom = v));
        box.addView(group(more));

        List<View> dbg = new ArrayList<>();
        dbg.add(switchRow("Debug popups and log", "One UI Home shows what it does and keeps a log here",
                () -> cfg.debug, v -> cfg.debug = v));
        dbg.add(actionRow("Save debug log to Downloads", "Saves AppOpenAnimation-debug.txt to attach in chat",
                this::saveDebugLog));
        dbg.add(actionRow("Clear debug log", "Start a fresh log before the next test", this::clearDebugLog));
        menuRows.addAll(dbg);

        menuRows.add(resetButton());

        TextView foot = M3.text(this, "Changes apply the next time you open an app.\nTap the preview to replay it.",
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
        updateEnabled(false);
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

    private TextView sectionLabel(String s) {
        return Page.sectionLabel(this, col, s);
    }

    // ---- preview --------------------------------------------------------------------------------

    private View buildPreview() {
        preview = new FrameLayout(this);
        preview.setBackground(M3.rounded(0xFF000000, dp(40)));
        preview.setClipToOutline(true);
        preview.setOnClickListener(v -> playPreview());
        preview.setContentDescription("Animation preview. Tap to replay.");

        wallpaper = new View(this);
        GradientDrawable wp = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                M3.mix(col.primary, 0xFF000000, 0.45f),
                M3.mix(col.tertiary, 0xFF000000, 0.35f),
                M3.mix(col.secondary, 0xFF000000, 0.6f)});
        wallpaper.setBackground(wp);
        preview.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));

        home = new FrameLayout(this);
        preview.addView(home, new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < COLS * ROWS + COLS; i++) {
            View v = new View(this);
            v.setBackground(M3.rounded(ICON_COLORS[(i * 5) % ICON_COLORS.length], dp(13)));
            icons.add(v);
            home.addView(v);
        }
        launchIcon = icons.get(COLS * ROWS + 1);   // second dock icon, like the phone app in the video

        appBg = M3.rounded(col.surfaceContainerHigh, dp(40));
        appWindow = new View(this);
        appWindow.setBackground(appBg);
        appWindow.setVisibility(View.INVISIBLE);
        preview.addView(appWindow, new FrameLayout.LayoutParams(-1, -1));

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

        preview.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;
            placeIcons(r - l, b - t);
            v.postDelayed(this::playPreview, 300);
        });
        return preview;
    }

    private void placeIcons(int w, int h) {
        int size = dp(46);
        float cellW = (w - dp(16)) / (float) COLS;
        float top = dp(64), gridH = h - top - dp(100);
        float cellH = gridH / ROWS;
        for (int i = 0; i < icons.size(); i++) {
            int c = i % COLS, r = i / COLS;
            float cy = r < ROWS ? top + cellH * (r + 0.5f) : h - dp(46);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.leftMargin = Math.round(dp(8) + cellW * (c + 0.5f) - size / 2f);
            lp.topMargin = Math.round(cy - size / 2f);
            icons.get(i).setLayoutParams(lp);
        }
    }

    /** Same mapping as DepthAnimator.apply, on the mock home screen. */
    private void depth(float p) {
        for (int i = 0; i < icons.size() && i < pushX.length; i++) {
            icons.get(i).setTranslationX(pushX[i] * p);
            icons.get(i).setTranslationY(pushY[i] * p);
        }
        float d = Math.max(0f, Math.min(1f, p));
        float scale = 1f + cfg.zoom * Math.min(1f, p);
        home.setPivotX(home.getWidth() / 2f);
        home.setPivotY(home.getHeight() / 2f);
        home.setScaleX(scale);
        home.setScaleY(scale);
        // Preview is ~40 % of the phone's size, so scale the blur down to look the same.
        float r = cfg.blurDp() * getResources().getDisplayMetrics().density * d * 0.45f;
        home.setRenderEffect(r >= 0.5f ? RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) : null);
        float wr = cfg.wallpaperBlur ? r * 1.6f : 0f;
        wallpaper.setRenderEffect(wr >= 0.5f ? RenderEffect.createBlurEffect(wr, wr, Shader.TileMode.CLAMP) : null);
    }

    /** Window grows from (w=0) or shrinks into the launch icon (w=1 = full preview). */
    private void window(float w) {
        float pw = preview.getWidth(), ph = preview.getHeight();
        if (pw == 0) return;
        float ix = launchIcon.getLeft(), iy = launchIcon.getTop();
        float iw = launchIcon.getWidth(), ih = launchIcon.getHeight();
        float sx = (iw + (pw - iw) * w) / pw, sy = (ih + (ph - ih) * w) / ph;
        appWindow.setPivotX(0);
        appWindow.setPivotY(0);
        appWindow.setScaleX(sx);
        appWindow.setScaleY(sy);
        appWindow.setTranslationX(ix * (1 - w));
        appWindow.setTranslationY(iy * (1 - w));
        // Corner radius is in unscaled view pixels: divide by the scale so it looks right on screen.
        float s = Math.max(0.05f, Math.min(sx, sy));
        appBg.setCornerRadius((dp(13) + (dp(40) - dp(13)) * w) / s);
        appWindow.setAlpha(Math.min(1f, w * 4f));
    }

    /** Same outward push as the hook, from the launch icon, scaled to the preview's width. */
    private void computePush() {
        int n = icons.size();
        pushX = new float[n];
        pushY = new float[n];
        float ox = launchIcon.getLeft() + launchIcon.getWidth() / 2f;
        float oy = launchIcon.getTop() + launchIcon.getHeight() / 2f;
        float w = preview.getWidth();
        for (int i = 0; i < n; i++) {
            View v = icons.get(i);
            float vx = v.getLeft() + v.getWidth() / 2f - ox, vy = v.getTop() + v.getHeight() / 2f - oy;
            float dist = (float) Math.hypot(vx, vy);
            float push = cfg.pushAt(dist, w, v.getWidth());
            if (push <= 0f) continue;
            pushX[i] = vx / dist * push;
            pushY[i] = vy / dist * push;
        }
    }

    private void playPreview() {
        if (running != null) running.cancel();
        running = null;
        if (preview.getWidth() == 0) return;
        computePush();
        depth(0f);
        appWindow.setVisibility(View.INVISIBLE);
        if (!cfg.enabled) return;
        appWindow.setVisibility(View.VISIBLE);

        ValueAnimator open = ValueAnimator.ofFloat(0f, 1f);
        open.setDuration(cfg.openMs());
        open.setInterpolator(DECEL);
        open.addUpdateListener(a -> {
            float v = (float) a.getAnimatedValue();
            window(v);
            depth(v);
        });

        ValueAnimator shrink = ValueAnimator.ofFloat(1f, 0f);
        shrink.setDuration(Math.round(cfg.openMs() * 1.1f));
        shrink.setInterpolator(DECEL);
        shrink.addUpdateListener(a -> window((float) a.getAnimatedValue()));
        shrink.setStartDelay(800);

        M3.Spring sp = new M3.Spring(cfg.closeDamping(), cfg.closeStiffness());
        ValueAnimator settle = ValueAnimator.ofFloat(1f, 0f);
        settle.setDuration(sp.durationMs);
        settle.setInterpolator(sp);
        settle.addUpdateListener(a -> depth((float) a.getAnimatedValue()));
        settle.setStartDelay(800);

        AnimatorSet close = new AnimatorSet();
        close.playTogether(shrink, settle);
        AnimatorSet all = new AnimatorSet();
        all.playSequentially(open, close);
        all.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                appWindow.setVisibility(View.INVISIBLE);
                depth(0f);
            }
        });
        running = all;
        all.start();
    }

    // ---- master switch --------------------------------------------------------------------------

    private View masterCard() {
        Page.MasterPill pill = new Page.MasterPill(this, col);
        pill.set(cfg.enabled, false);
        refreshers.add(() -> pill.set(cfg.enabled, true));
        pill.setListener(on -> {
            cfg.enabled = on;
            changed();
            updateEnabled(true);
        });
        return pill;
    }

    private void updateEnabled(boolean animate) {
        float a = cfg.enabled ? 1f : 0.55f;
        if (animate) settingsBox.animate().alpha(a).setDuration(220).start();
        else settingsBox.setAlpha(a);
        previewOff.animate().alpha(cfg.enabled ? 0f : 1f).scaleX(cfg.enabled ? 0.8f : 1f)
                .scaleY(cfg.enabled ? 0.8f : 1f).setDuration(animate ? 220 : 0).start();
    }

    // ---- rows -----------------------------------------------------------------------------------

    interface FloatGet { float get(); }
    interface FloatSet { void set(float v); }
    interface BoolGet { boolean get(); }
    interface BoolSet { void set(boolean v); }
    interface Fmt { String fmt(float v); }

    private View group(List<View> rows) {
        return Page.group(this, col, rows);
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
        boolean snapDefault = minPct <= 100 && maxPct > 100;
        if (snapDefault) sb.setDefaultProgress(100 - minPct);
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
                if (snapDefault && Math.abs(v - 1f) < 0.04f) {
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
                badge.animate().scaleX(1f).scaleY(1f).setInterpolator(s).setDuration(s.durationMs).start();
                changed();
            }
        });
        LinearLayout.LayoutParams sl = lp(-1, -2, 6);
        sl.leftMargin = -dp(4);
        box.addView(sb, sl);
        return Page.valueRow(this, col, label, box, badge);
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
            changed();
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

    private String readFile(String name) {
        java.io.File f = new java.io.File(getFilesDir(), name);
        if (!f.exists()) return "(none)";
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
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
        String text = "App Open Animation " + version + ", One UI Home " + launcher
                + ", Android " + Build.VERSION.RELEASE + ", " + Build.MODEL + "\n\n==== LOG ====\n"
                + readFile(SettingsProvider.LOG_FILE) + "\n\n==== VIEW TREE ====\n"
                + readFile(SettingsProvider.DUMP_FILE);
        try {
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "AppOpenAnimation-debug.txt");
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new java.io.IOException("MediaStore refused the file");
            try (java.io.OutputStream o = getContentResolver().openOutputStream(uri)) {
                o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            android.widget.Toast.makeText(this, "Saved to Downloads", android.widget.Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Could not save: " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void clearDebugLog() {
        new java.io.File(getFilesDir(), SettingsProvider.LOG_FILE).delete();
        new java.io.File(getFilesDir(), SettingsProvider.DUMP_FILE).delete();
        android.widget.Toast.makeText(this, "Debug log cleared", android.widget.Toast.LENGTH_SHORT).show();
    }

    private View resetButton() {
        TextView b = M3.text(this, "↺  Reset to concept defaults", 17, 700, col.onSecondaryContainer);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = M3.rounded(col.secondaryContainer, dp(32));
        b.setBackground(bg);
        b.setClickable(true);
        M3.pressMorph(b, bg, dp(32), dp(14));
        b.setOnClickListener(v -> {
            M3.confirm(v);
            cfg = new Config();
            for (Runnable r : refreshers) r.run();
            changed();
            updateEnabled(true);
        });
        return b;
    }

    private void changed() {
        cfg.save(prefs);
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
        if (running != null) running.cancel();
        super.onDestroy();
    }
}
