package dev.stormovar.homeupnext.gravitation;

import android.app.Activity;
import android.view.MotionEvent;

import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Entry point. Runs in One UI Home and attaches a controller to its home activity. */
public class MainHook implements IXposedHookLoadPackage {
    static final String TAG = "Gravitation: ";
    private static final WeakHashMap<Activity, GravityController> controllers = new WeakHashMap<>();

    static void log(String s) {
        XposedBridge.log(TAG + s);
    }

    private static boolean isHome(Activity a) {
        String n = a.getClass().getName();
        return n.startsWith("com.sec.android.app.launcher") && a.getClass().getSimpleName().contains("Launcher");
    }

    private static GravityController get(Activity a, boolean create) {
        GravityController c = controllers.get(a);
        if (c == null && create && isHome(a)) {
            c = new GravityController(a);
            controllers.put(a, c);
            log("attached to " + a.getClass().getName());
        }
        return c;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!Prefs.LAUNCHER.equals(lp.packageName) || !lp.processName.equals(lp.packageName)) return;
        log("loaded in " + lp.processName);

        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                GravityController c = get((Activity) p.thisObject, true);
                if (c != null) safe(c::onResume);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onPause", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                GravityController c = get((Activity) p.thisObject, false);
                if (c != null) safe(c::onPause);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onDestroy", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                GravityController c = controllers.remove((Activity) p.thisObject);
                if (c != null) safe(c::onPause);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onNewIntent", android.content.Intent.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                GravityController c = get((Activity) p.thisObject, false);
                if (c != null) safe(c::onHomePressed);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                GravityController c = get((Activity) p.thisObject, false);
                if (c == null) return;
                try {
                    if (c.onTouch((MotionEvent) p.args[0])) p.setResult(true);
                } catch (Throwable t) {
                    log("touch: " + t);
                }
            }
        });
    }

    static void safe(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            log(android.util.Log.getStackTraceString(t));
        }
    }
}
