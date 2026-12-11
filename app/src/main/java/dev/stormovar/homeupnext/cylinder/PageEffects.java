package dev.stormovar.homeupnext.cylinder;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;
import dev.stormovar.homeupnext.cylinder.engine.Cylinder;
import dev.stormovar.homeupnext.cylinder.engine.PageContext;

/**
 * Cylinder for One UI Home. Every frame (a pre-draw listener on the home window, no One UI Home
 * class is hooked) it finds the paged containers (home screen pages = *CellLayout views side by
 * side), works out how far each visible page is from the middle of the screen, and hands the page
 * and its icons to the Lua effects. When the pages come to rest everything is put back.
 */
final class PageEffects implements ViewTreeObserver.OnPreDrawListener {

    static volatile Config config = new Config();
    private static Cylinder engine;
    private static String engineKey;

    private static final WeakHashMap<Activity, PageEffects> INSTANCES = new WeakHashMap<>();

    /** A home screen page. Hotseat (dock) and folder grids are not pages. */
    static final Pattern PAGE = Pattern.compile(".*CellLayout");
    static final Pattern NOT_PAGE = Pattern.compile(".*(Hotseat|Folder|Stack|Hidden).*");

    static void attach(Activity a) {
        if (INSTANCES.containsKey(a)) return;
        PageEffects p = new PageEffects(a);
        INSTANCES.put(a, p);
        p.loadConfig();
        a.getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(p);
        p.log("hooked " + a.getClass().getName() + ", effects: " + String.join(", ", config.effects));
    }

    static PageEffects get(Activity a) {
        return a == null ? null : INSTANCES.get(a);
    }

    static void detach(Activity a) {
        PageEffects p = INSTANCES.remove(a);
        if (p == null) return;
        p.restoreAll();
        try {
            a.getWindow().getDecorView().getViewTreeObserver().removeOnPreDrawListener(p);
        } catch (Throwable ignored) {
        }
    }

    private final Activity activity;
    private final float density;
    private final List<Scroller> scrollers = new ArrayList<>();
    private long lastSearch;
    private boolean dumped, failedOnce;
    private String lastFound = "";

    private PageEffects(Activity a) {
        activity = a;
        density = a.getResources().getDisplayMetrics().density;
    }

    // ---- lifecycle --------------------------------------------------------------------------------

    void onResume() {
        loadConfig();
    }

    void onPause() {
        restoreAll();
    }

    void restoreAll() {
        for (Scroller s : scrollers) s.end();
    }

    // ---- per frame ------------------------------------------------------------------------------

    @Override
    public boolean onPreDraw() {
        try {
            frame();
        } catch (Throwable t) {
            if (!failedOnce) {
                failedOnce = true;
                log("frame failed: " + android.util.Log.getStackTraceString(t));
            }
            restoreAll();
        }
        return true;
    }

    private void frame() {
        Config c = config;
        Cylinder e = engine;
        if (!c.enabled || e == null || e.count() == 0) {
            restoreAll();
            return;
        }
        boolean stale = scrollers.isEmpty();
        for (Scroller s : scrollers) if (s.container() == null) stale = true;
        long now = android.os.SystemClock.uptimeMillis();
        if (stale && now - lastSearch > 1000) {
            lastSearch = now;
            restoreAll();
            search();
        }
        View decor = activity.getWindow().getDecorView();
        e.setScreen(decor.getWidth(), decor.getHeight(), density);
        for (Scroller s : scrollers) {
            if (!s.home && !c.appsScreen) {
                s.end();
                continue;
            }
            s.frame(e, decor.getWidth(), decor.getHeight());
        }
    }

    // ---- finding the pages -----------------------------------------------------------------------

