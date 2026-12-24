(ns lyn.make
  "`lynclj new` and `lynclj make:...`: files that compile as they are. The starters are real files, in src/resources/starters."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [lyn.compiler.project :as project])
  (:import (dev.lyn LynConfig)
           (dev.lyn.compiler SourceFile)
           (dev.lyn.json LynJson)
           (java.nio.file Files LinkOption OpenOption Path Paths StandardOpenOption)
           (java.nio.file.attribute FileAttribute PosixFilePermissions)
           (java.time ZoneOffset ZonedDateTime)
           (java.time.format DateTimeFormatter)))

(set! *warn-on-reflection* true)

(defn- stop [& words] (throw (ex-info (apply str words) {:lyn/say true})))
(def ^:private no-links (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
(defn- there? [^Path p] (Files/exists p no-links))
(defn- write-new! [^Path file ^String text]
  (Files/createDirectories (.getParent file) (make-array FileAttribute 0))
  (Files/writeString file text (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE])))

(def starters
  {"minimal" ["app/setup.clj" "ui/pages/layout.lynclj" "ui/pages/index.lynclj"]
   "api" ["app/setup.clj" "ui/api/items.lynclj"]
   "default" ["app/setup.clj" "ui/pages/layout.lynclj" "ui/pages/index.lynclj" "ui/pages/login.lynclj" "ui/pages/dashboard.lynclj" "ui/pages/not_found.lynclj" "ui/components/Greeting.lynclj" "public/style.css"]
   "saas" ["ui/pages/projects.lynclj" "ui/pages/settings.lynclj"]})

(defn- title-of
  "\"my-shop\" is \"My Shop\"."
  [folder]
  (let [words (remove str/blank? (str/split folder #"[-_. ]+"))]
    (if (seq words) (str/join " " (map #(str (str/upper-case (subs % 0 1)) (subs % 1)) words)) "Lyn App")))

(defn- secret-key [] (let [b (byte-array 32)] (.nextBytes (java.security.SecureRandom.) b) (apply str (map #(format "%02x" %) b))))

(defn- write-secret!
  "Readable by its owner only, from its first byte on."
  [^Path file ^String text]
  (if (contains? (set (.supportedFileAttributeViews (.getFileSystem file))) "posix")
    (Files/createFile file (into-array FileAttribute [(PosixFilePermissions/asFileAttribute (PosixFilePermissions/fromString "rw-------"))]))
    (Files/createFile file (make-array FileAttribute 0)))
  (Files/writeString file text (make-array OpenOption 0)))

(defn new-app [^String folder preset ext]
  (when-not (starters preset) (stop "There is no starter \"" preset "\": default, minimal, api or saas"))
  (when-not (.contains SourceFile/EXTENSIONS ext) (stop "--ext is " (str/join " or " SourceFile/EXTENSIONS) ", not " ext))
  (let [dir (.normalize (.toAbsolutePath (Paths/get folder (make-array String 0))))
        f (.toFile dir)
        _ (when (and (there? dir) (or (not (.isDirectory f)) (seq (remove #{".git" ".DS_Store"} (.list f))))) (stop folder " isn't empty: a new app needs a folder of its own"))
        title (title-of (str (.getFileName dir)))
        saas (= preset "saas")
        text (fn [starter file]
               (-> (slurp (io/resource (str "starters/" starter "/" file)))
                   (str/replace "%EXT%" ext)
                   (str/replace "%TITLE%" (pr-str title))
                   (str/replace ";; %TABLES%\n" (if saas "(db/execute! \"CREATE TABLE IF NOT EXISTS projects (\n    id INTEGER PRIMARY KEY AUTOINCREMENT, user_id INTEGER NOT NULL REFERENCES users(id), name TEXT NOT NULL,\n    plan TEXT NOT NULL DEFAULT 'free')\")\n" ""))
                   (str/replace "%LINKS%" (if saas "      <p><a href=\"/projects\">Projects</a> <a href=\"/settings\">Settings</a></p>\n" ""))))
        files (into {} (for [starter (if saas ["default" "saas"] [preset]) file (starters starter)] [(str/replace file #"\.lynclj$" (str "." ext)) (text starter file)]))
        files (assoc files
                     "lyn.json" (str "{\n  \"name\": " (LynJson/quote title) ",\n  \"sources\": [\"ui\"],\n  \"pages\": " (if (= preset "api") "false" "\"ui/pages\"") ",\n  \"components\": \"ui/components\",\n  \"extension\": \"" ext
                                     "\",\n  \"public\": \"public\",\n  \"cache\": \".lyn-cache\",\n  \"navigation\": \"spa\",\n" (if (#{"default" "saas"} preset) "  \"login_path\": \"/login\",\n" "")
                                     "  \"bootstrap\": \"app/setup.clj\",\n  \"database\": \"database/app.sqlite\",\n  \"migrations\": \"database/migrations\",\n  \"port\": 8080\n}\n")
                     ".gitignore" ".env\n/.lyn-cache/\n/.lyn-queue/\n/storage/\n/database/*.sqlite*\n/dist/\n")
        files (into files (for [d (cond-> ["public" "database/migrations"] (not= preset "api") (conj "ui/components")) :when (not-any? #(str/starts-with? % (str d "/")) (keys files))] [(str d "/.gitkeep") ""]))]
    (doseq [[^String file text] files] (write-new! (.resolve dir file) text))
    (write-secret! (.resolve dir ".env") (str "APP_NAME=" (LynJson/quote title) "\nAPP_ENV=local\n# Signs sessions. Every place where the app runs has its own\nAPP_KEY=" (secret-key) "\n"))
    dir))

;; ------------------------------------------------------------------------------------------------

(def kinds ["page" "component" "endpoint" "migration" "job" "middleware"])

(defn- pascal [s]
  (let [n (apply str (map #(str (str/upper-case (subs % 0 1)) (subs % 1)) (remove str/blank? (str/split s #"[^A-Za-z0-9]+"))))]
    (cond (= "" n) "Home" (re-find #"^\d" n) (str "P" n) :else n)))
(defn- kebab [s] (str/lower-case (str/replace s #"([a-z0-9])([A-Z])" "$1-$2")))

(defn- named! [kind name pattern like] (when-not (re-matches pattern name) (stop "lynclj make:" kind " takes a name such as " like)) name)

(defn- relative [^LynConfig cfg ^Path file] (str/replace (str (.relativize (.normalize (.toAbsolutePath (.root cfg))) (.normalize (.toAbsolutePath file)))) "\\" "/"))
(defn- ns-of [cfg file] (project/derived-ns (relative cfg file)))

(defn make
  "Writes one file that compiles as it is, and gives it and what to do next. A file that is there already stays."
  [kind ^String name ^Path dir]
  (when-not (.isFile (.toFile (.resolve dir "lyn.json"))) (stop "There is no lyn.json in " (str dir) ": lynclj make:" kind " NAME [dir]"))
  (let [cfg (LynConfig/load dir)
        ext (.extension cfg)
        app (.resolve (.root cfg) "app")
        [^Path file text hint]
        (case kind
          "page"
          (let [route (str/replace name #"^/+|/+$" "")
                _ (when (or (not (re-matches #"[a-z0-9_\-\[\]/.]+" route)) (some #{"" "." ".."} (str/split route #"/" -1))) (stop "lynclj make:page takes a path such as about, users/[id] or blog/[...slug]"))
                pages (or (.pagesDir cfg) (stop "lyn.json says \"pages\": false: pages are the ones with ^{:page \"/...\"} here"))
                params (map second (re-seq #"\[(?:\.\.\.)?([a-zA-Z_][a-zA-Z0-9_-]*)\]" route))
                comp (let [p (pascal route)] (if (#{"Page"} p) "PageView" p))
                file (SourceFile/target pages route ext)]
            [file (str "(ns " (ns-of cfg file) ")\n\n(defcomponent " comp " [" (str/join " " params) "]\n  (page/title! \"" comp "\")\n  <section>\n    <h1>" comp "</h1>\n"
                       (apply str (map #(str "    <p>" % ": {" % "}</p>\n") params)) "  </section>)\n") nil])
          "component"
          (let [file (SourceFile/target (.componentsDir cfg) (named! kind name #"[A-Z][A-Za-z0-9]*" "UserCard") ext)]
            [file (str "(ns " (project/derived-ns (str/replace (relative cfg file) name (kebab name))) ")\n\n(defcomponent " name " [title children]\n  <section class=\"" (kebab name) "\">\n    <h2>{title}</h2>\n    {children}\n  </section>)\n") nil])
          "endpoint"
          (let [file (SourceFile/target (.resolve (.uiDir cfg) "api") (named! kind name #"[a-z][a-z0-9_-]*" "reports") ext)]
            [file (str "(ns " (ns-of cfg file) ")\n\n(defn ^{:get \"/api/" name "\"} ^:auth list-" name " []\n  {:items []})\n\n(defn ^{:post \"/api/" name "\"} ^:auth create-" name " [request]\n"
                       "  (let [{:keys [name]} (validate (http/body request) {:name \"required|string|max:120\"})]\n    {:ok true :name name}))\n")
             "Both are for people who are signed in; ^:public instead of ^:auth opens one to everybody"])
          "job"
          (let [job (kebab (named! kind name #"[A-Za-z][A-Za-z0-9-]*" "send-report"))]
            [(.resolve app (str (str/replace job "-" "_") ".clj"))
             (str "(ns app." job "\n  \"The queue's job :" job ": (" job "/later! {:id 1}) has it done by the queue worker.\"\n  (:require [lyn.queue :as queue]))\n\n"
                  "(defn- run [payload]\n  (queue/progress! 100 \"done\")\n  nil)\n\n(defn register! [] (queue/job! :" job " run))\n\n(defn later! [payload] (queue/dispatch! :" job " payload))\n")
             (str "Add (" job "/register!) to configure in app/setup.clj, and [app." job " :as " job "] to its :require")])
          "middleware"
          (let [n (kebab (named! kind name #"[A-Za-z][A-Za-z0-9-]*" "audit"))]
            [(.resolve app (str (str/replace n "-" "_") ".clj"))
             (str "(ns app." n ")\n\n(defn " n "\n  \"Runs around a request: what it returns is the answer.\"\n  [request next]\n  (next))\n")
             (str "In configure of app/setup.clj: (http/use! app " n "/" n ") for every request")])
          "migration"
          (let [_ (named! kind name #"[a-z][a-z0-9_]*" "create_notes or add_done_to_notes")
                folder (.migrationsDir cfg)
                _ (when (some #(str/ends-with? % (str "_" name ".clj")) (.list (.toFile folder))) (stop "There is a migration called " name " already"))
                stamp (.format (ZonedDateTime/now ZoneOffset/UTC) (DateTimeFormatter/ofPattern "yyyyMMddHHmmss"))
                file (.resolve folder (str "M" stamp "_" name ".clj"))
                [_ column on] (re-matches #"add_([a-z0-9_]+)_to_([a-z0-9_]+)" name)
                table (or on (second (re-matches #"create_([a-z0-9_]+?)(?:_table)?" name)) name)]
            [file (str "(ns database.migrations." (str/replace (str "M" stamp "_" name) "_" "-") "\n  (:require [lyn.db :as db]))\n\n"
                       (if on
                         (str "(defn up []\n  (db/change-table! :" table " [[:" column " :string :null]]))\n\n(defn down []\n  (db/execute! \"ALTER TABLE " table " DROP COLUMN " column "\"))\n")
                         (str "(defn up []\n  (db/create-table! :" table "\n    [[:id :id]\n     [:title :string]\n     :timestamps]))\n\n(defn down []\n  (db/drop-table! :" table "))\n")))
             "Run it with: lynclj migrate"])
          (stop "There is no make:" kind ". There is " (str/join ", " (map #(str "make:" %) kinds))))]
    (when (there? file) (stop (str file) " is there already: nothing written"))
    (write-new! file text)
    [file hint]))
