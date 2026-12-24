package dev.lyn.compiler;

import dev.lyn.LynConfig;
import dev.lyn.compiler.Analyzer.Analysis;
import dev.lyn.compiler.FileCompiler.CompiledFile;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.ServiceLoader;

/** The compiler of the language this server runs: found with ServiceLoader, and absent in a built app. */
public interface HostCompiler {
    /** Components, functions and guards of one file, without a look at the others. */
    Analysis analyze(String source, String file);

    /** One file on its own, as the UI kit's check needs it. */
    CompiledFile compileOne(String source, String file);

    /**
     * The whole project. sources: the text of each source file by path; helpers: the app's own .clj files. The
     * namespaces are loaded, in the order in which they need each other, and only those that changed or need one that
     * did. With {@code check} nothing is loaded or run: the code is only compiled. {@code foreign}: somebody else's code.
     */
    Map<Path, CompiledFile> compile(LynConfig config, Map<Path, String> sources, Collection<Path> helpers, boolean check, boolean foreign);

    static HostCompiler find() {
        for (HostCompiler c : ServiceLoader.load(HostCompiler.class, HostCompiler.class.getClassLoader())) return c;
        return null;
    }

    static HostCompiler get() {
        HostCompiler c = find();
        if (c == null) throw new IllegalStateException("This app was built without the compiler: it runs what `lynclj build` made. Change the sources and build again");
        return c;
    }

}
