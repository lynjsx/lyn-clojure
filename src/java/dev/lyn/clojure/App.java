package dev.lyn.clojure;

import clojure.lang.RT;
import dev.lyn.LynConfig;
import dev.lyn.LynProject;
import dev.lyn.auth.LynAuth;
import dev.lyn.cli.LynCli;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.nio.file.Paths;
import java.util.*;

/** What `lynclj build` made: java -jar app.jar [serve|migrate|...] [--port 8080]. Its files are where the jar is. */
public final class App {
    public static final String INDEX = "META-INF/lynclj/app";
    private static final List<String> COMMANDS = Arrays.asList("serve", "migrate", "migrate:status", "migrate:rollback", "queue:work", "schedule:run", "schedule:work");

    /** Only our own classes and collections are read. */
    static LynProject.Built load() throws Exception {
        try (InputStream in = App.class.getResourceAsStream("/" + INDEX)) {
            if (in == null) throw new IllegalStateException("This jar has no app in it: lynclj build makes one");
            ObjectInputStream o = new ObjectInputStream(new BufferedInputStream(in));
            o.setObjectInputFilter(ObjectInputFilter.Config.createFilter("dev.lyn.**;java.util.*;java.lang.*;clojure.lang.*;!*"));
            return (LynProject.Built) o.readObject();
        }
    }

    public static void main(String[] args) {
        int code;
        try {
            String command = args.length > 0 && !args[0].startsWith("-") ? args[0] : null;
            if (command != null && !COMMANDS.contains(command)) throw new IllegalArgumentException("Not a command: " + command + ". There is " + String.join(", ", COMMANDS));
            LynProject.useBuilt(load());
            LynConfig.markProduction();
            String root = System.getenv("LYN_APP_DIR");
            if (root == null || root.trim().isEmpty()) root = new File(App.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
            LynConfig.load(Paths.get(root)); // reads .env, when there is one beside the jar
            LynAuth.secret();
            RT.var("clojure.core", "require"); // Clojure itself, before threads ask for it side by side
            List<String> all = new ArrayList<>(Arrays.asList(command == null ? "serve" : command, root));
            for (String a : command == null ? Arrays.asList(args) : Arrays.asList(args).subList(1, args.length)) {
                if (!a.startsWith("-") && !all.get(all.size() - 1).startsWith("--")) throw new IllegalArgumentException("What is " + a + " for? The app is the one in this jar");
                all.add(a);
            }
            code = LynCli.run(all.toArray(new String[0]), System.out, System.err);
        } catch (Exception | LinkageError e) {
            System.err.println(e.getMessage() == null ? e.toString() : e.getMessage());
            code = 1;
        }
        System.exit(code);
    }
}
