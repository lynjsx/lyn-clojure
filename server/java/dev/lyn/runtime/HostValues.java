package dev.lyn.runtime;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/** How values and calls of the language get in and out of the server: its own classes from JSON, default arguments. */
public interface HostValues {
    /** What {@code raw} (from JSON or a form) is as {@code type}; {@link #NOT_MINE} leaves it to the server's own rules. */
    Object coerce(Object raw, java.lang.reflect.Type type, String name);

    /** Something the JSON writer knows (a map, a list, text) for an object it doesn't; NOT_MINE when there is nothing. */
    Object toJson(Object value);

    /** What a server function answers, for the browser code that called it. */
    Object toBrowser(Object value);

    /** The arguments of a call from browser code, which {@link #toBrowser}'s counterpart there wrote. */
    Object fromBrowser(Object args);

    /** Calls a function with arguments by name; one that is left out has the default that the code gives it. */
    Object call(Method method, Object target, List<dev.lyn.compiler.Analyzer.Param> params, Map<String, Object> given, boolean strict) throws java.lang.reflect.InvocationTargetException;

    /** The types of the parameters: the server treats a request and an uploaded file in ways of their own. */
    Class<?>[] types(Method method, List<dev.lyn.compiler.Analyzer.Param> params);

    /** The function with this name in the namespace that a source file became; null when there is none. */
    Object function(String unit, String name);

    /** What each function of the app is called through. */
    Method method();

    /** A key of a map as JSON writes it. */
    String key(Object key);

    /** The migration in a file of the migrations folder, or of a built app (then {@code file} is null). */
    dev.lyn.db.LynDb.Migration migration(String name, Path file);

    /** Runs the app's setup: {@code setup} as lyn.json names it, or null. */
    void configure(String setup, dev.lyn.http.LynApp app);

    /** The setup's namespace, for a built app. */
    String setupName(dev.lyn.LynConfig config);

    /** The place in the app where t was thrown: "ui/api/tasks.lynclj:12 in save-task", or null. */
    String location(Throwable t);

    /** Begins a request on this thread; the answer ends it. In between the app may be told that it takes too long. */
    Runnable request();

    Object NOT_MINE = new Object();

    HostValues INSTANCE = load();

    static HostValues load() {
        for (HostValues v : ServiceLoader.load(HostValues.class, HostValues.class.getClassLoader())) return v;
        throw new IllegalStateException("No HostValues on the class path");
    }
}