    private void search() {
        View decor = activity.getWindow().getDecorView();
        List<View> cells = new ArrayList<>();
        findCells(decor, cells, decor.getWidth());
        Map<ViewGroup, Boolean> containers = new IdentityHashMap<>();
        for (View cell : cells) {
            // Walk up until a parent holds two or more children that contain a page.
            View child = cell;
            while (child.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) child.getParent();
                if (countPageChildren(parent, cells) >= 2) {
                    containers.put(parent, true);
                    break;
                }
                child = parent;
                if (child == decor) break;
            }
        }
        List<Scroller> fresh = new ArrayList<>();
        StringBuilder found = new StringBuilder();
        for (ViewGroup g : containers.keySet()) {
            boolean home = g.getClass().getName().contains("Workspace");
            for (View cell : cells) if (cell.getClass().getName().contains("Workspace") && isAncestor(g, cell)) home = true;
            fresh.add(new Scroller(g, home, cells));
            found.append(found.length() > 0 ? "; " : "").append(g.getClass().getName())
                    .append(home ? " (home)" : " (other)").append(", ").append(g.getChildCount()).append(" children");
        }
        // No container named Workspace: treat the biggest one as the home screen.
        boolean anyHome = false;
        for (Scroller s : fresh) anyHome |= s.home;
        if (!anyHome && !fresh.isEmpty()) {
            Scroller best = fresh.get(0);
            for (Scroller s : fresh) if (s.pageCount() > best.pageCount()) best = s;
            best.home = true;
        }
        scrollers.clear();
        scrollers.addAll(fresh);
        String f = found.length() == 0 ? "none (cells: " + cells.size() + ")" : found.toString();
        if (!f.equals(lastFound)) {
            lastFound = f;
            log("paged containers: " + f);
        }
        if (fresh.isEmpty() && config.debug && !dumped) {
            dumped = true;
            writeDump(decor);
        }
    }

    private static boolean isAncestor(View a, View v) {
        while (v != null) {
            if (v == a) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    private static void findCells(View v, List<View> out, int screenW) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        String n = g.getClass().getSimpleName();
        if (PAGE.matcher(n).matches() && !NOT_PAGE.matcher(n).matches() && g.getWidth() >= screenW * 0.5f) {
            out.add(g);
            return;
        }
        for (int i = 0; i < g.getChildCount(); i++) findCells(g.getChildAt(i), out, screenW);
    }

    private static int countPageChildren(ViewGroup parent, List<View> cells) {
        int n = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            for (View cell : cells) {
                if (isAncestor(c, cell)) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    /**
     * The icons of a page: the children of its icon holder, the page-sized view with the most
     * visible children. On One UI 9.5 every icon is wrapped in its own small IconContainer, so the
     * holder's children are those wrappers (moving the wrapper moves the icon with its badge).
     */
    static List<View> icons(View page) {
        ViewGroup holder = iconHolder(page);
        List<View> out = new ArrayList<>();
        if (holder == null) return out;
        for (int i = 0; i < holder.getChildCount(); i++) {
            View c = holder.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
            // Page-sized children are backgrounds / drop outlines, not icons.
            if (holder.getChildCount() > 1 && c.getWidth() >= page.getWidth() * 0.9f
                    && c.getHeight() >= page.getHeight() * 0.6f) continue;
            out.add(c);
        }
        return out;
    }

    static ViewGroup iconHolder(View page) {
        if (!(page instanceof ViewGroup)) return null;
        ViewGroup[] best = {(ViewGroup) page};
        int[] bestCount = {-1};
        findHolder((ViewGroup) page, page.getWidth() * 0.6f, 0, best, bestCount);
        return best[0];
    }

    private static void findHolder(ViewGroup g, float minW, int depth, ViewGroup[] best, int[] bestCount) {
        if (g.getWidth() < minW || depth > 6) return;
        int n = 0;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE && c.getWidth() > 0) n++;
        }
        // Ties go to the deeper view: a wrapper with one full-size child is not the holder.
        if (n >= bestCount[0]) {
            best[0] = g;
            bestCount[0] = n;
        }
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof ViewGroup && c.getVisibility() == View.VISIBLE) {
                findHolder((ViewGroup) c, minW, depth + 1, best, bestCount);
            }
        }
    }

    // ---- one paged container --------------------------------------------------------------------

    private final class Scroller {
        private final WeakReference<ViewGroup> ref;
        boolean home;
        private final Map<View, PageContext> contexts = new HashMap<>();
        private final Map<View, Integer> iconCounts = new HashMap<>();
        private final Map<ViewGroup, boolean[]> clips = new IdentityHashMap<>();
        private final Map<View, Integer> layers = new IdentityHashMap<>();
        private boolean active;
        private int seed;
        private int lastChildCount = -1;
        private final List<View> cells;

        Scroller(ViewGroup g, boolean home, List<View> cells) {
            ref = new WeakReference<>(g);
            this.home = home;
            this.cells = new ArrayList<>(cells);
        }

        ViewGroup container() {
            ViewGroup g = ref.get();
            return g != null && g.isAttachedToWindow() ? g : null;
        }

        int pageCount() {
            ViewGroup g = ref.get();
            return g == null ? 0 : g.getChildCount();
        }

        private List<View> pages(ViewGroup g) {
            List<View> out = new ArrayList<>();
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() != View.VISIBLE || c.getWidth() <= 0) continue;
                String n = c.getClass().getSimpleName();
                if (PAGE.matcher(n).matches() && !NOT_PAGE.matcher(n).matches()) {
                    out.add(c);
                    continue;
                }
                // A wrapper around a page (seen in some launchers).
                for (View cell : cells) {
                    if (isAncestor(c, cell)) {
                        out.add(c);
                        break;
                    }
                }
            }
            return out;
        }

        void frame(Cylinder engine, int screenW, int screenH) {
            ViewGroup g = container();
            if (g == null || !g.isShown() || g.getAlpha() < 0.01f) {
                end();
                return;
            }
            if (g.getChildCount() != lastChildCount) {
                lastChildCount = g.getChildCount();
                end();
            }
            List<View> pages = pages(g);
            if (pages.size() < 2) {
                end();
                return;
            }
            float pageW = pages.get(0).getWidth();
            // Distance between neighbouring pages: page width plus One UI's page gap.
            float stride = Float.MAX_VALUE;
            for (int i = 1; i < pages.size(); i++) {
                float d = Math.abs(pages.get(i).getLeft() - pages.get(i - 1).getLeft());
                if (d > pageW * 0.5f) stride = Math.min(stride, d);
            }
            if (stride == Float.MAX_VALUE) stride = pageW;
            float vc = g.getPaddingLeft() + (g.getWidth() - g.getPaddingLeft() - g.getPaddingRight()) / 2f;
            int n = pages.size();
            float[] real = new float[n], norm = new float[n];
            boolean moving = false;
            for (int i = 0; i < n; i++) {
                View p = pages.get(i);
                float center = p.getLeft() + p.getTranslationX() + p.getWidth() / 2f - g.getScrollX();
                real[i] = vc - center;
                norm[i] = real[i] * pageW / stride;
                float a = Math.abs(norm[i]);
                if (a > 1f && a < pageW - 1f) moving = true;
            }
            if (!moving) {
                end();
                return;
            }
            if (!active) {
                // Settings can change while One UI Home stays in front (it isn't always resumed
                // again after the app), so look again at the start of each swipe. Cheap: one
                // provider call, and the scripts only reload when the chosen effects changed.
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastConfigLoad > 1500) loadConfig();
                active = true;
                seed = (int) (Math.random() * Integer.MAX_VALUE);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < n; i++) if (Math.abs(norm[i]) < pageW) sb.append(' ').append(Math.round(norm[i]));
                log("swipe on " + g.getClass().getSimpleName() + ": " + n + " pages, width " + Math.round(pageW)
                        + ", stride " + Math.round(stride) + ", scrollX " + g.getScrollX() + ", offsets" + sb);
                if (config.debug) {
                    int best = 0;
                    for (int i = 1; i < n; i++) if (Math.abs(norm[i]) < Math.abs(norm[best])) best = i;
                    log(describe(pages.get(best)));
                }
            }
            keepUnclipped();
            frameNs = 0;
            for (int i = 0; i < n; i++) {
                View p = pages.get(i);
                if (Math.abs(norm[i]) >= pageW) {
                    PageContext old = contexts.remove(p);
                    if (old != null) old.restore();
                    continue;
                }
                PageContext ctx = context(p);
                ctx.setShiftPx(real[i] - norm[i]);
                long t0 = System.nanoTime();
                ctx.begin();
                boolean ok = engine.manipulate(ctx, norm[i], screenW, screenH, seed);
                ctx.finish();
                long dt = System.nanoTime() - t0;
                frameNs += dt;
                if (!ok) {
                    end();
                    return;
                }
            }
            countFrame();
        }

        /** Page, icon container, icon classes, grid and first icons, in dp, for the debug log. */
        private String describe(View page) {
            StringBuilder sb = new StringBuilder("page " + page.getClass().getSimpleName());
            sb.append(String.format(java.util.Locale.US, " %.0fx%.0f dp, layer %d",
                    page.getWidth() / density, page.getHeight() / density, page.getLayerType()));
            List<View> ic = icons(page);
            ViewGroup holder = iconHolder(page);
            if (holder != null) {
                sb.append(", icons in ").append(holder.getClass().getSimpleName())
                        .append(String.format(java.util.Locale.US, " %.0fx%.0f dp", holder.getWidth() / density, holder.getHeight() / density))
                        .append(" (").append(holder.getChildCount()).append(" children, layer ").append(holder.getLayerType())
                        .append(", clip ").append(holder.getClipChildren()).append(')');
                // Path from the page down to the holder.
                StringBuilder path = new StringBuilder();
                View v = holder;
                while (v != null && v != page) {
                    path.insert(0, " > " + v.getClass().getSimpleName());
                    v = v.getParent() instanceof View ? (View) v.getParent() : null;
                }
                sb.append(", path ").append(page.getClass().getSimpleName()).append(path);
            }
            java.util.Map<String, Integer> classes = new java.util.TreeMap<>();
            for (View v : ic) classes.merge(v.getClass().getSimpleName(), 1, Integer::sum);
            PageContext ctx = context(page);
            sb.append(", ").append(ic.size()).append(" icons ").append(classes)
                    .append(", grid ").append(ctx.columnsForLog()).append('x').append(ctx.rowsForLog());
            for (int i = 0; i < Math.min(3, ic.size()); i++) {
                ViewNode nd = new ViewNode(ic.get(i), page);
                sb.append(String.format(java.util.Locale.US, " | icon%d %.0f,%.0f %.0fx%.0f a=%.2f", i + 1,
                        nd.left() / density, nd.top() / density, nd.width() / density, nd.height() / density, nd.alpha()));
            }
            return sb.toString();
        }

        private long frameNs, totalNs, maxNs;
        private int frames;

        private void countFrame() {
            frames++;
            totalNs += frameNs;
            maxNs = Math.max(maxNs, frameNs);
        }

        /** One UI Home may turn clipping or hardware layers back on mid-swipe; keep them off. */
        private void keepUnclipped() {
            for (ViewGroup v : clips.keySet()) {
                if (v.getClipChildren()) v.setClipChildren(false);
                if (v.getClipToPadding()) v.setClipToPadding(false);
                if (v.getLayerType() == View.LAYER_TYPE_HARDWARE) {
                    if (!layers.containsKey(v)) layers.put(v, View.LAYER_TYPE_HARDWARE);
                    v.setLayerType(View.LAYER_TYPE_NONE, null);
                    relayered++;
                }
            }
        }

        private int relayered;

        private PageContext context(View page) {
            List<View> icons = icons(page);
            PageContext ctx = contexts.get(page);
            Integer count = iconCounts.get(page);
            if (ctx != null && count != null && count == icons.size()) return ctx;
            if (ctx != null) ctx.restore();
            unclip(page);
            List<ViewNode> nodes = new ArrayList<>();
            for (View v : icons) nodes.add(new ViewNode(v, page));
            int cols = 0, rows = 0;
            View cell = page;
            if (!PAGE.matcher(page.getClass().getSimpleName()).matches()) {
                for (View c : cells) if (isAncestor(page, c)) cell = c;
            }
            try {
                cols = (Integer) de.robv.android.xposed.XposedHelpers.callMethod(cell, "getCountX");
                rows = (Integer) de.robv.android.xposed.XposedHelpers.callMethod(cell, "getCountY");
            } catch (Throwable ignored) {
            }
            ctx = new PageContext(new ViewNode(page, page), nodes, density, cols, rows);
            contexts.put(page, ctx);
            iconCounts.put(page, icons.size());
            return ctx;
        }

        /** Icons may leave their page: no clipping, and no hardware layer that would cut them off. */
        private void unclip(View page) {
            if (!(page instanceof ViewGroup)) return;
            // Everything from the page down to the icon holder.
            List<ViewGroup> chain = new ArrayList<>();
            View h = iconHolder(page);
            while (h instanceof ViewGroup) {
                chain.add((ViewGroup) h);
                if (h == page) break;
                h = h.getParent() instanceof View ? (View) h.getParent() : null;
            }
            if (!chain.contains(page)) chain.add((ViewGroup) page);
            for (ViewGroup v : chain) {
                if (!clips.containsKey(v)) {
                    clips.put(v, new boolean[]{v.getClipChildren(), v.getClipToPadding()});
                    v.setClipChildren(false);
                    v.setClipToPadding(false);
                }
                if (v.getLayerType() == View.LAYER_TYPE_HARDWARE && !layers.containsKey(v)) {
                    layers.put(v, v.getLayerType());
                    v.setLayerType(View.LAYER_TYPE_NONE, null);
                }
            }
        }

        void end() {
            if (!active && contexts.isEmpty() && clips.isEmpty()) return;
            if (active && frames > 0) {
                log(String.format(java.util.Locale.US, "swipe done: %d frames, effects took %.2f ms/frame avg, %.2f ms max%s",
                        frames, totalNs / 1e6 / frames, maxNs / 1e6,
                        relayered > 0 ? ", hardware layer turned off " + relayered + "x" : ""));
            }
            frames = 0;
            totalNs = maxNs = 0;
            relayered = 0;
            active = false;
            for (PageContext c : contexts.values()) c.restore();
            contexts.clear();
            iconCounts.clear();
            for (Map.Entry<ViewGroup, boolean[]> e : clips.entrySet()) {
                e.getKey().setClipChildren(e.getValue()[0]);
                e.getKey().setClipToPadding(e.getValue()[1]);
            }
            clips.clear();
            for (Map.Entry<View, Integer> e : layers.entrySet()) e.getKey().setLayerType(e.getValue(), null);
            layers.clear();
        }
    }

    // ---- settings / scripts -----------------------------------------------------------------------

    private long lastConfigLoad;

    void loadConfig() {
        lastConfigLoad = android.os.SystemClock.uptimeMillis();
        try {
            Bundle b = activity.getContentResolver().call(SettingsProvider.URI, "get", null, null);
            if (b != null) config = Config.from(b);
        } catch (Throwable t) {
            log("could not read settings: " + t);
        }
        Config c = config;
        String key = c.engineKey();
        if (key.equals(engineKey) && engine != null) return;
        restoreAll();
        final Map<String, String> files = new HashMap<>();
        Cylinder e = new Cylinder(path -> {
            if (files.containsKey(path)) return files.get(path);
            String s = null;
            try {
                Bundle r = activity.getContentResolver().call(SettingsProvider.URI, "file", path, null);
                if (r != null) s = r.getString("text");
            } catch (Throwable t) {
                log("could not read " + path + ": " + t);
            }
            files.put(path, s);
            return s;
        }, new Cylinder.Listener() {
            @Override
            public void onScriptError(String script, String message) {
                log("effect failed: " + script + ": " + message);
                sendToApp("error", script + "\t" + message);
            }

            @Override
            public void onPrint(String text, boolean popup) {
                XposedBridge.log(MainHook.TAG + "lua: " + text);
                if (popup) toastAlways(text);
            }
        });
        long t0 = android.os.SystemClock.uptimeMillis();
        e.load(c.effects, c.random);
        engine = e;
        engineKey = key;
        log("loaded " + e.count() + "/" + c.effects.size() + " effects in "
                + (android.os.SystemClock.uptimeMillis() - t0) + " ms" + (c.random ? " (random)" : ""));
    }

    // ---- debug ----------------------------------------------------------------------------------

    void log(String s) {
        XposedBridge.log(MainHook.TAG + s);
        if (config.debug) {
            toast(s);
            sendToApp("log", new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                    .format(new java.util.Date()) + " " + s);
        }
    }

    private void sendToApp(String method, String text) {
        try {
            activity.getContentResolver().call(SettingsProvider.URI, method, text, null);
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + "debug " + method + " not saved: " + t);
        }
    }

    private void toast(String s) {
        if (!config.debug) return;
        toastAlways(s);
    }

    private void toastAlways(String s) {
        try {
            activity.runOnUiThread(() -> Toast.makeText(activity.getApplicationContext(),
                    "Cylinder: " + s, Toast.LENGTH_SHORT).show());
        } catch (Throwable ignored) {
        }
    }

    private void writeDump(View decor) {
        try {
            StringBuilder sb = new StringBuilder();
            dumpTree(decor, 0, sb);
            sendToApp("dump", sb.toString());
            log("no pages found: view tree saved for the debug log");
        } catch (Throwable t) {
            log("dump failed: " + t);
        }
    }

    private static void dumpTree(View v, int depth, StringBuilder out) {
        if (depth > 30 || out.length() > 250_000) return;
        for (int i = 0; i < depth; i++) out.append("  ");
        out.append(v.getClass().getName());
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        out.append(' ').append(v.getWidth()).append('x').append(v.getHeight())
                .append(" @").append(loc[0]).append(',').append(loc[1])
                .append(" vis=").append(v.getVisibility() == View.VISIBLE ? "V" : v.getVisibility() == View.INVISIBLE ? "I" : "G")
                .append(" tx=").append(v.getTranslationX()).append(" sx=").append(v.getScrollX());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            out.append(" [").append(g.getChildCount()).append(" children]\n");
            if (v.getVisibility() == View.GONE) return;
            for (int i = 0; i < g.getChildCount(); i++) dumpTree(g.getChildAt(i), depth + 1, out);
        } else {
            out.append('\n');
        }
    }
}
