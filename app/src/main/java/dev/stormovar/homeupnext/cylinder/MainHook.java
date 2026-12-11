package dev.stormovar.homeupnext.cylinder;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point. Runs inside One UI Home (com.sec.android.app.launcher). Only generic framework
 * methods are hooked (Activity / Instrumentation), never One UI Home's own classes, so the module
 * survives launcher updates. Same approach as the unlock and app-open modules.
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "Cylinder: ";
    static final String LAUNCHER_PKG = "com.sec.android.app.launcher";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER_PKG.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && lpparam.processName.contains(":")) return; // side processes
        XposedBridge.log(TAG + "loaded into " + lpparam.processName);

        XposedHelpers.findAndHookMethod(Activity.class, "onCreate", Bundle.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                if (isHomeActivity(a)) PageEffects.attach(a);
            }
        });

        // Coming back from the settings app (or anything else): pick up new settings.
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                PageEffects p = PageEffects.get((Activity) param.thisObject);
                if (p != null) p.onResume();
            }
        });

        // Activity.onPause is not reached on One UI Home (seen by the app-open module): use the
        // framework call. Leaving mid-swipe must not leave pages transformed.
        XposedHelpers.findAndHookMethod(android.app.Instrumentation.class, "callActivityOnPause",
                Activity.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                PageEffects p = PageEffects.get((Activity) param.args[0]);
                if (p != null) p.onPause();
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onDestroy", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                PageEffects.detach((Activity) param.thisObject);
            }
        });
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
