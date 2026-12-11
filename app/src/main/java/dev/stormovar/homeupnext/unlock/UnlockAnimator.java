package dev.stormovar.homeupnext.unlock;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.SurfaceControl;
import android.view.ViewTreeObserver;

import de.robv.android.xposed.XposedHelpers;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import java.io.File;
import java.io.FileWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * iOS-style "icons fly in" animation for the home screen, played after unlock.
 *
 * Flow:
 *  1. Screen turns off  -> "arm": put every visible home screen icon in its start state
 *     (pushed outward from the screen centre, enlarged, transparent). Nobody sees this,
 *     because the screen is off and the lock screen covers the launcher.
 *  2. Unlock            -> the first of onResume / window focus / USER_PRESENT with the
 *     keyguard gone plays the animation: icons fly inward to their real places.
 *  3. If the phone unlocks into another app, icons are put back instantly instead.
 */
final class UnlockAnimator {

    /**
     * Settings from the module app (see SettingsProvider), refreshed at every screen-off.
     * Animation constants live in {@link Anim}.
     */
    static volatile Anim.Config config = new Anim.Config();

    static boolean debug() {
        return config.debug;
    }

    /** Ask the module app for the current settings. Keeps the last good copy on failure. */
    static void loadConfig(Context c) {
        try {
            Bundle b = c.getContentResolver().call(SettingsProvider.URI, "get", null, null);
            if (b != null) config = Anim.Config.from(b);
        } catch (Throwable t) {
            log("could not read settings: " + t);
        }
    }

    /**
     * Views whose direct children are the icons/widgets to animate. Simple class name must END
     * with one of these. Seen on One UI 9.5 (One UI Home 18.5, "honeyspace"):
     *   HomeView > WorkspaceContainer > WorkspaceFastRecyclerView > WorkspaceCellLayoutContainer
     *     > WorkspaceCellLayout > IconContainer / FolderIconContainer / widget host
     *   HomeView > HotseatContainer > HotseatCellLayout > IconContainer   (the dock)
     * ShortcutAndWidgetContainer covers AOSP Launcher3-style launchers.
     */
    static final Pattern CONTAINER =
            Pattern.compile(".*(ShortcutAndWidgetContainer|CellLayout)");

    private static final WeakHashMap<Activity, UnlockAnimator> INSTANCES = new WeakHashMap<>();

    static void attach(Activity a) {
        if (INSTANCES.containsKey(a)) return;
        UnlockAnimator u = new UnlockAnimator(a);
        INSTANCES.put(a, u);
        u.register();
        u.toast("hooked " + a.getClass().getSimpleName());
    }

    static UnlockAnimator get(Activity a) {
        return INSTANCES.get(a);
    }

    static void detach(Activity a) {
        UnlockAnimator u = INSTANCES.remove(a);
        if (u != null) u.unregister();
    }

