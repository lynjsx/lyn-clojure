(ns lyn.build
  "`lynclj build`: a folder with one jar that runs with Java alone: no sources, and nothing of Lyn's compiler."
  (:require [clojure.string :as str]
            [lyn.compiler.project :as project])
  (:import (dev.lyn LynConfig LynProject)
           (java.io ByteArrayOutputStream File ObjectOutputStream)
           (java.nio.file CopyOption FileVisitOption Files LinkOption Path StandardCopyOption)
           (java.nio.file.attribute FileAttribute)
           (java.util.jar Attributes$Name JarEntry JarFile JarOutputStream Manifest)))

(set! *warn-on-reflection* true)

(defn- stop [& words] (throw (ex-info (apply str words) {:lyn/say true})))
(defn- dir? [^Path p] (Files/isDirectory p (make-array LinkOption 0)))
(defn- file? [^Path p] (Files/isRegularFile p (make-array LinkOption 0)))
(defn- make-dirs [^Path p] (Files/createDirectories p (make-array FileAttribute 0)))
(defn- copy [^Path from ^Path to] (Files/copy from to ^"[Ljava.nio.file.CopyOption;" (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))
(defn- walk [^Path p] (with-open [s (Files/walk p (make-array FileVisitOption 0))] (vec (sort (iterator-seq (.iterator s))))))
(defn- files-in [^Path p] (with-open [s (Files/list p)] (vec (iterator-seq (.iterator s)))))

(defn- delete-tree!
  "Deletes a folder that this build made. A link in it is deleted, not what it leads to."
  [^Path p]
  (when (Files/exists p (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
    (doseq [f (reverse (walk p))] (Files/delete f))))

(defn- wanted? [^String n]
  (not (or (str/ends-with? n "/") (= n "META-INF/MANIFEST.MF")
           (some #(str/starts-with? n %) ["lyn/compiler/" "lyn/cli" "lyn/make" "lyn/build" "lyn/lsp" "starters/" "dev/lyn/ui/components/" "META-INF/services/dev.lyn.compiler." "META-INF/maven/" "META-INF/leiningen/"])
           (re-find #"\.(clj|cljc|java|lynclj)$" n))))

(defn- jars
  "The class path: Lyn's own jar and Clojure's three, and what the app brings along."
  []
  (let [all (filter #(str/ends-with? % ".jar") (str/split (System/getProperty "java.class.path") (re-pattern (java.util.regex.Pattern/quote File/pathSeparator))))
        name-of #(.getName (File. ^String %))
        core? #(or (= "lynclj.jar" (name-of %)) (re-find #"^(clojure|spec\.alpha|core\.specs\.alpha)-[\d.]" (name-of %)))]
    [(filter core? all) (remove core? all)]))

(defn build-app [^Path dir ^Path out]
  (let [project (LynProject. (LynConfig/load dir))
        config (.config project)
        real #(.normalize (.toAbsolutePath ^Path %))
        ^Path target (real out)
        ^Path root (real (.root config))
        ^Path public (real (.publicDir config))
        ^Path rel-public (.relativize root public)
        inside? (fn [^Path a b] (.startsWith a ^Path (real b)))]
    (when (or (inside? root target) (some #(inside? target %) (.sourceDirs config)) (inside? target public) (inside? target (.resolve root "app")) (inside? target (.resolve root "database")))
      (stop "lynclj build can't write to " (str out) ": the app itself is there"))
    (when (and (Files/exists target (make-array LinkOption 0)) (or (not (dir? target)) (and (not (file? (.resolve target "app.jar"))) (seq (files-in target)))))
      (stop (str out) " has something else in it: lynclj build needs a folder of its own"))
    (.rebuild project)
    (let [built (.toBuilt project)
          classes (Files/createTempDirectory "lynclj-build-" (make-array FileAttribute 0))
          [own libraries] (jars)
          part (.resolve target "app.jar.part")
          names (java.util.HashSet.)
          manifest (doto (Manifest.) (-> .getMainAttributes (doto (.put Attributes$Name/MANIFEST_VERSION "1.0") (.put Attributes$Name/MAIN_CLASS "dev.lyn.clojure.App"))))]
      (try
        (project/compile-ahead! (str classes) (LynProject/migrationFiles config))
        (when (seq libraries) (.put (.getMainAttributes manifest) Attributes$Name/CLASS_PATH (str/join " " (map #(str "lib/" (.getName (File. ^String %))) libraries))))
        (make-dirs target)
        (with-open [jar (JarOutputStream. (Files/newOutputStream part (make-array java.nio.file.OpenOption 0)))]
          (let [add (fn [^String n ^bytes bytes]
                      (when (.add names n)
                        (.putNextEntry jar (doto (JarEntry. n) (.setTime 315619200000))) ; the same app is the same jar
                        (.write jar bytes)
                        (.closeEntry jar)))
                bytes-of (fn [f] (let [b (ByteArrayOutputStream.)] (f b) (.toByteArray b)))]
            (add "META-INF/MANIFEST.MF" (bytes-of #(.write manifest ^ByteArrayOutputStream %)))
            (add dev.lyn.clojure.App/INDEX (bytes-of #(with-open [o (ObjectOutputStream. %)] (.writeObject o built))))
            (doseq [^Path f (walk classes) :when (file? f)] (add (str/replace (str (.relativize classes f)) File/separator "/") (Files/readAllBytes f)))
            (doseq [^String j own]
              (with-open [source (JarFile. j)]
                (doseq [^JarEntry e (enumeration-seq (.entries source)) :when (wanted? (.getName e))]
                  (add (.getName e) (with-open [in (.getInputStream source e)] (.readAllBytes in))))))))
        (finally (delete-tree! classes) (.close project)))
      (Files/move part (.resolve target "app.jar") (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
      (delete-tree! (.resolve target "lib"))
      (when (seq libraries)
        (make-dirs (.resolve target "lib"))
        (doseq [^String l libraries :let [f (.toPath (File. l))]] (copy f (.resolve (.resolve target "lib") (.getFileName f)))))
      (let [json (.resolve root "lyn.json")] (when (file? json) (copy json (.resolve target "lyn.json"))))
      (when-not (str/starts-with? (str rel-public) "..") (delete-tree! (.resolve target rel-public)))
      (when (dir? public)
        (doseq [^Path f (walk public)
                :let [rel (.relativize public f) to (.resolve (.resolve target rel-public) rel)]
                :when (not (some #(let [n (str %)] (and (str/starts-with? n ".") (not= n ".well-known"))) (iterator-seq (.iterator rel))))]
          (if (dir? f) (make-dirs to) (copy f to))))
      target)))
