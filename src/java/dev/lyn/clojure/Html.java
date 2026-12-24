package dev.lyn.clojure;

import clojure.lang.IDeref;
import clojure.lang.IFn;
import clojure.lang.IPersistentMap;
import clojure.lang.Keyword;
import clojure.lang.Named;
import clojure.lang.Symbol;
import dev.lyn.LynProject;
import dev.lyn.runtime.LynBase;
import dev.lyn.runtime.LynNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Writes markup on the server: what compiled components call. */
public final class Html {
    private final StringBuilder sb = new StringBuilder();
    /** Inside markup that the browser draws again nothing is marked for it. */
    private final boolean plain = Scope.drawn() > 0;
    private int selectFrom;
    private Object selected;

    /** The renderer's own functions, which are for its subclasses. */
    private static final class Base extends LynBase {
        static String esc(Object v) { return _esc(v); }
        static String attr(String name, Object v) { return _renderAttr(name, v); }
        static String textarea(Object v) { return _textareaValue(v); }
        static String select(Object v, String options) { return _selectOptions(v, options); }
    }

    public static String escape(String s) { return Base.esc(s); }

    // --- what { } shows

    /** What a value is as text on the page; null for what shows nothing. */
    static String text(Object v) {
        if (v == null || v instanceof Boolean) return null;
        if (v instanceof String) return (String) v;
        if (v instanceof Map) throw new IllegalArgumentException("A map can't be shown on a page: show what is in it, as in {(:name user)}. It has " + few(((Map<?, ?>) v).keySet()));
        if (v instanceof IDeref) throw new IllegalArgumentException("An atom, a delay or a future can't be shown on a page: show its value, as in {@visits}");
        if (v instanceof IFn && !(v instanceof Named)) throw new IllegalArgumentException("A function can't be shown on a page: call it, as in {(price item)}");
        return clojure.lang.RT.printString(v).isEmpty() ? "" : String.valueOf(clojure.lang.RT.var("clojure.core", "str").invoke(v));
    }

    private static String few(Collection<?> keys) {
        List<String> out = new ArrayList<>();
        for (Object k : keys) { if (out.size() == 5) { out.add("..."); break; } out.add(String.valueOf(k)); }
        return String.join(", ", out);
    }

    static void show(StringBuilder sb, Object v) {
        if (v == null || v instanceof Boolean) return;
        if (v instanceof LynNode) sb.append(((LynNode) v).html());
        else if (v instanceof String) sb.append(Base.esc(v));
        else if (v instanceof Iterable && !(v instanceof Map)) { int n = 0; for (Object x : (Iterable<?>) v) { Wire.full(n++); show(sb, x); } }
        else if (v instanceof Object[]) { for (Object x : (Object[]) v) show(sb, x); }
        else { String s = text(v); if (s != null) sb.append(Base.esc(s)); }
    }

    static LynNode node(Object v) {
        if (v instanceof LynNode) return (LynNode) v;
        StringBuilder sb = new StringBuilder();
        show(sb, v);
        return new LynNode(sb.toString());
    }

    // --- attributes

    static Object word(Object v) { return v instanceof Keyword ? ((Keyword) v).sym.toString() : v instanceof Symbol ? v.toString() : v; }

    private static void names(Object v, List<String> out) {
        if (v == null || Boolean.FALSE.equals(v)) return;
        if (v instanceof Map) { for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) if (e.getValue() != null && !Boolean.FALSE.equals(e.getValue())) names(e.getKey(), out); }
        else if (v instanceof Iterable) { for (Object x : (Iterable<?>) v) names(x, out); }
        else { String s = String.valueOf(word(v)); if (!s.isEmpty()) out.add(s); }
    }

    private static Object value(String name, Object v) {
        if ("class".equals(name) && (v instanceof Iterable || v instanceof Boolean)) {
            List<String> out = new ArrayList<>();
            if (!(v instanceof Boolean)) names(v, out);
            return out.isEmpty() ? null : String.join(" ", out);
        }
        if ("style".equals(name) && v instanceof Map) {
            Map<Object, Object> m = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) m.put(word(e.getKey()), e.getValue() == null || e.getValue() instanceof Boolean ? (Boolean.TRUE.equals(e.getValue()) ? "true" : null) : text(word(e.getValue())));
            return m;
        }
        if (v == null || v instanceof Boolean || v instanceof String) return v;
        if (v instanceof LynNode) throw new IllegalArgumentException("Markup can't be the value of the attribute " + name);
        if (v instanceof Iterable || v instanceof Object[]) throw new IllegalArgumentException("The attribute " + name + " takes text, a number, true or false, and not " + (v instanceof Map ? "a map" : "a collection") + (name.equals("class") ? "" : ": make it text first, as in (str/join \" \" items)"));
        return text(word(v));
    }

    public static String attribute(String name, Object v) {
        Object x = value(name, v);
        // An empty text is a value of its own to the browser part too: disabled="" is on
        if ("".equals(x) && LynBase._isBooleanAttr(name)) return " " + name;
        return Base.attr(name, x);
    }

    public void attr(String name, Object v) { sb.append(attribute(name, v)); }

    /** {& attributes}: names of the map as attributes; handlers and what is between the tags aren't among them. */
    public void attrs(Object m) {
        if (m == null) return;
        if (!(m instanceof Map)) throw new IllegalArgumentException("{& x} needs a map of attributes");
        for (Map.Entry<?, ?> e : ((Map<?, ?>) m).entrySet()) {
            String k = String.valueOf(word(e.getKey()));
            if (!k.equals("children") && !k.startsWith("on") && !(e.getValue() instanceof LynNode)) attr(k, e.getValue());
        }
    }

    // --- elements

    public void raw(String html) { sb.append(html); }
    public void mark(long el) { if (!plain) sb.append(" data-pe-e=\"").append(el).append('"'); }
    public void put(Object v) { show(sb, v); }
    public void html(Object v) { if (v != null) sb.append(v instanceof LynNode ? ((LynNode) v).html() : Base.esc(v)); }
    public void textarea(Object v) { sb.append(Base.textarea(value("value", v))); }
    public void select(Object v) { selectFrom = sb.length(); selected = value("value", v); if (selected == null) selected = ""; }
    public void selected() {
        String options = sb.substring(selectFrom);
        sb.setLength(selectFrom);
        sb.append(Base.select(selected, options));
    }

    public void text(long slot, Object v) {
        if (plain) { show(sb, v); return; }
        sb.append("<!--pe:t:").append(slot).append("-->");
        show(sb, v);
        sb.append("<!--/pe:t:").append(slot).append("-->");
    }

    public void from(long slot) {
        if (!plain) sb.append("<!--pe:b:").append(slot).append("-->");
        Scope.level(Scope.drawn() + 1);
    }

    public void to(long slot) {
        Scope.level(Scope.drawn() - 1);
        if (!plain) sb.append("<!--/pe:b:").append(slot).append("-->");
    }

    /** A component in the markup of another. */
    public void comp(String name, IFn component, Object props) {
        int level = Scope.drawn();
        try {
            sb.append(LynProject.guarded(name, () -> (LynNode) component.invoke(props)).html());
        } finally {
            Scope.level(level);
        }
    }

    public LynNode node(boolean element) { return new LynNode(sb.toString(), element); }

    static boolean isData(Object v) { return v instanceof IPersistentMap; }
}
