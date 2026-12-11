package dev.stormovar.homeupnext.cylinder.engine;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LoadState;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.Bit32Lib;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.PackageLib;
import org.luaj.vm2.lib.StringLib;
import org.luaj.vm2.lib.TableLib;
import org.luaj.vm2.lib.ThreeArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.JseBaseLib;
import org.luaj.vm2.lib.jse.JseMathLib;
import org.luaj.vm2.lib.jse.JseOsLib;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs Cylinder Reborn's Lua effects unchanged, with the same script API (see EXAMPLE.lua):
 * {@code page:rotate/translate/scale}, {@code view.alpha}, {@code view.layer.x/y/transform},
 * {@code page[i]}, {@code subviews(page)}, {@code icon.row/column}, {@code page.max_columns},
 * {@code PERSPECTIVE_DISTANCE}, {@code BASE_TRANSFORM}, {@code dofile} relative to the script.
 *
 * The Lua interpreter is LuaJ (pure Java, Lua 5.2). Cylinder Reborn uses Lua 5.5; none of the
 * bundled scripts need anything newer than 5.2 except two-argument {@code math.atan}, added here.
 */
public final class Cylinder {

    public interface FileSource {
        /** Contents of a file under the scripts folder, e.g. "rweichler/include/cube.lua", or null. */
        String read(String path);
    }

    public interface Listener {
        void onScriptError(String script, String message);

        void onPrint(String text, boolean popup);
    }

    private final Globals g;
    private final FileSource files;
    private final Listener listener;
    private final List<LuaValue> scripts = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final Map<String, String> cache = new HashMap<>();
    private boolean random;
    private double perspective = 1;

    private static final LuaTable META = new LuaTable();

