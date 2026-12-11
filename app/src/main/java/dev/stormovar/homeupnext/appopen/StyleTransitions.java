package dev.stormovar.homeupnext.appopen;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * The Genie, Circular reveal, Card flip and Cube turn styles.
 *
 * One UI Home animates the app window itself through a shell remote transition: it hands the
 * system an {@code IRemoteTransition} (wrapped in {@code android.window.RemoteTransition}), and
 * the system calls its {@code startAnimation(token, TransitionInfo, startT, finishCallback)} with
 * a leash for every window taking part. Both are framework classes, so we see every remote
 * transition One UI Home creates by hooking RemoteTransition's constructor, and hook
 * {@code startAnimation} on whatever class One UI Home implements it with (obfuscated, so found
 * at run time).
 *
 * When a style other than Depth is picked and the transition is "home -> app" or "app -> home",
 * we run our own animation on the leashes instead of One UI's and call the finish callback
 * ourselves. Anything we don't recognise (or any error before we take over) goes to One UI as
 * usual. Swipe-up-to-home is a different, finger-driven path (recents transition) and keeps One
 * UI's own motion.
 */
final class StyleTransitions {

    private static final int TRANSIT_OPEN = 1, TRANSIT_CLOSE = 2, TRANSIT_TO_FRONT = 3, TRANSIT_TO_BACK = 4;
    private static final int FLAG_IS_WALLPAPER = 1 << 1;
    private static final int ACTIVITY_TYPE_HOME = 2;

    private static final PathInterpolator OPEN_EASE = new PathInterpolator(0.3f, 0f, 0.1f, 1f);
    private static final PathInterpolator CLOSE_EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    private static final PathInterpolator TURN_EASE = new PathInterpolator(0.45f, 0f, 0.25f, 1f);

    private static final Set<Class<?>> HOOKED = new HashSet<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Last icon tapped on the home screen, screen coordinates, and when. */
    private static volatile RectF lastIcon;
    private static volatile long lastIconTime;
    /** Icon each opened app came from, by task id, so it closes back into it. */
    private static final Map<Integer, RectF> TASK_ICONS = new HashMap<>();

    static void install() {
        try {
            Class<?> rt = XposedHelpers.findClass("android.window.RemoteTransition", null);
            XposedBridge.hookAllConstructors(rt, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    for (Object o : param.args) {
                        if (o != null && isRemoteTransition(o.getClass())) hookRunner(o.getClass());
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + "RemoteTransition hook failed: " + t);
        }
        // Old-style remote animations: only logged, to see in the debug log if One UI uses them.
        try {
            XposedBridge.hookAllConstructors(XposedHelpers.findClass("android.view.RemoteAnimationAdapter", null), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] != null) {
                        debug("RemoteAnimationAdapter runner " + param.args[0].getClass().getName());
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static boolean isRemoteTransition(Class<?> c) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Class<?> i : k.getInterfaces()) {
                if (i.getName().equals("android.window.IRemoteTransition")) return true;
            }
        }
        return false;
    }

