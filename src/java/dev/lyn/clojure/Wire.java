package dev.lyn.clojure;

import clojure.lang.*;
import dev.lyn.LynErrors.HttpError;
import dev.lyn.runtime.LynNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Arrays;

/**
 * Clojure's values as JSON and back, each as what it is: text that begins with ~ says a keyword, a ratio, a character;
 * an array whose first item is "~#m" is a map. runtime/clojure.js reads and writes the same.
 */
public final class Wire {
    private Wire() {}

    /** Something that has no place in a page. */
    public static final class Refused extends IllegalArgumentException { Refused(String m) { super(m); } }

    /** Written already. */
    static final class Ready { final Object json; Ready(Object json) { this.json = json; } }

    private static final long SAFE = 9007199254740991L;
    /** Names that a page never needs and must never hold. */
    private static final Set<String> SECRET = new TreeSet<>(Arrays.asList("password", "password_hash", "password-hash", "remember_token", "remember-token"));

    /** A list that has no end, as (range), would fill the memory of the server: this ends the request that asked for it. */
    static final int MOST = 1_000_000;
    static void full(int n) { if (n >= MOST) throw new Refused("A list has more than a million values: it is too long to be sent. Does it have an end? (take 100 ...) is its beginning"); }

    private static boolean sorted(Object v) {
        if (!(v instanceof Sorted)) return false;
        if (((Sorted) v).comparator() != clojure.lang.RT.DEFAULT_COMPARATOR) throw new Refused("a sorted map or set with a comparator of its own can't keep its order there: hand on a vector, as in (vec x)");
        return true;
    }

