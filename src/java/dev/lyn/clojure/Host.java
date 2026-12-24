package dev.lyn.clojure;

import clojure.java.api.Clojure;
import clojure.lang.*;
import dev.lyn.LynConfig;
import dev.lyn.LynErrors.HttpError;
import dev.lyn.compiler.Analyzer.Analysis;
import dev.lyn.compiler.Analyzer.Param;
import dev.lyn.compiler.FileCompiler.CompiledFile;
import dev.lyn.compiler.HostCompiler;
import dev.lyn.db.LynDb;
import dev.lyn.http.LynApp;
import dev.lyn.http.LynRequest;
import dev.lyn.http.UploadedFile;
import dev.lyn.runtime.HostValues;
import dev.lyn.runtime.LynNode;
import dev.lyn.runtime.Page;
import dev.lyn.runtime.ServerRegistry;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Clojure for the server part: its values and calls, and the way to the compiler (which a built app doesn't have). */
public final class Host implements HostValues {
    public Runnable request() { return Limit.watch(); }

    /** The compiler of this language; its service file stands only in the jar of the command. */
    public static final class Compiler implements HostCompiler {
        private static Var fn(String name) {
            RT.var("clojure.core", "require").invoke(Symbol.intern("lyn.compiler.project"));
            return RT.var("lyn.compiler.project", name);
        }
        public Analysis analyze(String source, String file) { return (Analysis) fn("analyze").invoke(source, file); }
        public CompiledFile compileOne(String source, String file) { return (CompiledFile) fn("compile-one").invoke(source, file); }
        @SuppressWarnings("unchecked")
        public Map<Path, CompiledFile> compile(LynConfig config, Map<Path, String> sources, Collection<Path> helpers, boolean check, boolean foreign) {
            return (Map<Path, CompiledFile>) fn("compile-project").invoke(config, sources, helpers, check, foreign);
        }
    }

    // --- calls

    /** Every function of the app is called through this method; the variable says which one. */
    public static Object through(Object target, Object args) { return ((IFn) target).applyTo(RT.seq(args)); }
    private static final Method THROUGH;
    static {
        try { THROUGH = Host.class.getMethod("through", Object.class, Object.class); } catch (NoSuchMethodException e) { throw new AssertionError(e); }
    }
    public Method method() { return THROUGH; }

    static Class<?> type(String t) {
        if (t == null) return Object.class;
        switch (t) {
            case "long": case "Long": return long.class;
            case "int": case "Integer": return int.class;
            case "double": case "Double": return double.class;
            case "boolean": case "Boolean": return boolean.class;
            case "String": return String.class;
            case "LynRequest": return LynRequest.class;
            case "UploadedFile": return UploadedFile.class;
            default: return Object.class;
        }
    }

    public Class<?>[] types(Method m, List<Param> params) {
        Class<?>[] out = new Class<?>[params == null ? 0 : params.size()];
        for (int i = 0; i < out.length; i++) out[i] = type(params.get(i).type());
        return out;
    }

    private static final Keyword COMPONENT = Keyword.intern("lyn", "component");

    public Object call(Method method, Object target, List<Param> params, Map<String, Object> given, boolean strict) throws InvocationTargetException {
        Var v = (Var) target;
        try {
            if (RT.booleanCast(RT.get(v.meta(), COMPONENT))) return v.invoke(props(params, given));
            return v.applyTo(RT.seq(arguments(v, params, given, strict)));
        } catch (HttpError e) {
            throw e;
        } catch (Throwable e) {
            throw new InvocationTargetException(e);
        }
    }

    /** A page's or a layout's props: what the address says, as the type that the parameter names. */
    private static Object props(List<Param> params, Map<String, Object> given) {
        IPersistentMap m = PersistentArrayMap.EMPTY;
        for (Map.Entry<String, Object> e : given.entrySet()) {
            Object value = e.getValue();
            for (Param p : params) if (p.name().equals(e.getKey()) && value != null) value = one(value, type(p.type()), p.name());
            m = m.assoc(Keyword.intern(e.getKey()), value);
        }
        for (Param p : params) if (type(p.type()) == LynRequest.class && !given.containsKey(p.name())) m = m.assoc(Keyword.intern(p.name()), Page.request());
        return m;
    }

    private static Object one(Object value, Class<?> type, String name) {
        if (value instanceof LynNode) return value;
        Object x = ServerRegistry.coerce(value, type, name);
        return x instanceof Integer ? (Object) ((Integer) x).longValue() : x;
    }

    private static Object arguments(Var v, List<Param> params, Map<String, Object> given, boolean strict) {
        int n = 0;
        Object[] args = new Object[params.size()];
        for (int i = 0; i < args.length; i++) {
            Param p = params.get(i);
            Class<?> t = type(p.type());
            String name = given.containsKey(p.name()) ? p.name() : p.name().replace('-', '_'); // a form's field may have either
            boolean there = given.containsKey(name);
            Object raw = there ? given.get(name) : t == LynRequest.class ? Page.request() : null;
            if (raw != null) { args[i] = one(raw, t, p.name()); n = i + 1; continue; }
            if (there || t == LynRequest.class) {
                if (t.isPrimitive() && p.defaultExpr() == null) throw new HttpError("'" + p.name() + "' is missing", 400);
                n = i + 1;
                continue;
            }
            if (p.defaultExpr() == null) {
                if (strict && t != UploadedFile.class) throw new HttpError("'" + p.name() + "' is missing", 400);
                n = i + 1;
            }
        }
        Object[] out = new Object[n];
        System.arraycopy(args, 0, out, 0, n);
        return LazilyPersistentVector.createOwning(out);
    }

    // --- values

    public Object coerce(Object raw, Type type, String name) {
        if (type != Object.class || raw == null) return raw instanceof Ratio && type == double.class ? ((Ratio) raw).doubleValue() : raw instanceof BigInt ? ((BigInt) raw).toBigInteger() : NOT_MINE;
        return Wire.own(raw);
    }

    /** For an API's answer: {:a 1} is {"a":1}, a keyword its name. */
    public Object toJson(Object v) {
        if (v instanceof Named) return Html.word(v);
        if (v instanceof Character || v instanceof java.util.UUID) return v.toString();
        if (v instanceof LynNode) return ((LynNode) v).html();
        if (v instanceof Ratio) return ((Ratio) v).doubleValue();
        if (v instanceof BigInt) return ((BigInt) v).toBigInteger();
        if (v instanceof Iterable && !(v instanceof Collection)) return RT.var("clojure.core", "vec").invoke(v);
        if (v instanceof java.util.Date) return ((java.util.Date) v).toInstant().toString();
        return NOT_MINE;
    }

    public String key(Object k) { return String.valueOf(Html.word(k)); }

    public Object toBrowser(Object value) {
        try {
            return Wire.encode(value);
        } catch (Wire.Refused e) {
            throw new IllegalStateException("The answer can't go to the browser: " + e.getMessage());
        }
    }

    public Object fromBrowser(Object args) {
        if (!(args instanceof List)) return args;
        java.util.ArrayList<Object> out = new java.util.ArrayList<>();
        for (Object a : (List<?>) args) out.add(Wire.decode(a));
        return out;
    }

    // --- the app's code

    private static void load(String ns) { RT.var("clojure.core", "require").invoke(Symbol.intern(ns)); }

    public Object function(String unit, String name) {
        if (LynBuilt.is()) load(unit);
        Namespace ns = Namespace.find(Symbol.intern(unit));
        return ns == null ? null : ns.findInternedVar(Symbol.intern(name));
    }

    public LynDb.Migration migration(String name, Path file) {
        String ns = name.replace('_', '-');
        String unit = LynBuilt.is() ? "database.migrations." + ns : (String) Compiler.fn("load-migration").invoke(file, ns);
        if (LynBuilt.is()) load(unit);
        Namespace n = Namespace.find(Symbol.intern(unit));
        Var up = n.findInternedVar(Symbol.intern("up")), down = n.findInternedVar(Symbol.intern("down"));
        if (up == null) throw new IllegalStateException("The migration " + name + " has no function up: (defn up [] ...)");
        return new LynDb.Migration() {
            public void up(LynDb.Conn db) { Host.on(db, up); }
            public void down(LynDb.Conn db) { if (down == null) throw new IllegalStateException("The migration " + name + " can't be taken back: it has no function down"); Host.on(db, down); }
        };
    }

    /** The connection of the migration that runs, for lyn.db. */
    public static final ThreadLocal<LynDb.Conn> CONNECTION = new ThreadLocal<>();
    static void on(LynDb.Conn db, Var f) {
        LynDb.Conn before = CONNECTION.get();
        CONNECTION.set(db);
        try { f.invoke(); } finally { CONNECTION.set(before); }
    }

    /** The app's folder; paths that its setup names begin there, wherever the server was started. */
    private static volatile java.nio.file.Path root = java.nio.file.Path.of("");
    public static java.nio.file.Path inApp(String path) { return root.resolve(path); }

    public void configure(String setup, LynApp app) {
        root = app.config().root;
        String unit = LynBuilt.is() ? setup : (String) Compiler.fn("setup-namespace").invoke(app.config());
        if (unit == null) return;
        if (LynBuilt.is()) load(unit);
        Namespace n = Namespace.find(Symbol.intern(unit));
        Var v = n == null ? null : n.findInternedVar(Symbol.intern("configure"));
        if (v == null) throw new IllegalStateException("The setup " + (setup == null ? unit : setup) + " has no function configure: (defn configure [app] ...)");
        v.invoke(app);
    }

    public String setupName(LynConfig config) { return (String) Compiler.fn("setup-namespace").invoke(config); }

    public String location(Throwable t) { return Where.of(t); }

    /** Whether this process runs what `build` made. */
    static final class LynBuilt { static boolean is() { return dev.lyn.LynProject.isBuilt(); } }

    static Object read(String s) { return Clojure.read(s); }
}