    static {
        META.set("__index", new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue self, LuaValue key) {
                return index(handle(self), key);
            }
        });
        META.set("__newindex", new ThreeArgFunction() {
            @Override
            public LuaValue call(LuaValue self, LuaValue key, LuaValue value) {
                try {
                    newIndex(handle(self), key, value);
                } catch (NanSkip n) {
                    nanSeen = n.getMessage();
                }
                return NONE;
            }
        });
        META.set("__len", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue self) {
                Handle h = handle(self);
                if (h.layer) return valueOf(0);
                return valueOf(h.e == h.e.context.page ? h.e.context.icons.size() : 0);
            }
        });
    }

    /** A view, or its layer, as Lua userdata. */
    static final class Handle {
        final Entry e;
        final boolean layer;

        Handle(Entry e, boolean layer) {
            this.e = e;
            this.layer = layer;
        }
    }

    public Cylinder(FileSource files, Listener listener) {
        this.files = files;
        this.listener = listener;
        g = new Globals();
        g.load(new JseBaseLib());
        g.load(new PackageLib());
        g.load(new Bit32Lib());
        g.load(new TableLib());
        g.load(new StringLib());
        g.load(new JseMathLib());
        g.load(new JseOsLib());
        LoadState.install(g);
        LuaC.install(g);

        // Same sandbox as Cylinder Reborn: no io, no package/require, no dangerous os calls.
        LuaValue os = g.get("os");
        for (String n : new String[]{"exit", "setlocale", "remove", "tmpname", "rename", "execute", "getenv"}) {
            os.set(n, LuaValue.NIL);
        }
        g.set("io", LuaValue.NIL);
        g.set("package", LuaValue.NIL);
        g.set("require", LuaValue.NIL);
        g.set("luajava", LuaValue.NIL);
        g.set("loadfile", LuaValue.NIL);
        g.set("dofile", LuaValue.NIL);

        // Lua 5.3+: math.atan(y, x).
        LuaValue math = g.get("math");
        math.set("atan", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                double y = a.checkdouble(1);
                if (a.narg() >= 2 && a.arg(2).isnumber()) return valueOf(Math.atan2(y, a.checkdouble(2)));
                return valueOf(Math.atan(y));
            }
        });

        g.set("print", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                listener.onPrint(Cylinder.join(a, "\t"), false);
                return NONE;
            }
        });
        g.set("popup", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                listener.onPrint(Cylinder.join(a, "\n"), true);
                return NONE;
            }
        });
        g.set("subviews", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                LuaValue target = a.arg1();
                return varargsOf(SUBVIEWS_ITER, target, valueOf(0));
            }
        });
        // Lua 5.3+: ipairs respects __index, so ipairs(page) walks the icons.
        g.set("ipairs", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                return varargsOf(SUBVIEWS_ITER, a.checknotnil(1), valueOf(0));
            }
        });
        g.set("BASE_TRANSFORM", toTable(T3D.identity()));
        g.set("PERSPECTIVE_DISTANCE", LuaValue.valueOf(perspective));
    }

    private static final LuaValue SUBVIEWS_ITER = new VarArgFunction() {
        @Override
        public Varargs invoke(Varargs a) {
            LuaValue t = a.arg1();
            int i = a.checkint(2) + 1;
            LuaValue v = t.get(i);
            return v.isnil() ? NIL : varargsOf(valueOf(i), v);
        }
    };

    static String join(Varargs a, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= a.narg(); i++) {
            if (i > 1) sb.append(sep);
            sb.append(a.arg(i).tojstring());
        }
        return sb.toString();
    }

    // ---- loading --------------------------------------------------------------------------------

    /**
     * Loads effects by name ("rweichler/Cube (inside)"), in the order they are combined.
     * @return names that failed to load, with the reason
     */
    public List<String> load(List<String> effects, boolean randomize) {
        scripts.clear();
        names.clear();
        random = randomize;
        List<String> errors = new ArrayList<>();
        for (String name : effects) {
            try {
                Varargs r = runFile(name + ".lua");
                LuaValue f = r.arg1();
                if (!f.isfunction()) throw new LuaError("result must be a function");
                scripts.add(f);
                names.add(name);
            } catch (Throwable t) {
                String msg = name + ": " + message(t);
                errors.add(msg);
                listener.onScriptError(name, message(t));
            }
        }
        return errors;
    }

    public int count() {
        return scripts.size();
    }

    public void setPerspectiveDistance(double d) {
        if (d <= 0 || d == perspective) return;
        perspective = d;
        g.set("PERSPECTIVE_DISTANCE", LuaValue.valueOf(d));
    }

    private Varargs runFile(String path) {
        path = normalize(path);
        String src = cache.get(path);
        if (src == null) {
            src = files.read(path);
            if (src == null) throw new LuaError("cannot open " + path);
            cache.put(path, src);
        }
        LuaTable env = new LuaTable();
        LuaTable meta = new LuaTable();
        meta.set("__index", g);
        env.setmetatable(meta);
        final String folder = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        env.set("dofile", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                return runFile(join(folder, a.checkjstring(1)));
            }
        });
        env.set("loadfile", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                String p = normalize(join(folder, a.checkjstring(1)));
                String s = cache.get(p);
                if (s == null) s = files.read(p);
                if (s == null) return varargsOf(NIL, valueOf("cannot open " + p));
                cache.put(p, s);
                return g.load(s, "@" + p, env);
            }
        });
        LuaValue chunk = g.load(src, "@" + path, env);
        return chunk.invoke();
    }

    private static String join(String folder, String rel) {
        if (rel.startsWith("/")) return rel.substring(1);
        return folder.isEmpty() ? rel : folder + "/" + rel;
    }

    static String normalize(String path) {
        List<String> out = new ArrayList<>();
        for (String p : path.split("/")) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
                continue;
            }
            out.add(p);
        }
        return String.join("/", out);
    }

    private static String message(Throwable t) {
        String m = t.getMessage();
        return m != null ? m : t.toString();
    }

    // ---- running --------------------------------------------------------------------------------

    /**
     * Runs the effects on one page for this frame.
     * @param offset how far the page is left of the centre of the screen, in pixels
     * @param seed   picks the effect when randomizing; keep it for a whole swipe
     * @return false once no working effect is left
     */
    public boolean manipulate(PageContext ctx, float offsetPx, float screenWpx, float screenHpx, int seed) {
        if (scripts.isEmpty()) return false;
        float d = ctx.density;
        LuaValue page = handle(ctx, ctx.page, false);
        curCtx = ctx;
        curOffset = offsetPx / d;
        LuaValue off = LuaValue.valueOf(offsetPx / d), sw = LuaValue.valueOf(screenWpx / d), sh = LuaValue.valueOf(screenHpx / d);
        if (random) {
            while (!scripts.isEmpty()) {
                int i = Math.floorMod(seed, scripts.size());
                if (step(i, page, off, sw, sh)) break;
            }
        } else {
            for (int i = 0; i < scripts.size(); ) {
                if (step(i, page, off, sw, sh)) i++;
            }
        }
        return !scripts.isEmpty();
    }

    /** Frames in a row a script may fail before it is turned off (one bad frame is not fatal). */
    static final int MAX_FAILS = 20;
    private final java.util.Map<String, Integer> fails = new HashMap<>();
    private final java.util.Set<String> reported = new java.util.HashSet<>();
    /** Description of the current inputs, for error reports. */
    private PageContext curCtx;
    private double curOffset;

    private String inputs() {
        PageContext c = curCtx;
        if (c == null) return "";
        return String.format(java.util.Locale.US, "[offset %.0f, page %.0fx%.0f, %d icons, grid %dx%d]",
                curOffset, c.page.natWidth(), c.page.natHeight(), c.icons.size(), c.columns, c.rows);
    }

    private boolean step(int i, LuaValue page, LuaValue off, LuaValue sw, LuaValue sh) {
        String name = names.get(i);
        nanSeen = null;
        try {
            scripts.get(i).invoke(LuaValue.varargsOf(new LuaValue[]{page, off, sw, sh}));
            fails.remove(name);
            if (nanSeen != null && reported.add(name + "#nan")) {
                listener.onScriptError(name, "warning: " + nanSeen + " (call skipped) " + inputs());
            }
            return true;
        } catch (Throwable t) {
            int n = fails.merge(name, 1, Integer::sum);
            if (reported.add(name + "#" + message(t))) {
                listener.onScriptError(name, message(t) + " " + inputs());
            }
            if (n < MAX_FAILS) return true;      // skip this frame only
            scripts.remove(i);
            names.remove(i);
            listener.onScriptError(name, "turned off after " + n + " failing frames in a row");
            return false;
        }
    }

    // ---- script API ------------------------------------------------------------------------------

    static LuaValue handle(PageContext ctx, Entry e, boolean layer) {
        Object[] pair = ctx.handles.get(e);
        if (pair == null) {
            pair = new Object[]{
                    LuaValue.userdataOf(new Handle(e, false), META),
                    LuaValue.userdataOf(new Handle(e, true), META)};
            ctx.handles.put(e, pair);
        }
        return (LuaValue) pair[layer ? 1 : 0];
    }

    private static Handle handle(LuaValue v) {
        Object o = v.isuserdata() ? v.touserdata() : null;
        if (!(o instanceof Handle)) throw new LuaError("first argument must be a view");
        return (Handle) o;
    }

    private static boolean isPage(Entry e) {
        return e == e.context.page;
    }

    private static LuaValue index(Handle h, LuaValue key) {
        Entry e = h.e;
        if (key.type() == LuaValue.TNUMBER) {
            if (h.layer || !isPage(e)) return LuaValue.NIL;
            int i = key.toint() - 1;
            if (i < 0 || i >= e.context.icons.size()) return LuaValue.NIL;
            return handle(e.context, e.context.icons.get(i), false);
        }
        if (!key.isstring()) return LuaValue.NIL;
        String k = key.tojstring();
        if (h.layer) {
            switch (k) {
                case "x":
                    return LuaValue.valueOf(e.position()[0]);
                case "y":
                    return LuaValue.valueOf(e.position()[1]);
                case "width":
                    return LuaValue.valueOf(e.natWidth());
                case "height":
                    return LuaValue.valueOf(e.natHeight());
                case "transform":
                    return toTable(e.transform());
            }
            return LuaValue.NIL;
        }
        switch (k) {
            case "x":
                return LuaValue.valueOf(e.frame()[0]);
            case "y":
                return LuaValue.valueOf(e.frame()[1]);
            case "width":
                return LuaValue.valueOf(e.size()[0]);
            case "height":
                return LuaValue.valueOf(e.size()[1]);
            case "alpha":
                return LuaValue.valueOf(e.alpha());
            case "layer":
                return handle(e.context, e, true);
            case "rotate":
                return ROTATE;
            case "translate":
                return TRANSLATE;
            case "scale":
                return SCALE;
            case "center":
                return CENTER;
            case "row":
                return LuaValue.valueOf(Math.max(0, e.row));
            case "column":
                return LuaValue.valueOf(Math.max(0, e.column));
            case "subviews": {
                LuaTable t = new LuaTable();
                if (isPage(e)) {
                    List<Entry> icons = e.context.icons;
                    for (int i = 0; i < icons.size(); i++) t.set(i + 1, handle(e.context, icons.get(i), false));
                }
                return t;
            }
            case "max_icons":
                if (!isPage(e)) throw new LuaError("trying to get icon from object that is not a list");
                return LuaValue.valueOf(e.context.columns * e.context.rows);
            case "max_columns":
                if (!isPage(e)) throw new LuaError("trying to get icon from object that is not a list");
                return LuaValue.valueOf(e.context.columns);
            case "max_rows":
                if (!isPage(e)) throw new LuaError("trying to get icon from object that is not a list");
                return LuaValue.valueOf(e.context.rows);
        }
        return LuaValue.NIL;
    }

    private static void newIndex(Handle h, LuaValue key, LuaValue value) {
        if (!key.isstring()) return;
        String k = key.tojstring();
        Entry e = h.e;
        if (!h.layer) {
            if (k.equals("alpha")) {
                if (!value.isnumber()) throw new LuaError("'alpha' must be a number");
                e.setAlpha(checkNan(value.todouble(), "'alpha'"));
            }
            return;
        }
        switch (k) {
            case "x":
            case "y": {
                if (!value.isnumber()) throw new LuaError("'" + k + "' must be a number");
                double v = checkNan(value.todouble(), "'" + k + "'");
                double[] p = e.position();
                if (k.equals("x")) e.setPosition(v, p[1]);
                else e.setPosition(p[0], v);
                break;
            }
            case "transform": {
                if (!value.istable()) throw new LuaError("transform must be a table");
                if (value.length() != 16) throw new LuaError("malformed transformation matrix");
                double[] m = new double[16];
                for (int i = 0; i < 16; i++) {
                    LuaValue v = value.get(i + 1);
                    if (!v.isnumber()) throw new LuaError("malformed transformation matrix");
                    m[i] = checkNan(v.todouble(), "the transform");
                }
                e.setTransform(m);
                break;
            }
        }
    }

    /** Thrown for a NaN argument: that one call is skipped, the script keeps running. */
    static final class NanSkip extends RuntimeException {
        NanSkip(String what) {
            super(what + " is NaN", null, false, false);
        }
    }

    /** Last NaN seen this frame (Cylinder Reborn fails the script; here only the call is skipped). */
    static String nanSeen;

    private static double checkNan(double v, String what) {
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new NanSkip(what);
        return v;
    }

    /** Runs a script API call; a NaN argument skips it. */
    private static Varargs guarded(java.util.function.Supplier<Varargs> f) {
        try {
            return f.get();
        } catch (NanSkip n) {
            nanSeen = n.getMessage();
            return LuaValue.NONE;
        }
    }

    static LuaTable toTable(double[] m) {
        LuaTable t = new LuaTable();
        for (int i = 0; i < 16; i++) t.set(i + 1, LuaValue.valueOf(m[i]));
        return t;
    }

    private static double num(Varargs a, int i) {
        LuaValue v = a.arg(i);
        return v.isnumber() ? v.todouble() : 0;
    }

    private static final LuaValue ROTATE = new VarArgFunction() {
        @Override
        public Varargs invoke(Varargs a) {
            return guarded(() -> invoke2(a));
        }

        private Varargs invoke2(Varargs a) {
            Entry e = handle(a.arg1()).e;
            double angle = num(a, 2);
            double pitch = 0, yaw = 0, roll = 1;
            if (a.arg(3).isnumber()) {
                pitch = a.arg(3).todouble();
                yaw = num(a, 4);
                roll = num(a, 5);
            }
            checkNan(angle, "the angle of the rotation");
            checkNan(pitch, "the pitch of the rotation");
            checkNan(yaw, "the yaw of the rotation");
            checkNan(roll, "the roll of the rotation");
            double[] t = e.transform().clone();
            if (Math.abs(pitch) > 0.01 || Math.abs(yaw) > 0.01) t[11] = -1 / perspectiveOf(e);
            e.setTransform(T3D.rotate(t, angle, pitch, yaw, roll));
            return NONE;
        }
    };

    private static final LuaValue TRANSLATE = new VarArgFunction() {
        @Override
        public Varargs invoke(Varargs a) {
            return guarded(() -> invoke2(a));
        }

        private Varargs invoke2(Varargs a) {
            Entry e = handle(a.arg1()).e;
            double x = checkNan(num(a, 2), "the x value for the translation");
            double y = checkNan(num(a, 3), "the y value for the translation");
            double z = checkNan(num(a, 4), "the z value for the translation");
            double[] t = e.transform().clone();
            double old = t[11];
            if (Math.abs(z) > 0.01) t[11] = -1 / perspectiveOf(e);
            t = T3D.translate(t, x, y, z);
            t[11] = old;
            e.setTransform(t);
            return NONE;
        }
    };

    private static final LuaValue SCALE = new VarArgFunction() {
        @Override
        public Varargs invoke(Varargs a) {
            return guarded(() -> invoke2(a));
        }

        private Varargs invoke2(Varargs a) {
            Entry e = handle(a.arg1()).e;
            double x = num(a, 2);
            double y = a.arg(3).isnumber() ? a.arg(3).todouble() : x;
            double z = a.arg(4).isnumber() ? a.arg(4).todouble() : 1;
            checkNan(x, "the x value for the scale");
            checkNan(y, "the y value for the scale");
            checkNan(z, "the z value for the scale");
            double[] t = e.transform().clone();
            double old = t[11];
            t[11] = -1 / perspectiveOf(e);
            t = T3D.scale(t, x, y, z);
            t[11] = old;
            e.setTransform(t);
            return NONE;
        }
    };

    private static final LuaValue CENTER = new VarArgFunction() {
        @Override
        public Varargs invoke(Varargs a) {
            Handle h = handle(a.arg1());
            if (h.layer) throw new LuaError("center needs a view");
            double[] f = h.e.frame();
            double[] s = h.e.size();
            return varargsOf(valueOf(f[0] + s[0] / 2), valueOf(f[1] + s[1] / 2));
        }
    };

    /** PERSPECTIVE_DISTANCE in points: (screen width + height) / 2, set per run. */
    static double perspectiveDistance = 1;

    private static double perspectiveOf(Entry e) {
        return perspectiveDistance > 0 ? perspectiveDistance : 1;
    }

    /** Sets PERSPECTIVE_DISTANCE from the screen size in pixels. */
    public void setScreen(float wPx, float hPx, float density) {
        double d = (wPx + hPx) / 2.0 / density;
        perspectiveDistance = d;
        setPerspectiveDistance(d);
    }
}
