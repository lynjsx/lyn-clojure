(ns lyn.cli
  "The command `lynclj`."
  (:require [clojure.string :as str])
  (:import (dev.lyn LynConfig LynErrors$CompileError LynProject LynProject$AdminFnEntry LynProject$CompEntry LynProject$EndpointRoute LynProject$PageRoute)
           (dev.lyn.cli LynCli)
           (dev.lyn.compiler Analyzer$AuthAnn Analyzer$PermissionAnn FileCompiler$CompiledFile JsEmitter$CompMeta)
           (dev.lyn.json LynJson)
           (dev.lyn.runtime ServerRegistry$Entry)
           (java.io File)
           (java.nio.file Files LinkOption Path Paths)))

(set! *warn-on-reflection* true)

(def usage (str "Lyn Clojure " LynConfig/VERSION ", incubating: early, not security-reviewed, may change

Usage: lynclj <command> [options]

  new <dir> [--minimal|--api|--saas]  Make a new app (--ext=lclj: its files end in .lclj)
  dev [dir] [--port=8080]             Serve the app with Studio; a change is on the page a moment later
  serve [dir] [--port=8080] [--prod]  The same; --prod: as in production (--host=127.0.0.1 --no-worker
                                      --service --split=name=url,...)
  check [dir] [--format=json|github]  Compile everything and tell what is wrong
  build [dir] [--out=dist]            Make a folder that runs with java alone: java -jar dist/app.jar
  list [dir] [--json]                 Pages, endpoints and server functions, and who may use them
  compile <file.lynclj> [--js]        Print the Clojure, or the JavaScript, that a file becomes
  make:page about [dir]               Write a file that compiles as it is; also make:component,
                                      make:endpoint, make:migration, make:job, make:middleware
  migrate [dir]                       Run the migrations that haven't run
  migrate:rollback [dir] [--step=1]   Take the last ones back
  migrate:status [dir]                List them
  queue:work [dir] [--once]           Do the jobs in the queue
  schedule:run [dir]                  Run the tasks that are due (call it each minute)
  schedule:work [dir]                 Run them each minute, until it is stopped
  split:plan [dir]                    Which functions --split moves to a process of their own
  ui:list, ui:add <Name> [dir]        The ready-made components; copy one into the app (--all --force)
  ui:crud <Name> [dir]                A page that lists, edits and deletes a table's rows
                                      (--fields=title:string,price:float --auth --virtual --force)
  ui:export <file>, ui:install <file> A component as one .lyn-ui.json file, and back
  clear [dir]                         Empty the cache folder
  lsp                                 The language server, over stdin and stdout
  version, help"))

(defn- stop [& words] (throw (ex-info (apply str words) {:lyn/say true})))
(defn- path ^Path [s] (Paths/get s (make-array String 0)))
(defn- dir? [^Path p] (Files/isDirectory p (make-array LinkOption 0)))
(defn- lazily [ns-name fn-name & args] (require ns-name) (apply (ns-resolve ns-name fn-name) args))

;; What a command understands. Anything else is an error, not something to pass over.
(def ^:private commands
  (let [serve {:values #{"--port" "--host" "--split" "--split-port"} :flags #{"--prod" "--service" "--no-worker"}}]
    (into {"new" {:values #{"--preset" "--ext"} :flags #{"--minimal" "--api" "--saas"}}
           "serve" serve, "dev" serve, "check" {:values #{"--format"}}, "build" {:values #{"--out"}}
           "list" {:flags #{"--json"}}, "routes" {:flags #{"--json"}}, "compile" {:flags #{"--js"}}, "clear" {}
           "migrate" {:values #{"--connection"}}, "migrate:status" {:values #{"--connection"}}, "migrate:rollback" {:values #{"--connection" "--step"}}
           "queue:work" {:values #{"--dir"} :flags #{"--once"}}, "schedule:run" {:values #{"--studio"}}, "schedule:work" {}, "split:plan" {:flags #{"--json"}}
           "ui:list" {}, "ui:add" {:values #{"--branch"} :flags #{"--all" "--force"} :names 2}, "ui:crud" {:values #{"--fields"} :flags #{"--virtual" "--auth" "--force"} :names 2}
           "ui:export" {:values #{"--out" "--name" "--version" "--author" "--description" "--license" "--tags"}}, "ui:install" {:flags #{"--force"} :names 2}
           "lsp" {:names 0}}
          (for [k ["page" "component" "endpoint" "migration" "job" "middleware"]] [(str "make:" k) {:names 2}]))))

(defn- parse
  "[names options]: an option is a map entry from its name to its value, or to true. `--port 80` is `--port=80`."
  [command args]
  (let [{:keys [values flags names] :or {values #{} flags #{} names 1}} (commands command)]
    (loop [[a & more] args, found [], options {}]
      (cond
        (nil? a) [found options]
        (not (str/starts-with? a "-")) (if (= names (count found)) (stop "lynclj " command ": what is " a " for?") (recur more (conj found a) options))
        :else
        (let [[n v] (str/split a #"=" 2)]
          (cond
            (flags n) (if v (stop n " takes no value") (recur more found (assoc options n true)))
            (not (values n)) (stop "lynclj " command " has no option " n (when-let [all (seq (sort (concat values flags)))] (str ". It has " (str/join ", " all))))
            v (recur more found (assoc options n v))
            (= n "--split") (if (and more (not (str/starts-with? (first more) "-")) (or (str/includes? (first more) "=") (not (dir? (path (first more))))))
                              (recur (rest more) found (assoc options n (first more))) (recur more found (assoc options n true)))
            (empty? more) (stop n " needs a value")
            :else (recur (rest more) found (assoc options n (first more)))))))))

(defn- folder ^Path [name]
  (let [p (path (or name "."))]
    (when-not (dir? p) (stop "There is no folder " name))
    (.normalize (.toAbsolutePath p))))

(defn- compile-file [^String file js?]
  (let [f (.normalize (.toAbsolutePath (path file)))
        _ (when-not (.isFile (.toFile f)) (stop "There is no file " file))
        root (loop [d (.getParent f)] (cond (nil? d) (.getParent f) (.exists (.toFile (.resolve d "lyn.json"))) d :else (recur (.getParent d))))
        project (doto (LynProject. (LynConfig/load root)) .load)
        ^FileCompiler$CompiledFile cf (or (get (.compiledFiles project) f) (stop file " isn't a source file of the app in " (str root)))]
    (cond
      (not js?) (println (.hostCode cf))
      (every? empty? (vals (.jsComponents cf))) (println "// No JavaScript: nothing in this file has state or handlers")
      :else (doseq [[n code] (.jsComponents cf) :when (seq code)] (println (str "// " n " (needs " (str/join ", " (.modules ^JsEmitter$CompMeta (get (.meta cf) n))) ")\n" code))))
    0))

(defn access-of [^Analyzer$AuthAnn auth permissions middleware where]
  (let [out (concat (when where [where])
                    (when auth [(if (empty? (.ability auth)) "signed in" (str "ability " (.ability auth)))])
                    (map #(str "permission " (.key ^Analyzer$PermissionAnn %)) permissions)
                    (map #(str "middleware " %) middleware))]
    (if (seq out) (str/join ", " out) "everybody")))

(defn- list-app
  "Pages, endpoints and server functions, with who may use them."
  [^Path dir json?]
  (let [p (LynProject/fromDir dir)
        columns [:kind :name :method :address :access :file]
        row (fn [kind name method address access file] (zipmap columns [kind name method address access (.displayPath p (path file))]))
        parts (.components p)
        called (set (.browserCalled (.serverRegistry p)))
        pages (.pageRoutes p)
        rows (concat
               (for [^LynProject$PageRoute r pages
                     ;; a layout's guard is one of the page's too
                     :let [who (distinct (remove #{"everybody"} (for [n (conj (vec (.layouts r)) (.comp r)) :let [^LynProject$CompEntry c (get parts n)] :when c] (access-of (.auth c) (.permissions c) (.middleware c) nil))))]]
                 (row "page" (.comp r) "GET" (.pattern r) (if (seq who) (str/join ", " who) "everybody") (str (.file r))))
               (for [^LynProject$EndpointRoute e (.endpoints p)] (row "endpoint" (.name e) (str/join "," (.methods e)) (.pattern e) (access-of (.auth e) (.permissions e) (.middleware e) nil) (str (.file e))))
               (for [^ServerRegistry$Entry f (.browserCalled (.serverRegistry p))] (row "function" (.name f) "POST" "" (access-of (.auth f) (.permissions f) (.middleware f) nil) (str (.file f))))
               (for [^LynProject$AdminFnEntry f (.adminOnlyFunctions p)] (row "function" (.name f) "" "" (access-of (.auth f) (.permissions f) (.middleware f) "Lyn Admin") (str (.file f))))
               (for [^ServerRegistry$Entry f (.all (.serverRegistry p)) :when (not (called f))] (row "server" (.name f) "" "" (if (.service f) (str "service " (.service f)) "the server's own code") (str (.file f))))
               (for [^LynProject$CompEntry c (vals parts) :when (not-any? #(= (.name c) (.comp ^LynProject$PageRoute %)) pages)]
                 (row "component" (.name c) "" "" (let [a (access-of (.auth c) (.permissions c) (.middleware c) nil)] (if (= a "everybody") "" a)) (str (.file c)))))]
    (if json?
      (println (LynJson/stringify (vec (for [r rows] (java.util.LinkedHashMap. ^java.util.Map (into (array-map) (for [c columns] [(name c) (r c)])))))))
      (let [width (into {} (for [c columns] [c (reduce max 0 (map #(count (c %)) rows))]))]
        (doseq [r rows] (println (str/trimr (str/join "  " (for [c columns] (str (r c) (apply str (repeat (- (width c) (count (c r))) " "))))))))))
    0))

(defn- only-a-cache!
  "\"cache\" in lyn.json may be any folder: what clear empties holds nothing else of the app."
  [^Path dir]
  (let [cfg (LynConfig/load dir)
        real #(.normalize (.toAbsolutePath ^Path %))
        ^Path root (real (.root cfg)) ^Path cache (real (.cacheDir cfg))
        kept (concat (map #(.resolve root ^String %) ["lyn.json" "app" "database" "storage" "ui" "public" ".git"]) (map real [(.uiDir cfg) (.publicDir cfg)]))]
    (when (or (not (.startsWith cache root)) (some (fn [^Path k] (or (.startsWith k cache) (.startsWith cache k))) kept))
      (stop "The cache folder of lyn.json, " (str cache) ", isn't only a cache: nothing was deleted"))))

(defn- dispatch [command args]
  (let [[names options] (parse command args)
        dir (first names)
        server (fn [] (LynCli/run (into-array String (concat [command] names (map (fn [[k v]] (if (true? v) k (str k "=" v))) options))) System/out System/err))]
    (cond
      (= command "new")
      (let [name (or dir (stop "lynclj new needs a name: lynclj new my-app"))
            given (filter #(options (str "--" %)) ["minimal" "api" "saas"])
            _ (when (next given) (stop "One starter at a time: " (str/join " or " (map #(str "--" %) given))))
            preset (or (first given) (options "--preset") "default")
            made (lazily 'lyn.make 'new-app name preset (str/replace (options "--ext" (first dev.lyn.compiler.SourceFile/EXTENSIONS)) #"^\." ""))]
        (println (str "Made a new app (" preset ") in " made ". Next: lynclj dev " name))
        0)
      (str/starts-with? command "make:")
      (let [[file hint] (lazily 'lyn.make 'make (subs command 5) (or dir (stop "lynclj " command " needs a name")) (folder (second names)))]
        (println (str "Made " file))
        (when hint (println hint))
        0)
      (= command "compile") (compile-file (or dir (stop "lynclj compile needs a file: lynclj compile ui/pages/index.lynclj")) (options "--js"))
      (#{"list" "routes"} command) (list-app (folder dir) (options "--json"))
      (= command "build")
      (let [from (folder dir) out (if-let [o (options "--out")] (path o) (.resolve from "dist"))]
        (lazily 'lyn.build 'build-app from out)
        (println (str "Built " out ". Start it with: java -jar " (.resolve ^Path out "app.jar") " --port 8080 (it needs an APP_KEY)"))
        0)
      (= command "lsp") (lazily 'lyn.lsp 'serve)
      (str/starts-with? command "ui:") (server)
      :else (do (folder dir) (when (= command "clear") (only-a-cache! (folder dir))) (server)))))

(defn- words [^Throwable e]
  (cond (instance? java.nio.file.AccessDeniedException e) (str "No permission: " (ex-message e))
        (instance? java.nio.file.NoSuchFileException e) (str "There is no " (ex-message e))
        :else (or (ex-message e) (str e))))

(defn run [args]
  (let [[command & args] args]
    (try
      (cond
        (or (contains? #{nil "help" "--help" "-h"} command) (some #{"--help" "-h"} args)) (do (println usage) 0)
        (commands command) (dispatch command args)
        (str/starts-with? command "make:") (stop "There is no " command ". There is " (str/join ", " (sort (filter #(str/starts-with? % "make:") (keys commands)))))
        :else (stop "lynclj has no command " command ": see lynclj help"))
      (catch LynErrors$CompileError e (binding [*out* *err*] (println (ex-message e))) 1)
      (catch Exception e
        (when (and (System/getenv "LYNCLJ_TRACE")) (.printStackTrace e))
        (binding [*out* *err*] (println (words e))) 1))))
