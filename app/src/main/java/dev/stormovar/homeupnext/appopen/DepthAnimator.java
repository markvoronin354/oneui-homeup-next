package dev.stormovar.homeupnext.appopen;

import dev.stormovar.homeupnext.ui.*;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * The "depth" part of the concept animation, applied to One UI Home itself.
 *
 * One progress value drives everything: 0 = normal home screen, 1 = home screen sitting
 * behind an open app (blurred, zoomed in, wallpaper blurred). When an app opens the value
 * eases 0 -> 1 alongside One UI's own window-from-icon motion. While the app is open the
 * home screen stays at 1, so when you go back home its first frame is already blurred and
 * zoomed, and it then springs back to 0 while the window shrinks into its icon.
 *
 *  - icons around the opened app fly outward from it (translation per icon, falling off with
 *    distance), and fly back in when you return
 *  - icons/dock/widgets: RenderEffect blur + slight scale on the launcher's root view
 *  - wallpaper: background blur on the launcher window's surface (blurs what's behind it)
 *  - optional wallpaper zoom via WallpaperManager.setWallpaperZoomOut (hidden API)
 */
final class DepthAnimator {

    static volatile Config config = new Config();

    private static final WeakHashMap<Activity, DepthAnimator> INSTANCES = new WeakHashMap<>();
    private static final PathInterpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    static void attach(Activity a) {
        if (INSTANCES.containsKey(a)) return;
        DepthAnimator d = new DepthAnimator(a);
        INSTANCES.put(a, d);
        d.loadConfig();
        d.log("hooked " + a.getClass().getName());
    }

    static DepthAnimator get(Activity a) {
        return a == null ? null : INSTANCES.get(a);
    }

    /** The home screen instance, for hooks that don't know the activity (LauncherApps). */
    static DepthAnimator any() {
        // One UI Home can keep more than one home activity alive (e.g. for other displays).
        // Pick the one on screen: focused, else last resumed, else any visible one.
        DepthAnimator shown = null, first = null;
        for (DepthAnimator d : INSTANCES.values()) {
            if (first == null) first = d;
            try {
                if (d.activity.hasWindowFocus()) return d;
                if (shown == null && d.activity.getWindow().getDecorView().isShown()) shown = d;
            } catch (Throwable ignored) {
            }
        }
        DepthAnimator last = lastResumed != null ? lastResumed.get() : null;
        if (last != null && INSTANCES.containsValue(last)) return last;
        return shown != null ? shown : first;
    }

    private static java.lang.ref.WeakReference<DepthAnimator> lastResumed;

    static void detach(Activity a) {
        DepthAnimator d = INSTANCES.remove(a);
        if (d != null) d.cancel();
    }

    private final Activity activity;
    private final KeyguardManager keyguard;
    private final PowerManager power;
    private final float density;

    private float progress;          // current depth, 0..1 (may overshoot below 0 on bounce)
    private float target;            // where the running animation is heading
    private ValueAnimator running;
    private volatile boolean ownScreenLaunch; // launcher opened one of its own screens: skip the next pause
    private boolean effectSet;
    private Config active = config;  // config snapshot for the current open/close cycle

    /** Where the opened app's icon is, in window coordinates. NaN = unknown. */
    private float originX = Float.NaN, originY = Float.NaN;
    private float touchX = Float.NaN, touchY = Float.NaN;
    private long touchTime;

    /**
     * An icon pushed away from the origin: offset (dx, dy) from its resting translation when the
     * home screen is fully behind an app. Each animation runs the offset from wherever the icon
     * is right now to its target, so a new open can interrupt a settle mid-flight.
     */
    private static final class Item {
        final View view;
        final float baseTx, baseTy, dx, dy;
        float fromX, fromY, toX, toY;

        Item(View v, float baseTx, float baseTy, float dx, float dy) {
            view = v;
            this.baseTx = baseTx;
            this.baseTy = baseTy;
            this.dx = dx;
            this.dy = dy;
        }

        float offX() {
            return view.getTranslationX() - baseTx;
        }

        float offY() {
            return view.getTranslationY() - baseTy;
        }

        /** Start a run toward depth {@code target} (0 = resting, 1 = pushed out). */
        void start(float target) {
            fromX = offX();
            fromY = offY();
            toX = dx * target;
            toY = dy * target;
        }

        void set(float f) {
            view.setTranslationX(baseTx + fromX + (toX - fromX) * f);
            view.setTranslationY(baseTy + fromY + (toY - fromY) * f);
        }

        void rest() {
            view.setTranslationX(baseTx);
            view.setTranslationY(baseTy);
        }
    }

