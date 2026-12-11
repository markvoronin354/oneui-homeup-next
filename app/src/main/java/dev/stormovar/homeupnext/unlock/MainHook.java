package dev.stormovar.homeupnext.unlock;

import android.app.Activity;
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
 * We hook the generic android.app.Activity lifecycle methods (inside the launcher
 * process only) instead of One UI Home's own classes, because Samsung's class names
 * change between versions. The home activity is recognised by its HOME intent category.
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "IosUnlock: ";
    static final String LAUNCHER_PKG = "com.sec.android.app.launcher";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        XposedBridge.log(TAG + "handleLoadPackage pkg=" + lpparam.packageName
                + " process=" + lpparam.processName);
        if ("android".equals(lpparam.packageName)) {
            hookSystemServer(lpparam.classLoader);
            return;
        }
        if (!LAUNCHER_PKG.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && !lpparam.processName.startsWith(LAUNCHER_PKG)) return;
        if (lpparam.processName != null && lpparam.processName.contains(":")) return; // side processes

        XposedBridge.log(TAG + "loaded into " + lpparam.processName);

        XposedHelpers.findAndHookMethod(Activity.class, "onCreate", Bundle.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                boolean home = isHomeActivity(a);
                XposedBridge.log(TAG + "activity created: " + a.getClass().getName() + " home=" + home);
                if (home) UnlockAnimator.loadConfig(a);
                if (UnlockAnimator.debug()) {
                    try {
                        android.widget.Toast.makeText(a, "iOS Unlock: module loaded, "
                                + a.getClass().getSimpleName() + (home ? " (home)" : " (not home)"),
                                android.widget.Toast.LENGTH_LONG).show();
                    } catch (Throwable ignored) {
                    }
                }
                if (home) UnlockAnimator.attach(a);
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                UnlockAnimator u = UnlockAnimator.get((Activity) param.thisObject);
                if (u != null) u.onResumed();
            }
        });

        // Activity.onPause itself never fires for One UI Home's activity (likely inlined), so hook
        // the framework call that drives every pause. "before" = while the window can still draw.
        XposedHelpers.findAndHookMethod(android.app.Instrumentation.class, "callActivityOnPause",
                Activity.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                UnlockAnimator u = UnlockAnimator.get((Activity) param.args[0]);
                if (u != null) u.onPaused();
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onWindowFocusChanged", boolean.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                UnlockAnimator u = UnlockAnimator.get((Activity) param.thisObject);
                if (u != null) u.onFocusChanged((Boolean) param.args[0]);
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onDestroy", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                UnlockAnimator.detach((Activity) param.thisObject);
            }
        });
    }

    /**
     * system_server: at unlock the window manager covers One UI Home with a "snapshot starting
     * window", a screenshot taken when the screen went off, until the launcher draws. That
     * screenshot still has every icon at full opacity, which is the brief flash before the
     * icons fade in. Skip the starting window for the launcher only; its own first frame is
     * already the animation's start state.
     */
    private static void hookSystemServer(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("com.android.server.wm.ActivityRecord", cl,
                    "addStartingWindow", String.class, int.class,
                    "com.android.server.wm.ActivityRecord", boolean.class, boolean.class,
                    boolean.class, boolean.class, boolean.class, boolean.class, boolean.class,
                    new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (LAUNCHER_PKG.equals(param.args[0])) param.setResult(false);
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedBridge.log(TAG + "system_server: launcher starting window suppressed");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "system_server hook failed: " + t);
        }
    }

    private static boolean isHomeActivity(Activity a) {
        Intent i = a.getIntent();
        if (i != null && i.hasCategory(Intent.CATEGORY_HOME)) return true;
        // Ask the system which activity handles HOME and compare.
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setPackage(LAUNCHER_PKG);
            android.content.pm.ResolveInfo ri = a.getPackageManager().resolveActivity(home, 0);
            if (ri != null && ri.activityInfo != null) {
                String target = ri.activityInfo.targetActivity != null
                        ? ri.activityInfo.targetActivity : ri.activityInfo.name;
                if (a.getClass().getName().equals(target)
                        || a.getClass().getName().equals(ri.activityInfo.name)) return true;
            }
        } catch (Throwable ignored) {
        }
        // GUESS: One UI Home's main activity class. Used as a fallback when the
        // activity was started without the HOME category (e.g. after a crash restart).
        String n = a.getClass().getName();
        return n.endsWith(".LauncherActivity") || n.endsWith(".Launcher");
    }
}
