(ns lyn.cli
  "The command `lynclj`."
  (:require [clojure.string :as str])
  (:import (dev.lyn LynConfig LynErrors$CompileError)
           (dev.lyn.cli LynCli)
           (java.nio.file Path Paths)))

(set! *warn-on-reflection* true)

(def usage "Lyn Clojure

  lynclj new NAME [--template=minimal|api|saas] [--ext=lclj]   a new app
  lynclj dev [DIR] [--port 8000]        the app, with every change on the page at once
  lynclj serve [DIR] [--port 8000]      the app as in production
  lynclj check [DIR]                    all errors, without a server
  lynclj build [DIR] [--out dist]       a folder that runs with Java alone
  lynclj compile FILE [--js]            what the compiler makes of a file
  lynclj list [DIR]                     pages, endpoints and server functions, and who may use them
  lynclj migrate[:status|:rollback]     the database
  lynclj make:page|component|migration NAME
  lynclj queue:work | schedule:run | schedule:work
  lynclj ui:list | ui:add NAME...
  lynclj lsp                            the language server, for editors
  lynclj version")

(defn- path ^Path [s] (Paths/get s (make-array String 0)))

(defn- compile-file [args]
  (let [js? (some #{"--js"} args)
        file (first (remove #(str/starts-with? % "--") args))]
    (if-not file
      (do (println "lynclj compile FILE [--js]") 1)
      (let [f (.normalize (.toAbsolutePath (path file)))
            root (loop [d (.getParent f)] (cond (nil? d) (.getParent f) (.exists (.toFile (.resolve d "lyn.json"))) d :else (recur (.getParent d))))
            project (doto (dev.lyn.LynProject. (LynConfig/load root)) (.load))
            ^dev.lyn.compiler.FileCompiler$CompiledFile cf (get (.compiledFiles project) f)]
        (if cf (println (if js? (str/join "\n" (remove empty? (vals (.jsComponents cf)))) (.hostCode cf))) (println "Not a source file of the app in" (str root)))
        (if cf 0 1)))))

(defn- lazily [ns-name fn-name & args] (require ns-name) (apply (ns-resolve ns-name fn-name) args))

(defn run [args]
  (let [[cmd & more] args]
    (try
      (case cmd
        (nil "help" "--help" "-h") (do (println usage) 0)
        "compile" (compile-file more)
        "new" (lazily 'lyn.make 'new-app more)
        ("make:page" "make:component" "make:migration") (lazily 'lyn.make 'make (subs cmd 5) more)
        "build" (lazily 'lyn.build 'build more)
        "lsp" (lazily 'lyn.lsp 'serve)
        (LynCli/run (into-array String args) System/out System/err))
      (catch LynErrors$CompileError e (binding [*out* *err*] (println (ex-message e))) 1)
      (catch clojure.lang.ExceptionInfo e (if (:lyn/say (ex-data e)) (do (binding [*out* *err*] (println (ex-message e))) 1) (throw e))))))
