package dev.stormovar.homeupnext.appopen;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point. Runs inside One UI Home (com.sec.android.app.launcher).
 *
 * Only generic framework methods are hooked (Activity / Instrumentation), never One UI Home's
 * own classes, so the module survives launcher updates. The home activity is recognised by its
 * HOME intent category. Same approach as the unlock animation module, which is known to work
 * on One UI 9.5.
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "AppOpenAnim: ";
    static final String LAUNCHER_PKG = "com.sec.android.app.launcher";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER_PKG.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && lpparam.processName.contains(":")) return; // side processes
        XposedBridge.log(TAG + "loaded into " + lpparam.processName);
        StyleTransitions.install();   // Genie, Circular reveal, Card flip, Cube turn

        XposedHelpers.findAndHookMethod(Activity.class, "onCreate", Bundle.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                if (!isHomeActivity(a)) return;
                DepthAnimator.attach(a);
            }
        });

        // Opening an app from an icon: start the depth effect right away, together with
        // One UI's own window-from-icon motion.
        XposedHelpers.findAndHookMethod(Activity.class, "startActivityForResult",
                Intent.class, int.class, Bundle.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                DepthAnimator d = DepthAnimator.get((Activity) param.thisObject);
                if (d == null) return;
                Intent i = (Intent) param.args[0];
                if (i == null) return;
                d.event("start " + short_(i) + " src=" + i.getSourceBounds());
                if (opensOwnScreen(i)) {
                    d.markOwnScreenLaunch();
                    return;
                }
                d.onAppLaunch("startActivity", i.getSourceBounds());
            }
        });

        // Every activity start in the launcher process goes through Instrumentation.execStartActivity,
        // whatever helper One UI Home uses on top. Overloads differ, so pick args by type.
        XposedBridge.hookAllMethods(android.app.Instrumentation.class, "execStartActivity", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    Activity target = null;
                    Intent intent = null;
                    for (Object o : param.args) {
                        if (o instanceof Activity && target == null) target = (Activity) o;
                        if (o instanceof Intent && intent == null) intent = (Intent) o;
                    }
                    DepthAnimator d = target != null ? DepthAnimator.get(target) : DepthAnimator.any();
                    if (d == null || intent == null) return;
                    d.event("exec " + short_(intent) + " src=" + intent.getSourceBounds());
                    if (opensOwnScreen(intent)) {
                        d.markOwnScreenLaunch();
                        return;
                    }
                    // Started while the home screen isn't in front (Recents, app switch): the
                    // home screen isn't visible, and the tapped icon is unknown. Leave it.
                    if (target == null && intent.getSourceBounds() == null && !d.homeFocused()) return;
                    d.onAppLaunch("execStartActivity", intent.getSourceBounds());
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "execStartActivity hook: " + t);
                }
            }
        });

        // Launchers often start apps through LauncherApps (work profile, shortcuts...).
        XposedBridge.hookAllMethods(android.content.pm.LauncherApps.class, "startMainActivity", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                launcherAppsStart("startMainActivity", param.args);
            }
        });
        XposedBridge.hookAllMethods(android.content.pm.LauncherApps.class, "startShortcut", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                launcherAppsStart("startShortcut", param.args);
            }
        });

        // Activity stop: the app is in front. Catches launches no other hook saw.
        XposedHelpers.findAndHookMethod(android.app.Instrumentation.class, "callActivityOnStop",
                Activity.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                DepthAnimator d = DepthAnimator.get((Activity) param.args[0]);
                if (d == null) return;
                d.event("stop");
                d.onPaused();
            }
        });

        // Last finger-down position: where the tapped icon is if the intent has no source bounds.
        XposedHelpers.findAndHookMethod(Activity.class, "dispatchTouchEvent",
                android.view.MotionEvent.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                android.view.MotionEvent e = (android.view.MotionEvent) param.args[0];
                if (e.getActionMasked() != android.view.MotionEvent.ACTION_DOWN) return;
                DepthAnimator d = DepthAnimator.get((Activity) param.thisObject);
                if (d != null) d.onTouchDown(e.getRawX(), e.getRawY());
            }
        });

        // Any other way the home screen goes behind an app (notification, recents, widget...).
        // Activity.onPause is not reached on One UI Home, so hook the framework call instead.
        XposedHelpers.findAndHookMethod(android.app.Instrumentation.class, "callActivityOnPause",
                Activity.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                DepthAnimator d = DepthAnimator.get((Activity) param.args[0]);
                if (d == null) return;
                d.event("pause");
                d.onPaused();
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DepthAnimator d = DepthAnimator.get((Activity) param.thisObject);
                if (d == null) return;
                d.event("resume");
                d.onResumed("onResume");
            }
        });

        // Safety net: if focus comes back while the home screen is still blurred, settle it.
        XposedHelpers.findAndHookMethod(Activity.class, "onWindowFocusChanged", boolean.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DepthAnimator d = DepthAnimator.get((Activity) param.thisObject);
                if (d != null && (Boolean) param.args[0]) d.onResumed("focus");
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onDestroy", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                DepthAnimator.detach((Activity) param.thisObject);
            }
        });
    }

    private static void launcherAppsStart(String what, Object[] args) {
        try {
            DepthAnimator d = DepthAnimator.any();
            if (d == null) return;
            android.graphics.Rect src = null;
            for (Object o : args) {
                if (o instanceof android.graphics.Rect) src = (android.graphics.Rect) o;
                if (o instanceof ComponentName && LAUNCHER_PKG.equals(((ComponentName) o).getPackageName())) {
                    d.markOwnScreenLaunch();
                    return;
                }
                if (o instanceof String && LAUNCHER_PKG.equals(o)) {   // startShortcut(packageName, ...)
                    d.markOwnScreenLaunch();
                    return;
                }
            }
            d.event("LauncherApps." + what + " src=" + src);
            d.onAppLaunch("LauncherApps." + what, src);
        } catch (Throwable t) {
            XposedBridge.log(TAG + what + " hook: " + t);
        }
    }

    private static String short_(Intent i) {
        ComponentName c = i.getComponent();
        return c != null ? c.getPackageName() : String.valueOf(i.getPackage());
    }

    /** Intents that stay inside One UI Home (its settings, folders...) get no depth effect. */
    private static boolean opensOwnScreen(Intent i) {
        ComponentName cn = i.getComponent();
        String pkg = cn != null ? cn.getPackageName() : i.getPackage();
        return LAUNCHER_PKG.equals(pkg);
    }

    private static boolean isHomeActivity(Activity a) {
        Intent i = a.getIntent();
        if (i != null && i.hasCategory(Intent.CATEGORY_HOME)) return true;
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setPackage(LAUNCHER_PKG);
            android.content.pm.ResolveInfo ri = a.getPackageManager().resolveActivity(home, 0);
            if (ri != null && ri.activityInfo != null) {
                String target = ri.activityInfo.targetActivity != null
                        ? ri.activityInfo.targetActivity : ri.activityInfo.name;
                String n = a.getClass().getName();
                if (n.equals(target) || n.equals(ri.activityInfo.name)) return true;
            }
        } catch (Throwable ignored) {
        }
        String n = a.getClass().getName();
        return n.endsWith(".LauncherActivity") || n.endsWith(".Launcher");
    }
}