    public static Object encode(Object v) {
        if (v == null || v instanceof Boolean) return v;
        if (v instanceof String) return ((String) v).startsWith("~") ? "~" + v : v;
        if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
            long n = ((Number) v).longValue();
            return n >= -SAFE && n <= SAFE ? (Object) n : "~n" + n;
        }
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            return d == Math.rint(d) || Double.isNaN(d) || Double.isInfinite(d) ? "~d" + d : (Object) d;
        }
        if (v instanceof Keyword) return "~:" + ((Keyword) v).sym;
        if (v instanceof LynNode) return Collections.singletonMap("$h", ((LynNode) v).html());
        if (v instanceof Ready) return ((Ready) v).json;
        if (v instanceof Character) return "~c" + v;
        if (v instanceof Ratio) return "~r" + v;
        if (v instanceof Symbol) return "~$" + v;
        if (v instanceof UUID) return "~u" + v;
        if (v instanceof IPersistentMap) {
            IPersistentMap m = (IPersistentMap) v;
            List<Object> out = new ArrayList<>();
            if (v instanceof IRecord) throw new Refused("a record (" + v.getClass().getSimpleName() + ") loses its type there: hand on a map, as in (into {} x)");
            out.add(sorted(v) ? "~#M" : v instanceof PersistentHashMap ? "~#h" : "~#m");
            for (Object o : m) {
                IMapEntry e = (IMapEntry) o;
                String k = e.key() instanceof Keyword ? ((Keyword) e.key()).getName() : e.key() instanceof String ? (String) e.key() : null;
                if (k != null && SECRET.contains(k) && e.val() != null) throw new Refused("the map has " + clojure.lang.RT.printString(e.key()) + ", which doesn't belong in a page. Take it out: (dissoc user " + clojure.lang.RT.printString(e.key()) + ")");
                out.add(encode(e.key()));
                out.add(encode(e.val()));
            }
            return out;
        }
        if (v instanceof IPersistentVector || v instanceof ISeq || v instanceof Sequential) {
            List<Object> out = new ArrayList<>();
            if (!(v instanceof IPersistentVector)) out.add("~#l");
            for (Object x : (Iterable<?>) v) { full(out.size()); out.add(encode(x)); }
            // A vector that begins with such a text would read as something else
            return out;
        }
        if (v instanceof IPersistentSet) {
            List<Object> out = new ArrayList<>();
            out.add(sorted(v) ? "~#S" : "~#s");
            for (Object x : (Iterable<?>) v) { full(out.size()); out.add(encode(x)); }
            return out;
        }
        if (v instanceof Map) return encode(own(v));
        if (v instanceof Iterable || v instanceof Object[]) return encode(own(v));
        if (v instanceof IFn) throw new Refused("a function stays on the server. A function of the app that the browser may run is ^:shared");
        if (v instanceof IDeref) throw new Refused("an atom stays on the server: hand on its value, @x");
        if (v instanceof java.math.BigDecimal || v instanceof BigInt || v instanceof java.math.BigInteger)
            throw new Refused(clojure.lang.RT.printString(v) + " is a number that JavaScript doesn't have: make it a long, a double or text");
        if (v instanceof java.util.Date || v instanceof java.time.temporal.Temporal) throw new Refused("a date (" + v.getClass().getSimpleName() + ") has no counterpart there: make it text or a number first");
        throw new Refused("a " + v.getClass().getName() + " has no counterpart in the browser");
    }

    /** What the browser sent. */
    public static Object decode(Object j) {
        if (j == null || j instanceof Boolean) return j;
        if (j instanceof String) {
            String s = (String) j;
            if (!s.startsWith("~") || s.length() < 2) return s;
            String rest = s.substring(2);
            try {
                switch (s.charAt(1)) {
                    case '~': return s.substring(1);
                    case ':': if (rest.isEmpty()) break; return Keyword.intern(Symbol.intern(rest));
                    case '$': if (rest.isEmpty()) break; return Symbol.intern(rest);
                    case 'n': return Long.parseLong(rest);
                    case 'd': return Double.parseDouble(rest);
                    case 'c': if (rest.length() == 1) return rest.charAt(0); break;
                    case 'u': return UUID.fromString(rest);
                    case 'r': {
                        String[] p = rest.split("/");
                        if (p.length != 2 || rest.length() > 40) break;
                        return Numbers.divide(Long.parseLong(p[0]), Long.parseLong(p[1]));
                    }
                    default:
                }
            } catch (IllegalArgumentException | ArithmeticException e) { /* not one of ours */ }
            throw new HttpError("This isn't a value that Lyn knows", 400);
        }
        if (j instanceof Integer || j instanceof Short || j instanceof Byte) return ((Number) j).longValue();
        if (j instanceof List) {
            List<?> l = (List<?>) j;
            Object first = l.isEmpty() ? null : l.get(0);
            int from = 0;
            String tag = first instanceof String && ((String) first).startsWith("~#") ? (String) first : "";
            if (!tag.isEmpty()) from = 1;
            Object[] items = new Object[l.size() - from];
            for (int i = 0; i < items.length; i++) items[i] = decode(l.get(i + from));
            switch (tag) {
                case "": return LazilyPersistentVector.createOwning(items);
                case "~#l": return items.length == 0 ? PersistentList.EMPTY : PersistentList.create(Arrays.asList(items));
                case "~#s": return PersistentHashSet.create(items);
                case "~#S": case "~#M":
                    try {
                        if (tag.equals("~#S")) return PersistentTreeSet.create(clojure.lang.RT.seq(items));
                        if (items.length % 2 == 0) return PersistentTreeMap.create(clojure.lang.RT.seq(items));
                    } catch (ClassCastException e) { break; } // values that have no order among them
                    break;
                case "~#m": case "~#h":
                    if (items.length % 2 == 1) break;
                    return map(items, tag.equals("~#h"));
                default:
            }
            throw new HttpError("This isn't a value that Lyn knows", 400);
        }
        if (j instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) j;
            if (m.size() == 1 && m.containsKey("$h")) return String.valueOf(m.get("$h")); // text: nobody sends trusted markup here
            Object[] items = new Object[m.size() * 2];
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) { items[i++] = Keyword.intern(String.valueOf(e.getKey())); items[i++] = decode(e.getValue()); }
            return map(items, false);
        }
        return j;
    }

    static Object map(Object[] items, boolean hashed) {
        IPersistentMap m = hashed || items.length > 16 ? PersistentHashMap.EMPTY : PersistentArrayMap.EMPTY;
        for (int i = 0; i < items.length; i += 2) m = m.assoc(items[i], items[i + 1]);
        return m;
    }

    /** Data of the server part (JSON, rows of a table) as Clojure's: names become keywords, whole numbers longs. */
    public static Object own(Object v) {
        if (v instanceof IPersistentCollection) return v;
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) return ((Number) v).longValue();
        if (v instanceof Float) return ((Number) v).doubleValue();
        if (v instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) v;
            Object[] items = new Object[m.size() * 2];
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                items[i++] = e.getKey() instanceof String ? Keyword.intern(null, (String) e.getKey()) : e.getKey();
                items[i++] = own(e.getValue());
            }
            // A row keeps the order of its columns, however many there are
            return new PersistentArrayMap(items);
        }
        if (v instanceof Object[]) v = Arrays.asList((Object[]) v);
        if (v instanceof Iterable) {
            List<Object> out = new ArrayList<>();
            for (Object x : (Iterable<?>) v) out.add(own(x));
            return LazilyPersistentVector.create(out);
        }
        return v;
    }

    /** Clojure's data for the server part: keywords as their names. */
    public static Object plain(Object v) {
        if (v instanceof Keyword) return ((Keyword) v).sym.toString();
        if (v instanceof Symbol) return v.toString();
        if (v instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) out.put(String.valueOf(Html.word(e.getKey())), plain(e.getValue()));
            return out;
        }
        if (v instanceof Iterable) {
            List<Object> out = new ArrayList<>();
            for (Object x : (Iterable<?>) v) { full(out.size()); out.add(plain(x)); }
            return out;
        }
        if (v instanceof BigInt) return ((BigInt) v).toBigInteger();
        if (v instanceof Ratio) return ((Ratio) v).doubleValue();
        return v;
    }
}
