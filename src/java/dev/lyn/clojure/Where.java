package dev.lyn.clojure;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** The place in the app's own files where something was thrown. Clojure keeps the file and line of each form. */
public final class Where {
    private Where() {}

    public static String of(Throwable t) {
        String found = null;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable x = t; x != null && seen.add(x); x = x.getCause()) {
            for (StackTraceElement f : x.getStackTrace()) {
                String file = f.getFileName();
                if (file == null || file.indexOf('/') < 0 || f.getLineNumber() <= 0) continue; // the app's files are named by their path
                String[] parts = f.getClassName().split("\\$");
                String fn = parts.length > 1 ? clojure.lang.Compiler.demunge(parts[1]) : "";
                fn = fn.replaceAll("__\\d+$", "");
                found = file + ":" + f.getLineNumber() + (fn.isEmpty() || fn.startsWith("fn") || fn.startsWith("eval") ? "" : " in " + fn);
                break;
            }
        }
        return found;
    }
}