    private final Activity activity;
    private final KeyguardManager keyguard;
    private final PowerManager power;
    private ViewTreeObserver.OnPreDrawListener pin;
    private boolean armed;
    private boolean resumed;
    private boolean debugDumped;
    private final List<View> prepared = new ArrayList<>();
    private final List<Anim.Item> items = new ArrayList<>();
    private Anim.Config itemsConfig;
    private ValueAnimator running;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String action = i.getAction();
            log("broadcast " + action);
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                if (!armed || items.isEmpty()) arm(); // usually already armed in onPause
            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                maybePlay("USER_PRESENT");
            }
        }
    };

    private UnlockAnimator(Activity a) {
        activity = a;
        keyguard = a.getSystemService(KeyguardManager.class);
        power = a.getSystemService(PowerManager.class);
    }

    private void register() {
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        try {
            activity.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            log("registerReceiver failed: " + t);
        }
    }

    private void unregister() {
        try {
            activity.unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
    }

    void onResumed() {
        resumed = true;
        log("onResume, keyguardLocked=" + (keyguard != null && keyguard.isKeyguardLocked()) + " armed=" + armed);
        maybePlay("onResume");
    }

    void onPaused() {
        resumed = false;
        // One UI Home is paused and stopped ~200 ms BEFORE the SCREEN_OFF broadcast arrives. Its
        // last drawn frame (icons visible) then stays on its surface and flashes at unlock before
        // our hidden state is drawn. So when the pause is caused by the screen going off, hide
        // the icons right now and force one frame to draw while the window can still draw.
        boolean interactive = power == null || power.isInteractive();
        log("onPause, interactive=" + interactive);
        if (!interactive) {
            arm();
            if (!items.isEmpty()) {
                hideSurface();
                activity.getWindow().getDecorView().invalidate();
            }
        }
    }

    private boolean surfaceHidden;
    private SurfaceControl hiddenSurface;
    private int pinFrames;

    private SurfaceControl surface() {
        try {
            Object vri = XposedHelpers.callMethod(activity.getWindow().getDecorView(), "getViewRootImpl");
            if (vri == null) return null;
            // Prefer the BLAST layer that holds the app's buffers: the window manager sets alpha on
            // the window surface itself but leaves this child alone.
            SurfaceControl sc = null;
            try {
                sc = (SurfaceControl) XposedHelpers.getObjectField(vri, "mBlastSurfaceControl");
            } catch (Throwable ignored) {
            }
            if (sc == null || !sc.isValid()) {
                sc = (SurfaceControl) XposedHelpers.callMethod(vri, "getSurfaceControl");
            }
            return sc != null && sc.isValid() ? sc : null;
        } catch (Throwable t) {
            log("no surface: " + t);
            return null;
        }
    }

    /**
     * Makes the launcher window's surface transparent right away, without drawing. Its last
     * frame (icons visible) can then never flash at unlock. The wallpaper is a separate window,
     * so it still shows.
     */
    private void hideSurface() {
        SurfaceControl sc = surface();
        if (sc == null) return;
        try {
            new SurfaceControl.Transaction().setAlpha(sc, 0f).apply();
            surfaceHidden = true;
            hiddenSurface = sc;
            log("surface hidden");
        } catch (Throwable t) {
            log("hideSurface failed: " + t);
        }
    }

    /** Shows the surface again, together with the next frame drawn (if onDraw), else now. */
    private void showSurface(boolean onDraw) {
        if (!surfaceHidden) return;
        surfaceHidden = false;
        hiddenSurface = null;
        SurfaceControl sc = surface();
        if (sc == null) return;
        try {
            SurfaceControl.Transaction t = new SurfaceControl.Transaction().setAlpha(sc, 1f);
            View decor = activity.getWindow().getDecorView();
            if (onDraw && decor.getRootSurfaceControl() != null
                    && decor.getRootSurfaceControl().applyTransactionOnDraw(t)) {
                decor.invalidate();
            } else {
                t.apply();
            }
            log("surface shown" + (onDraw ? " with next frame" : ""));
        } catch (Throwable t) {
            log("showSurface failed: " + t);
            try {
                new SurfaceControl.Transaction().setAlpha(sc, 1f).apply();
            } catch (Throwable ignored) {
            }
        }
        // Safety net: never leave the home screen invisible.
        activity.getWindow().getDecorView().postDelayed(() -> {
            SurfaceControl s2 = surface();
            if (s2 != null && !surfaceHidden) {
                try {
                    new SurfaceControl.Transaction().setAlpha(s2, 1f).apply();
                } catch (Throwable ignored) {
                }
            }
        }, 1500);
    }

    /** Keeps armed icons in their start state on every frame, in case One UI Home resets them. */
    private void pinStartState() {
        if (pin != null) return;
        pinFrames = 0;
        final ViewTreeObserver vto = activity.getWindow().getDecorView().getViewTreeObserver();
        pin = () -> {
            if (armed && !items.isEmpty() && itemsConfig != null) {
                View first = items.get(0).view;
                if (pinFrames < 3) {
                    log("pinned frame " + pinFrames + ": first icon alpha=" + first.getAlpha()
                            + " attached=" + first.isAttachedToWindow());
                }
                pinFrames++;
                for (Anim.Item it : items) it.apply(itemsConfig, 0f);
                // Android destroys the window's buffer layer while the launcher is stopped and
                // makes a new one at unlock, so hide again here: this runs after the new layer
                // exists and before its first frame is drawn.
                SurfaceControl sc = surface();
                if (sc != null) { // Java object may be reused for the new layer: always re-apply
                    try {
                        new SurfaceControl.Transaction().setAlpha(sc, 0f).apply();
                        hiddenSurface = sc;
                        surfaceHidden = true;
                        if (pinFrames <= 3) log("surface hidden (pre-draw)");
                    } catch (Throwable t) {
                        log("pre-draw hide failed: " + t);
                    }
                }
            }
            return true;
        };
        vto.addOnPreDrawListener(pin);
    }

    private void unpin() {
        if (pin == null) return;
        try {
            activity.getWindow().getDecorView().getViewTreeObserver().removeOnPreDrawListener(pin);
        } catch (Throwable ignored) {
        }
        pin = null;
    }

    void onFocusChanged(boolean focus) {
        if (focus && !armed) showSurface(false); // safety net
        if (focus) {
            log("focus gained, keyguardLocked=" + (keyguard != null && keyguard.isKeyguardLocked()) + " armed=" + armed);
            maybePlay("focus");
        }
    }

    // ---------------------------------------------------------------------------------

    private void arm() {
        armed = true;
        prepare();
        if (!items.isEmpty()) pinStartState();
    }

    private void maybePlay(String why) {
        if (!armed) return;
        if (prepared.isEmpty() && (resumed || activity.hasWindowFocus())
                && (keyguard == null || !keyguard.isKeyguardLocked())) {
            // Arming at screen-off found nothing (e.g. views not laid out yet): try again now.
            prepare();
        }
        if (keyguard != null && keyguard.isKeyguardLocked()) return; // still on lock screen
        armed = false;
        if (resumed || activity.hasWindowFocus()) {
            log("play (" + why + "), " + prepared.size() + " views");
            toast(prepared.isEmpty()
                    ? "unlock seen, but no icons found. Dump: " + dumpPath()
                    : "animating " + prepared.size() + " views (" + why + ")");
            play();
        } else {
            // Unlocked into another app: restore icons silently.
            log("unlocked into another app (" + why + "), resetting");
            reset();
        }
    }

    /** Collect icons currently on screen and move them to the start state. */
    private void prepare() {
        cancelAndReset();
        loadConfig(activity);
        final Anim.Config c = config;
        if (!c.enabled) {
            log("animation turned off in settings");
            return;
        }
        View root = activity.getWindow().getDecorView();
        List<View> icons = new ArrayList<>();
        collectIcons(root, icons);
        if (c.debug && !debugDumped) {
            debugDumped = true;
            StringBuilder sb = new StringBuilder();
            dumpTree(root, 0, sb);
            writeDump(sb.toString());
        }
        if (icons.isEmpty()) {
            log("no icon containers found");
            return;
        }

        int[] screenCenter = screenCenter(root);
        float height = root.getHeight();
        List<View> keep = new ArrayList<>();
        List<Boolean> keepDock = new ArrayList<>();
        for (View v : icons) {
            boolean dock = v.getParent() != null
                    && v.getParent().getClass().getSimpleName().contains("Hotseat");
            if (dock && !c.dock) continue;
            keep.add(v);
            keepDock.add(dock);
        }
        int n = keep.size();
        float[] xs = new float[n], ys = new float[n], ws = new float[n];
        boolean[] docks = new boolean[n];
        for (int i = 0; i < n; i++) {
            float[] ctr = centerOnScreen(keep.get(i));
            xs[i] = ctr[0];
            ys[i] = ctr[1];
            ws[i] = keep.get(i).getWidth();
            docks[i] = keepDock.get(i);
        }
        for (Anim.Item it : Anim.build(keep, xs, ys, ws, docks, screenCenter[0], screenCenter[1],
                height, c)) {
            it.apply(c, 0f);
            items.add(it);
            prepared.add(it.view);
        }
        itemsConfig = c;
        log("armed " + items.size() + " views, style " + c.style + " speed " + c.speed
                + " stagger " + c.stagger + " zoom " + c.zoom);
    }

    private void play() {
        unpin();
        showSurface(true);
        final List<Anim.Item> run = new ArrayList<>(items);
        final Anim.Config c = itemsConfig;
        items.clear();
        prepared.clear();
        if (run.isEmpty() || c == null) return;
        final ValueAnimator[] self = new ValueAnimator[1];
        self[0] = Anim.run(run, c, () -> {
            if (running == self[0]) running = null;
        });
        running = self[0];
    }

    private void reset() {
        cancelAndReset();
    }

    private void cancelAndReset() {
        unpin();
        showSurface(false);
        if (running != null) {
            ValueAnimator r = running;
            running = null;
            r.end(); // end listener restores every icon
        }
        for (Anim.Item it : items) it.clear();
        items.clear();
        prepared.clear();
    }

    // ---------------------------------------------------------------------------------

    /**
     * Find icon/widget views: the children of matching containers that are on screen.
     * For nested matches (CellLayout > ShortcutAndWidgetContainer) the innermost wins,
     * so we animate individual icons rather than whole pages.
     */
    private void collectIcons(View root, List<View> out) {
        Rect screen = new Rect(0, 0, root.getWidth(), root.getHeight());
        // Start below the DecorView: when the screen turns off the launcher is already stopped
        // and Android marks its DecorView INVISIBLE, so isShown()/getGlobalVisibleRect() would
        // reject every icon. Check each view's own visibility and its position instead.
        if (!(root instanceof ViewGroup)) return;
        ViewGroup rg = (ViewGroup) root;
        for (int i = 0; i < rg.getChildCount(); i++) collectIcons(rg.getChildAt(i), screen, out);
    }

    private void collectIcons(View v, Rect screen, List<View> out) {
        if (!(v instanceof ViewGroup) || v.getVisibility() != View.VISIBLE || v.getAlpha() == 0f) return;
        ViewGroup g = (ViewGroup) v;
        boolean isContainer = CONTAINER.matcher(g.getClass().getSimpleName()).matches();
        if (isContainer && !hasContainerChild(g)) {
            if (!onScreen(g, screen)) return; // off-screen workspace page
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE && c.getWidth() > 0 && onScreen(c, screen)) out.add(c);
            }
            return;
        }
        for (int i = 0; i < g.getChildCount(); i++) collectIcons(g.getChildAt(i), screen, out);
    }

    private static boolean onScreen(View v, Rect screen) {
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        return Rect.intersects(screen, new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight()));
    }

    private boolean hasContainerChild(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof ViewGroup) {
                if (CONTAINER.matcher(c.getClass().getSimpleName()).matches()) return true;
                if (hasContainerChild((ViewGroup) c)) return true;
            }
        }
        return false;
    }

    private static int[] screenCenter(View root) {
        return new int[]{root.getWidth() / 2, root.getHeight() / 2};
    }

    private static float[] centerOnScreen(View v) {
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        return new float[]{loc[0] + v.getWidth() / 2f, loc[1] + v.getHeight() / 2f};
    }

    /** Builds a dump of the visible view tree, to find Samsung's class names. */
    private void dumpTree(View v, int depth, StringBuilder out) {
        if (depth > 25 || (depth > 0 && v.getVisibility() == View.GONE)) return;
        for (int i = 0; i < depth; i++) out.append("  ");
        out.append(v.getClass().getName());
        if (v.getClass().getSuperclass() != null) {
            out.append(" extends ").append(v.getClass().getSuperclass().getName());
        }
        out.append(" ").append(v.getWidth()).append('x').append(v.getHeight());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            out.append(" [").append(g.getChildCount()).append(" children]");
            if (CONTAINER.matcher(g.getClass().getSimpleName()).matches()) out.append("  <-- MATCHED");
            out.append('\n');
            for (int i = 0; i < g.getChildCount(); i++) dumpTree(g.getChildAt(i), depth + 1, out);
        } else {
            out.append('\n');
        }
    }

    private String dumpPath() {
        File dir = activity.getExternalFilesDir(null);
        return dir == null ? "(no storage)" : new File(dir, "iosunlock-dump.txt").getAbsolutePath();
    }

    private void writeDump(String text) {
        for (String line : text.split("\n")) log(line);
        try (FileWriter w = new FileWriter(dumpPath())) {
            w.write(text);
            log("dump written to " + dumpPath());
        } catch (Throwable t) {
            log("could not write dump: " + t);
        }
    }

    private void toast(String msg) {
        if (!config.debug) return;
        try {
            Toast.makeText(activity, "iOS Unlock: " + msg, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static void log(String s) {
        XposedBridge.log(MainHook.TAG + s);
    }
}