    private final List<Item> items = new ArrayList<>();
    private java.lang.ref.WeakReference<View> lastIcon;

    /**
     * Containers whose direct children are the icons. Seen on One UI 9.5 by the unlock module:
     * WorkspaceCellLayout / HotseatCellLayout > IconContainer. ShortcutAndWidgetContainer covers
     * AOSP-style launchers.
     */
    static final Pattern CONTAINER = Pattern.compile(".*(ShortcutAndWidgetContainer|CellLayout)");

    private DepthAnimator(Activity a) {
        activity = a;
        keyguard = a.getSystemService(KeyguardManager.class);
        power = a.getSystemService(PowerManager.class);
        density = a.getResources().getDisplayMetrics().density;
    }

    // ---- triggers --------------------------------------------------------------------------------

    /** Remember the finger position: fallback for where the opened icon is. */
    void onTouchDown(float rawX, float rawY) {
        touchX = rawX;
        touchY = rawY;
        touchTime = android.os.SystemClock.uptimeMillis();
    }

    /** @param source the tapped icon's bounds on screen, if the launcher passed them, else null */
    void onAppLaunch(String why, Rect source) {
        // One UI Home starts apps from a background thread: views and animators belong on main.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            final Rect src = source != null ? new Rect(source) : null;
            activity.runOnUiThread(() -> onAppLaunch(why, src));
            return;
        }
        try {
            launch(why, source);
        } catch (Throwable t) {
            log("open (" + why + ") crashed: " + t);
        }
    }

    private void launch(String why, Rect source) {
        loadConfig();
        active = config;
        if (!active.enabled) {
            log("open (" + why + ") skipped: turned off in settings");
            return;
        }
        if (active.style != StyleMath.DEPTH) {
            // Other styles animate the app window itself (StyleTransitions); the home screen
            // only needs to say where the tapped icon is.
            if (!"pause".equals(why)) {
                float[] o = origin(source);
                RectF icon;
                if (source != null && !source.isEmpty()) {
                    icon = new RectF(source);
                } else {
                    int[] win = new int[2];
                    activity.getWindow().getDecorView().getLocationOnScreen(win);
                    float s = 30f * density;
                    icon = new RectF(o[0] + win[0] - s, o[1] + win[1] - s, o[0] + win[0] + s, o[1] + win[1] + s);
                }
                StyleTransitions.noteLaunch(icon);
                log("open (" + why + ") with " + StyleMath.NAMES[active.style] + ", icon " + icon.toShortString());
            }
            return;
        }
        if (target == 1f && running != null) return;      // already opening
        if (progress >= 0.999f && running == null) return; // already behind an app
        // From rest or in the middle of settling back: push away from the newly tapped icon,
        // starting from wherever the icons are now.
        float[] o = origin(source);
        originX = o[0];
        originY = o[1];
        collectItems();
        log("open (" + why + "), origin " + originX + "," + originY + ", " + items.size() + " icons");
        animateTo(1f, false);
    }

    boolean homeFocused() {
        try {
            return activity.hasWindowFocus();
        } catch (Throwable t) {
            return false;
        }
    }

    void markOwnScreenLaunch() {
        ownScreenLaunch = true;   // cleared at the next resume, so pause and stop both skip
    }

    void onPaused() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            activity.runOnUiThread(this::onPaused);
            return;
        }
        if (ownScreenLaunch) return;
        boolean interactive = power == null || power.isInteractive();
        boolean locked = keyguard != null && keyguard.isKeyguardLocked();
        if (!interactive || locked) {           // screen off / lock: leave the home screen alone
            log("pause ignored (interactive=" + interactive + ", locked=" + locked + ")");
            return;
        }
        onAppLaunch("pause", null);
    }

    void onResumed(String why) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            activity.runOnUiThread(() -> onResumed(why));
            return;
        }
        lastResumed = new java.lang.ref.WeakReference<>(this);
        ownScreenLaunch = false;
        if (config.style != StyleMath.DEPTH) {
            StyleTransitions.onHomeResumed(this, keyguard != null && keyguard.isKeyguardLocked());
        }
        if (progress <= 0.001f && (running == null || target == 0f)) return;
        if (running != null && target == 0f) return;     // already settling
        boolean locked = keyguard != null && keyguard.isKeyguardLocked();
        if (locked || !active.enabled) {
            log("snap back (" + why + ", locked=" + locked + ")");
            cancel();
            clearItems();
            apply(0f);
            return;
        }
        log("close (" + why + ")");
        animateTo(0f, true);
    }

    // ---- animation -------------------------------------------------------------------------------

    private void animateTo(float to, boolean spring) {
        if (running != null) running.cancel();
        target = to;
        View r = root();
        if (r == null || !r.isShown()) log("animate to " + to + ": root " + (r == null ? "missing" : "hidden"));
        final float from = progress;
        for (Item it : items) it.start(to);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        if (spring) {
            M3.Spring s = new M3.Spring(active.closeDamping(), active.closeStiffness());
            a.setInterpolator(s);
            a.setDuration(s.durationMs);
        } else {
            a.setInterpolator(EMPHASIZED_DECEL);
            a.setDuration(active.openMs());
        }
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            for (Item it : items) it.set(f);
            apply(from + (to - from) * f);
        });
        a.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (running == animation) running = null;
                if (!cancelled) {
                    for (Item it : items) it.set(1f);
                    apply(to);
                    if (to == 0f) clearItems();
                }
            }
        });
        a.start();
        running = a;
    }

    private void cancel() {
        if (running != null) running.cancel();
        running = null;
    }

    /** Puts the home screen at depth {@code p}. p may dip slightly below 0 during the bounce. */
    private void apply(float p) {
        progress = p;
        Config c = active;
        View root = root();
        if (root == null) return;

        float depth = Math.max(0f, Math.min(1f, p));
        // Zoom follows p directly so the bounce shows as a small overshoot below 1x.
        float scale = 1f + c.zoom * Math.min(1f, p);
        root.setPivotX(root.getWidth() / 2f);
        root.setPivotY(root.getHeight() / 2f);
        root.setScaleX(scale);
        root.setScaleY(scale);

        float r = c.blurDp() * density * depth;
        if (r >= 0.5f) {
            root.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
            effectSet = true;
        } else if (effectSet) {
            root.setRenderEffect(null);
            effectSet = false;
        }

        if (c.wallpaperBlur) setWindowBlur(Math.round(r * 1.6f));
        else setWindowBlur(0);
        if (c.wallpaperZoom) setWallpaperZoom(depth);
    }

    // ---- for StyleTransitions ---------------------------------------------------------------------

    View homeRoot() {
        return root();
    }

    float density() {
        return density;
    }

    void wallpaperBlur(int radiusPx) {
        setWindowBlur(Math.max(0, radiusPx));
    }

    void logPublic(String s) {
        log(s);
    }

    /** The view everything in One UI Home hangs off (HomeView and friends). */
    private View root() {
        try {
            View decor = activity.getWindow().getDecorView();
            // The decor child that holds the icons. On One UI 9.5 the first child is not always
            // it (logs showed it invisible while the home screen was on screen).
            View anchor = !items.isEmpty() ? items.get(0).view : lastIcon != null ? lastIcon.get() : null;
            if (anchor != null && anchor.isAttachedToWindow()) {
                View v = anchor;
                while (v.getParent() instanceof View && v.getParent() != decor) v = (View) v.getParent();
                if (v.getParent() == decor) return v;
            }
            if (decor instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) decor;
                for (int i = 0; i < g.getChildCount(); i++) {
                    if (g.getChildAt(i).getVisibility() == View.VISIBLE) return g.getChildAt(i);
                }
            }
            return decor;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- icons ----------------------------------------------------------------------------------

    private float[] origin(Rect source) {
        View decor = activity.getWindow().getDecorView();
        int[] win = new int[2];
        decor.getLocationOnScreen(win);
        if (source != null && !source.isEmpty()) {
            return new float[]{source.exactCenterX() - win[0], source.exactCenterY() - win[1]};
        }
        boolean fresh = android.os.SystemClock.uptimeMillis() - touchTime < 1500;
        if (!Float.isNaN(touchX) && fresh) {
            float[] o = {touchX - win[0], touchY - win[1]};
            touchX = Float.NaN;
            return o;
        }
        if (!Float.isNaN(originX)) return new float[]{originX, originY};
        // Unknown (opened from a notification, recents...): push from the bottom centre.
        return new float[]{decor.getWidth() / 2f, decor.getHeight() * 0.85f};
    }

    private void collectItems() {
        // Icons still moving from the last app keep their resting place and current offset.
        java.util.Map<View, Item> old = new java.util.HashMap<>();
        java.util.Map<View, float[]> offsets = new java.util.HashMap<>();
        for (Item it : items) {
            old.put(it.view, it);
            offsets.put(it.view, new float[]{it.offX(), it.offY()});
            it.rest();                         // measure resting positions (not drawn)
        }
        items.clear();
        Config c = active;
        View root = root();
        if (c.push <= 0.001f || root == null) {
            for (Item it : old.values()) it.rest();
            return;
        }
        float scaleX = root.getScaleX(), scaleY = root.getScaleY();
        root.setScaleX(1f);
        root.setScaleY(1f);
        View decor = activity.getWindow().getDecorView();
        List<View> icons = new ArrayList<>();
        Rect screen = new Rect(0, 0, decor.getWidth(), decor.getHeight());
        // Start below the DecorView and don't judge views by alpha: One UI Home may fade
        // its own layers while it starts the app's window animation.
        if (decor instanceof ViewGroup) {
            ViewGroup dg = (ViewGroup) decor;
            for (int i = 0; i < dg.getChildCount(); i++) collectIcons(dg.getChildAt(i), screen, icons);
        }
        if (icons.isEmpty() && c.debug) writeDump(decor);
        float w = root.getWidth();
        int[] loc = new int[2];
        for (View v : icons) {
            v.getLocationInWindow(loc);
            float cx = loc[0] + v.getWidth() / 2f, cy = loc[1] + v.getHeight() / 2f;
            float vx = cx - originX, vy = cy - originY;
            float d = (float) Math.hypot(vx, vy);
            float push = c.pushAt(d, w, Math.min(v.getWidth(), v.getHeight()));
            if (push <= 0.5f) continue;
            // Translation is in the parent's units; undo any scale on the way down.
            float s = Math.max(0.1f, v.getScaleX());
            Item prev = old.remove(v);
            float bx = prev != null ? prev.baseTx : v.getTranslationX();
            float by = prev != null ? prev.baseTy : v.getTranslationY();
            items.add(new Item(v, bx, by, vx / d * push / s, vy / d * push / s));
        }
        // Put moving icons back where they were on screen; the animation takes it from there.
        for (Item it : items) {
            float[] off = offsets.get(it.view);
            if (off != null) {
                it.view.setTranslationX(it.baseTx + off[0]);
                it.view.setTranslationY(it.baseTy + off[1]);
            }
        }
        for (Item it : old.values()) it.rest();   // no longer pushed (e.g. now the tapped icon)
        root.setScaleX(scaleX);
        root.setScaleY(scaleY);
        if (!icons.isEmpty()) lastIcon = new java.lang.ref.WeakReference<>(icons.get(0));
        log("found " + icons.size() + " icons, pushing " + items.size());
    }

    private void clearItems() {
        for (Item it : items) it.rest();
        items.clear();
    }

    /** Children of the innermost matching containers that are on screen (current page + dock). */
    private static void collectIcons(View v, Rect screen, List<View> out) {
        if (!(v instanceof ViewGroup) || v.getVisibility() != View.VISIBLE) return;
        ViewGroup g = (ViewGroup) v;
        if (CONTAINER.matcher(g.getClass().getSimpleName()).matches() && !hasContainerChild(g)) {
            if (!onScreen(g, screen)) return;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE && c.getWidth() > 0 && onScreen(c, screen)) out.add(c);
            }
            return;
        }
        for (int i = 0; i < g.getChildCount(); i++) collectIcons(g.getChildAt(i), screen, out);
    }

    private static boolean hasContainerChild(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof ViewGroup) {
                if (CONTAINER.matcher(c.getClass().getSimpleName()).matches()) return true;
                if (hasContainerChild((ViewGroup) c)) return true;
            }
        }
        return false;
    }

    /** View tree with class names, sizes, positions, visibility and alpha, to find the icons. */
    private void writeDump(View decor) {
        try {
            StringBuilder sb = new StringBuilder();
            dumpTree(decor, 0, sb);
            sendToApp("dump", sb.toString());
            log("no icons: view tree saved for the debug log");
        } catch (Throwable t) {
            log("dump failed: " + t);
        }
    }

    private static void dumpTree(View v, int depth, StringBuilder out) {
        if (depth > 30 || out.length() > 250_000) return;
        for (int i = 0; i < depth; i++) out.append("  ");
        out.append(v.getClass().getName());
        Class<?> sup = v.getClass().getSuperclass();
        if (sup != null) out.append(" extends ").append(sup.getName());
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        out.append(" ").append(v.getWidth()).append('x').append(v.getHeight())
                .append(" @").append(loc[0]).append(',').append(loc[1])
                .append(" vis=").append(v.getVisibility() == View.VISIBLE ? "V" : v.getVisibility() == View.INVISIBLE ? "I" : "G")
                .append(" a=").append(v.getAlpha());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            out.append(" [").append(g.getChildCount()).append(" children]");
            if (CONTAINER.matcher(g.getClass().getSimpleName()).matches()) out.append("  <-- MATCHED");
            out.append('\n');
            if (v.getVisibility() == View.GONE) return;
            for (int i = 0; i < g.getChildCount(); i++) dumpTree(g.getChildAt(i), depth + 1, out);
        } else {
            out.append('\n');
        }
    }

    private static boolean onScreen(View v, Rect screen) {
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        return Rect.intersects(screen, new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight()));
    }

    // ---- wallpaper ------------------------------------------------------------------------------

    private int lastWindowBlur = -1;
    private boolean blurFailed;

    /**
     * Background blur on the launcher window's surface. One UI Home's window is translucent and
     * sits right above the wallpaper, so this blurs the wallpaper (same trick as AOSP Launcher3's
     * DepthController). Needs "cross-window blur", which Samsung disables when Reduce
     * transparency / Reduce animations is on.
     */
    private void setWindowBlur(int radius) {
        if (blurFailed || radius == lastWindowBlur) return;
        try {
            WindowManager wm = activity.getWindowManager();
            if (radius > 0 && wm != null && !wm.isCrossWindowBlurEnabled()) {
                log("cross-window blur is disabled on this device, wallpaper blur skipped");
                blurFailed = true;
                return;
            }
            Object vri = XposedHelpers.callMethod(activity.getWindow().getDecorView(), "getViewRootImpl");
            if (vri == null) return;
            SurfaceControl sc = (SurfaceControl) XposedHelpers.callMethod(vri, "getSurfaceControl");
            if (sc == null || !sc.isValid()) return;
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            XposedHelpers.callMethod(t, "setBackgroundBlurRadius", sc, radius);
            t.apply();
            lastWindowBlur = radius;
        } catch (Throwable t) {
            log("wallpaper blur failed: " + t);
            blurFailed = true;
        }
    }

    private float lastZoom = -1f;
    private boolean zoomFailed;

    private void setWallpaperZoom(float z) {
        if (zoomFailed || Math.abs(z - lastZoom) < 0.002f) return;
        try {
            IBinder token = activity.getWindow().getDecorView().getWindowToken();
            if (token == null) return;
            WallpaperManager wm = WallpaperManager.getInstance(activity);
            XposedHelpers.callMethod(wm, "setWallpaperZoomOut", token, z);
            lastZoom = z;
        } catch (Throwable t) {
            log("wallpaper zoom failed: " + t);
            zoomFailed = true;
        }
    }

    // ---- settings / debug -------------------------------------------------------------------------

    private void loadConfig() {
        try {
            Bundle b = activity.getContentResolver().call(SettingsProvider.URI, "get", null, null);
            if (b != null) config = Config.from(b);
        } catch (Throwable t) {
            log("could not read settings: " + t);
        }
    }

    private void log(String s) {
        XposedBridge.log(MainHook.TAG + s);
        if (config.debug) {
            toast(s);
            appendFile(s);
        }
    }

    /** Debug trail, kept by the module app (Settings > Debug > Save debug log). */
    private void appendFile(String s) {
        sendToApp("log", new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                .format(new java.util.Date()) + " " + s);
    }

    private void sendToApp(String method, String text) {
        try {
            Bundle r = activity.getContentResolver().call(SettingsProvider.URI, method, text, null);
            if (r == null || !r.getBoolean("ok")) {
                logFailure("debug " + method + " not saved: " + (r == null ? "no answer" : r.getString("error")));
            }
        } catch (Throwable t) {
            logFailure("debug " + method + " not saved: " + t);
        }
    }

    private boolean failureShown;

    private void logFailure(String s) {
        XposedBridge.log(MainHook.TAG + s);
        if (failureShown) return;
        failureShown = true;
        toast(s);
    }

    /** Called by MainHook for every hook that fires, so we can see which ones One UI uses. */
    void event(String s) {
        boolean shown = false, focus = false;
        int display = -1;
        try {
            shown = activity.getWindow().getDecorView().isShown();
            focus = activity.hasWindowFocus();
            display = activity.getDisplay().getDisplayId();
        } catch (Throwable ignored) {
        }
        String extra = INSTANCES.size() > 1 || !shown || display != 0
                ? " #" + Integer.toHexString(System.identityHashCode(activity)) + "/" + INSTANCES.size()
                + " shown=" + shown + " disp=" + display : "";
        log(s + " p=" + String.format(java.util.Locale.US, "%.2f", progress)
                + (focus ? " focus" : "") + extra);
    }

    private void toast(String s) {
        if (!config.debug) return;
        try {
            activity.runOnUiThread(() -> Toast.makeText(activity.getApplicationContext(),
                    "AppOpen: " + s, Toast.LENGTH_SHORT).show());
        } catch (Throwable ignored) {
        }
    }
}
