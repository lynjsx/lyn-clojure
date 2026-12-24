package dev.lyn.clojure;

import clojure.lang.RT;
import clojure.lang.Symbol;

/** The command: `lynclj dev`, `lynclj build` ... */
public final class Main {
    public static void main(String[] args) {
        if (args.length > 0 && (args[0].equals("version") || args[0].equals("--version") || args[0].equals("-v"))) {
            System.out.println("lyn-clojure " + dev.lyn.LynConfig.VERSION + " (Clojure " + RT.var("clojure.core", "clojure-version").invoke() + ", Java " + System.getProperty("java.version") + ")");
            return;
        }
        RT.var("clojure.core", "require").invoke(Symbol.intern("lyn.cli"));
        Object code = RT.var("lyn.cli", "run").invoke(args);
        System.out.flush();
        if (code instanceof Number && ((Number) code).intValue() != 0) System.exit(((Number) code).intValue());
        // threads of agents would keep the process
        if (!Boolean.getBoolean("lynclj.stay")) RT.var("clojure.core", "shutdown-agents").invoke();
    }
}
