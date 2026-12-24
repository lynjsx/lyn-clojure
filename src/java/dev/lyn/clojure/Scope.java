package dev.lyn.clojure;

import clojure.lang.AFn;
import clojure.lang.IFn;
import clojure.lang.IPersistentMap;
import clojure.lang.Keyword;
import clojure.lang.RT;
import dev.lyn.runtime.ComponentContext;
import dev.lyn.runtime.LynBase;
import dev.lyn.runtime.LynNode;
import dev.lyn.json.LynJson;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One component while the server draws it: its state, and what the browser part of it reads. */
public final class Scope {
    private static final ThreadLocal<Integer> DRAWN = ThreadLocal.withInitial(() -> 0);
    /** How deep this thread is in markup that the browser draws again. */
    static int drawn() { return DRAWN.get(); }
    static void level(int n) { DRAWN.set(n); }

    private static final class Base extends LynBase {
        static boolean allowed(String p) { return isAllowed(p); }
        static Object context(String key, Object def, String comp) { return LynBase.<Object>_contextGet(key, def, comp); }
        static Map<String, Object> live(String channel, String rpc, List<Object> args) { return _liveSpec(channel, rpc, args); }
    }

    private final String name;
    private final boolean inside = drawn() > 0;
    private final Map<String, Object> state = new LinkedHashMap<>();
    private final Map<String, Object> props = new LinkedHashMap<>();
    private Map<String, Object> live;

    public Scope(String name) { this.name = name; }

    private Object wire(String what, Object v) {
        try {
            return Wire.encode(v);
        } catch (Wire.Refused e) {
            throw new IllegalArgumentException(name + " can't put " + what + " on the page: " + e.getMessage());
        }
    }

    public Object state(String n, Object initial) { state.put(n, wire("the state `" + n + "`", initial)); return initial; }

    public Object context(String n, String key, Object def) {
        Object v = Base.context(key, def, name);
        state.put(n, wire("the context :" + key, v));
        return v;
    }

    public Object live(String n, Object channel, String rpc, Object args, Object value) {
        state.put(n, wire("what " + rpc + " answers", value));
        List<Object> wired = new ArrayList<>();
        for (Object a : (Iterable<?>) args) wired.add(wire("an argument of " + rpc, a));
        if (live == null) live = new LinkedHashMap<>();
        live.put(n, Base.live(String.valueOf(Html.word(channel)), rpc, wired));
        return value;
    }

    /** (call "/address"): nothing is asked on the server; the page does it. */
    public Object asked(String n) {
        state.put(n + "$loading", false); state.put(n + "$status", "idle"); state.put(n + "$data", null); state.put(n + "$error", null);
        state.put(n + "$errorData", null); state.put(n + "$code", 0L); state.put(n + "$progress", 0L);
        return RT.map(k("loading"), false, k("status"), k("idle"), k("data"), null, k("error"), null, k("errors"), null, k("code"), 0L, k("progress"), 0L);
    }
    private static Keyword k(String n) { return Keyword.intern(n); }

    /** Something of the server's that the browser part reads. */
    public Object cap(String key, Object v) { props.put(key, inside ? null : wire("`" + key + "`", v)); return null; }

    /** What one row of a list needs in the browser: names and values by turns. */
    public static Object row(Object pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<?> l = (List<?>) pairs;
        for (int i = 0; i < l.size(); i += 2) {
            try {
                m.put((String) l.get(i), Wire.encode(l.get(i + 1)));
            } catch (Wire.Refused e) {
                throw new IllegalArgumentException("`" + l.get(i) + "` can't go to the page: " + e.getMessage());
            }
        }
        return new Wire.Ready(m);
    }

    public static boolean allowed(Object permission) {
        for (String p : String.valueOf(Html.word(permission)).split("\\|")) if (Base.allowed(p.trim())) return true;
        return false;
    }

    public static Object prop(Object props, Keyword key, IFn def) {
        Object v = RT.get(props, key, MISSING);
        return v != MISSING ? v : def == null ? null : def.invoke();
    }
    private static final Object MISSING = new Object();

    public static LynNode shown(Object v) { return Html.node(v); }

    /** Ends an interactive component: its root gets the marks, its state and what it reads go into the page. */
    public LynNode done(Object drawn, String modules) {
        LynNode node = Html.node(drawn);
        ComponentContext ctx = ComponentContext.current();
        if (inside) { // the browser takes over the state from here
            return state.isEmpty() ? node : marked(node, " data-pe-s=\"" + Html.escape(LynJson.stringify(state)) + "\"");
        }
        String id = ctx != null ? ctx.nextIslandId() : "i1";
        if (ctx != null) ctx.registerIsland(id, name, state, props, live != null ? live : Collections.<String, Object>emptyMap(), Arrays.asList(modules.split(",")), Collections.<String>emptyList());
        return marked(node, " data-pe-id=\"" + id + "\" data-pe-comp=\"" + name + "\"");
    }

    private static LynNode marked(LynNode node, String marks) {
        String html = node.html();
        if (!node.isElement()) return new LynNode("<div" + marks + " style=\"display:contents\">" + html + "</div>", true);
        int i = 1;
        while (i < html.length() && " >/".indexOf(html.charAt(i)) < 0) i++;
        return new LynNode(html.substring(0, i) + marks + html.substring(i), true);
    }

    static boolean isMap(Object v) { return v instanceof IPersistentMap; }
    static boolean isFn(Object v) { return v instanceof AFn; }

    private static final class Rules extends dev.lyn.runtime.LynBase {
        static Map<String, Object> check(Map<String, Object> values, Map<String, String> rules) { return validate(values, rules); }
    }
    /** What (validate values rules) does; the rules are the server part's. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> check(Object values, Object rules) {
        return Rules.check((Map<String, Object>) values, (Map<String, String>) rules);
    }
}