    private static void hookRunner(Class<?> c) {
        synchronized (HOOKED) {
            if (!HOOKED.add(c)) return;
        }
        // The method may be declared on a base class of the one we got.
        for (Class<?> k = c; k != null && !k.getName().startsWith("android."); k = k.getSuperclass()) {
            boolean found = false;
            for (Method m : k.getDeclaredMethods()) {
                if (!m.getName().equals("startAnimation") || m.getParameterTypes().length != 4) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (takeOver(param.args)) param.setResult(null);
                        } catch (Throwable t) {
                            XposedBridge.log(MainHook.TAG + "style transition: " + t);
                        }
                    }
                });
                found = true;
            }
            if (found) {
                debug("hooked remote transition " + k.getName());
                return;
            }
        }
        debug("no startAnimation on " + c.getName());
    }

    /** Called by DepthAnimator when an app is opened from the home screen. */
    static void noteLaunch(RectF iconOnScreen) {
        lastIcon = iconOnScreen;
        lastIconTime = SystemClock.uptimeMillis();
    }

    // ---- deciding --------------------------------------------------------------------------------

    private static final class Plan {
        boolean opening;
        int style;
        Config cfg;
        Object info, finish;
        SurfaceControl.Transaction startT;
        SurfaceControl app, home;
        Rect appBounds = new Rect();
        Point offset = new Point();
        RectF icon;
        int taskId = -1;
    }

    /** Runs on a binder thread. Returns true when we play the animation instead of One UI. */
    private static boolean takeOver(Object[] args) throws Exception {
        Config cfg = DepthAnimator.config;
        Plan p = new Plan();
        for (Object o : args) {
            if (o == null) continue;
            String n = o.getClass().getName();
            if (n.equals("android.window.TransitionInfo")) p.info = o;
            else if (o instanceof SurfaceControl.Transaction) p.startT = (SurfaceControl.Transaction) o;
            else if (hasMethod(o, "onTransitionFinished")) p.finish = o;
        }
        if (p.info == null || p.startT == null || p.finish == null) return false;

        List<?> changes = (List<?>) XposedHelpers.callMethod(p.info, "getChanges");
        Object appChange = null, homeChange = null;
        int appMode = 0, homeMode = 0, apps = 0;
        StringBuilder sum = cfg.debug ? new StringBuilder() : null;
        for (Object ch : changes) {
            int mode = (Integer) XposedHelpers.callMethod(ch, "getMode");
            int flags = (Integer) XposedHelpers.callMethod(ch, "getFlags");
            Object task = XposedHelpers.callMethod(ch, "getTaskInfo");
            String pkg = taskPackage(task);
            boolean home = isHome(task, pkg);
            if (sum != null) sum.append(" [m").append(mode).append(' ').append(pkg).append(home ? " home" : "")
                    .append((flags & FLAG_IS_WALLPAPER) != 0 ? " wp" : "").append(']');
            if ((flags & FLAG_IS_WALLPAPER) != 0) continue;
            if (home) {
                homeChange = ch;
                homeMode = mode;
            } else if (task != null) {
                if (appChange == null) {
                    appChange = ch;
                    appMode = mode;
                }
                apps++;
            }
        }
        int type = (Integer) XposedHelpers.callMethod(p.info, "getType");
        if (sum != null) debug("transition type " + type + sum + " style " + cfg.style);
        if (!cfg.enabled || cfg.style == StyleMath.DEPTH) return false;
        if (appChange == null || homeChange == null || apps != 1) return false;

        boolean appOpens = appMode == TRANSIT_OPEN || appMode == TRANSIT_TO_FRONT;
        boolean homeOpens = homeMode == TRANSIT_OPEN || homeMode == TRANSIT_TO_FRONT;
        if (appOpens == homeOpens) return false;
        p.opening = appOpens;
        p.style = cfg.style;
        p.cfg = cfg;
        p.app = (SurfaceControl) XposedHelpers.callMethod(appChange, "getLeash");
        p.home = (SurfaceControl) XposedHelpers.callMethod(homeChange, "getLeash");
        Rect b = (Rect) XposedHelpers.callMethod(appChange, p.opening ? "getEndAbsBounds" : "getStartAbsBounds");
        if (b == null || b.isEmpty()) b = (Rect) XposedHelpers.callMethod(appChange, "getEndAbsBounds");
        if (p.app == null || b == null || b.isEmpty()) return false;
        p.appBounds.set(b);
        p.offset = rootOffset(p.info);
        Object task = XposedHelpers.callMethod(appChange, "getTaskInfo");
        p.taskId = taskId(task);

        if (p.opening) {
            // Only apps opened from the home screen just now: not widgets' own launches etc.
            if (lastIcon == null || SystemClock.uptimeMillis() - lastIconTime > 2500) {
                debug("open not from a home icon, left to One UI");
                return false;
            }
            p.icon = new RectF(lastIcon);
            lastIcon = null;
            synchronized (TASK_ICONS) {
                TASK_ICONS.put(p.taskId, new RectF(p.icon));
            }
        } else {
            synchronized (TASK_ICONS) {
                p.icon = TASK_ICONS.get(p.taskId);
            }
            if (p.icon == null) {
                // Not opened by us (notification, Recents...): aim at the bottom middle.
                float s = b.width() * 0.16f;
                p.icon = new RectF(b.centerX() - s / 2f, b.bottom - s * 2f, b.centerX() + s / 2f, b.bottom - s);
            }
        }
        debug((p.opening ? "open" : "close") + " with " + StyleMath.NAMES[p.style] + ", task " + p.taskId);
        MAIN.post(() -> run(p));
        return true;
    }

    // ---- running ---------------------------------------------------------------------------------

    private static void run(Plan p) {
        DepthAnimator d = DepthAnimator.any();
        View homeView = d != null ? d.homeRoot() : null;
        Matrix m = new Matrix();
        StyleMath.Faces faces = new StyleMath.Faces();
        float w = p.appBounds.width(), h = p.appBounds.height();
        // Icon in the app window's own coordinates.
        RectF icon = new RectF(p.icon);
        icon.offset(-p.appBounds.left, -p.appBounds.top);
        float px = p.appBounds.left - p.offset.x, py = p.appBounds.top - p.offset.y;
        boolean turns = p.style == StyleMath.FLIP || p.style == StyleMath.CUBE;

        final boolean[] done = {false};
        Runnable finish = () -> {
            if (done[0]) return;
            done[0] = true;
            try {
                SurfaceControl.Transaction t = new SurfaceControl.Transaction();
                if (p.app.isValid()) {
                    if (p.opening) {
                        Surf.matrix(t, p.app, new Matrix(), px, py);
                        t.setAlpha(p.app, 1f);
                        Surf.crop(t, p.app, null);
                        Surf.corner(t, p.app, 0f);
                    } else {
                        t.setAlpha(p.app, 0f);
                    }
                }
                if (p.home != null && p.home.isValid()) t.setAlpha(p.home, 1f);
                t.apply();
            } catch (Throwable e) {
                log(d, "end state: " + e);
            }
            try {
                Method f = findMethod(p.finish, "onTransitionFinished");
                f.invoke(p.finish, null, null);
            } catch (Throwable e) {
                log(d, "finish callback failed: " + e);
            }
            if (homeView != null) {
                if (p.opening) {
                    // The app covers the home screen now; put it back for later.
                    homeView.postDelayed(() -> resetHome(homeView, d), 250);
                } else {
                    resetHome(homeView, d);
                }
            }
        };

        try {
            SurfaceControl.Transaction st = p.startT;
            st.setLayer(p.app, 100_000);
            frame(st, p, 0f, m, faces, homeView, d, w, h, icon, px, py);
            st.apply();
        } catch (Throwable e) {
            log(d, "start failed: " + e);
            try {
                p.startT.apply();
            } catch (Throwable ignored) {
            }
            finish.run();
            return;
        }

        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        long ms = StyleMath.durationMs(p.style, p.cfg.speed);
        a.setDuration(p.opening ? ms : ms * 9 / 10);     // closing a touch quicker, as One UI does
        a.setInterpolator(turns ? TURN_EASE : p.opening ? OPEN_EASE : CLOSE_EASE);
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            float t = p.opening ? f : 1f - f;
            try {
                SurfaceControl.Transaction tx = new SurfaceControl.Transaction();
                frame(tx, p, t, m, faces, homeView, d, w, h, icon, px, py);
                tx.apply();
            } catch (Throwable e) {
                log(d, "frame failed: " + e);
                v.cancel();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finish.run();
            }
        });
        a.start();
        // Never leave the system waiting, whatever happens to the animator.
        MAIN.postDelayed(finish, a.getDuration() + 1500);
    }

    /** Puts everything at progress t (0 = home, 1 = app). */
    private static void frame(SurfaceControl.Transaction tx, Plan p, float t, Matrix m, StyleMath.Faces faces,
                              View homeView, DepthAnimator d, float w, float h, RectF icon, float px, float py) {
        if (!p.app.isValid()) return;
        switch (p.style) {
            case StyleMath.GENIE: {
                float alpha = StyleMath.genie(m, w, h, icon, t);
                Surf.matrix(tx, p.app, m, px, py);
                tx.setAlpha(p.app, alpha);
                float scale = Math.max(0.05f, Math.min(m.mapRadius(1f), 1f));
                Surf.corner(tx, p.app, StyleMath.cornerPx(icon, t) / scale);
                break;
            }
            case StyleMath.CIRCLE: {
                float r = StyleMath.circleRadius(w, h, icon, t);
                Surf.matrix(tx, p.app, new Matrix(), px, py);
                float cx = icon.centerX(), cy = icon.centerY();
                Surf.crop(tx, p.app, new Rect(Math.round(cx - r), Math.round(cy - r),
                        Math.round(cx + r), Math.round(cy + r)));
                Surf.corner(tx, p.app, r);
                tx.setAlpha(p.app, StyleMath.circleAlpha(t));
                break;
            }
            case StyleMath.FLIP:
            case StyleMath.CUBE: {
                StyleMath.faces(p.style, w, h, t, faces);
                if (faces.appShown) {
                    StyleMath.rectMatrix(m, w, h, faces.app);
                    Surf.matrix(tx, p.app, m, px, py);
                    tx.setAlpha(p.app, 1f);
                } else {
                    tx.setAlpha(p.app, 0f);
                }
                if (homeView != null) {
                    if (faces.homeShown) {
                        // The home view may be a different size from the app window: scale over.
                        float hw = homeView.getWidth(), hh = homeView.getHeight();
                        Matrix hm = new Matrix();
                        if (hw > 0 && hh > 0 && (hw != w || hh != h)) {
                            hm.setScale(w / hw, h / hh);
                            hm.postConcat(faces.home);
                            hm.postScale(hw / w, hh / h);
                        } else {
                            hm.set(faces.home);
                        }
                        homeView.setAnimationMatrix(hm);
                        homeView.setAlpha(1f);
                    } else {
                        homeView.setAlpha(0f);
                    }
                }
                if (d != null && p.cfg.wallpaperBlur) {
                    float k = (float) Math.sin(Math.PI * t);
                    d.wallpaperBlur(Math.round(k * p.cfg.blurDp() * 1.2f * d.density()));
                }
                break;
            }
            default:
                break;
        }
    }

    private static void resetHome(View homeView, DepthAnimator d) {
        homeView.setAnimationMatrix(null);
        homeView.setAlpha(1f);
        if (d != null) d.wallpaperBlur(0);
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static String taskPackage(Object task) {
        if (task == null) return null;
        for (String f : new String[]{"topActivity", "baseActivity", "realActivity"}) {
            Object c = field(task, f);
            if (c instanceof android.content.ComponentName) return ((android.content.ComponentName) c).getPackageName();
        }
        Object i = field(task, "baseIntent");
        if (i instanceof android.content.Intent && ((android.content.Intent) i).getComponent() != null) {
            return ((android.content.Intent) i).getComponent().getPackageName();
        }
        return null;
    }

    private static boolean isHome(Object task, String pkg) {
        if (task == null) return false;
        Object type = field(task, "topActivityType");
        if (type == null) {
            try {
                type = XposedHelpers.callMethod(task, "getActivityType");
            } catch (Throwable ignored) {
            }
        }
        if (type instanceof Integer && (Integer) type == ACTIVITY_TYPE_HOME) return true;
        return MainHook.LAUNCHER_PKG.equals(pkg);
    }

    private static int taskId(Object task) {
        Object id = task != null ? field(task, "taskId") : null;
        return id instanceof Integer ? (Integer) id : -1;
    }

    private static Point rootOffset(Object info) {
        try {
            Object root = XposedHelpers.callMethod(info, "getRoot", 0);
            Object off = XposedHelpers.callMethod(root, "getOffset");
            if (off instanceof Point) return (Point) off;
        } catch (Throwable ignored) {
        }
        try {
            Object off = XposedHelpers.callMethod(info, "getRootOffset");
            if (off instanceof Point) return (Point) off;
        } catch (Throwable ignored) {
        }
        return new Point();
    }

    private static Object field(Object o, String name) {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static boolean hasMethod(Object o, String name) {
        return findMethod(o, name) != null;
    }

    private static Method findMethod(Object o, String name) {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name)) {
                    m.setAccessible(true);
                    return m;
                }
            }
            for (Class<?> i : k.getInterfaces()) {
                for (Method m : i.getMethods()) if (m.getName().equals(name)) return m;
            }
        }
        return null;
    }

    /** Goes to the module's debug log when that's on; always to the Xposed log. Any thread. */
    private static void debug(String s) {
        if (!DepthAnimator.config.debug) {
            XposedBridge.log(MainHook.TAG + s);
            return;
        }
        MAIN.post(() -> {
            DepthAnimator d = DepthAnimator.any();
            if (d != null) d.logPublic(s);
            else XposedBridge.log(MainHook.TAG + s);
        });
    }

    private static void log(DepthAnimator d, String s) {
        if (d != null) d.logPublic(s);
        else XposedBridge.log(MainHook.TAG + s);
    }

    /** Hidden SurfaceControl.Transaction calls, by reflection; each falls back quietly. */
    static final class Surf {
        private static Method setMatrix, setCorner;
        private static boolean matrixFailed, cornerFailed;

        static void matrix(SurfaceControl.Transaction t, SurfaceControl sc, Matrix m, float px, float py) {
            Matrix full = new Matrix(m);
            full.postTranslate(px, py);
            if (!matrixFailed) {
                try {
                    if (setMatrix == null) {
                        setMatrix = SurfaceControl.Transaction.class.getMethod("setMatrix",
                                SurfaceControl.class, Matrix.class, float[].class);
                    }
                    setMatrix.invoke(t, sc, full, new float[9]);
                    return;
                } catch (Throwable e) {
                    matrixFailed = true;
                    XposedBridge.log(MainHook.TAG + "setMatrix unavailable: " + e);
                }
            }
            float[] v = new float[9];
            full.getValues(v);
            t.setScale(sc, v[Matrix.MSCALE_X], v[Matrix.MSCALE_Y]);
            t.setPosition(sc, v[Matrix.MTRANS_X], v[Matrix.MTRANS_Y]);
        }

        static void corner(SurfaceControl.Transaction t, SurfaceControl sc, float r) {
            if (cornerFailed) return;
            try {
                if (setCorner == null) {
                    setCorner = SurfaceControl.Transaction.class.getMethod("setCornerRadius",
                            SurfaceControl.class, float.class);
                }
                setCorner.invoke(t, sc, r);
            } catch (Throwable e) {
                cornerFailed = true;
                XposedBridge.log(MainHook.TAG + "setCornerRadius unavailable: " + e);
            }
        }

        static void crop(SurfaceControl.Transaction t, SurfaceControl sc, Rect r) {
            t.setCrop(sc, r);
        }
    }
}
