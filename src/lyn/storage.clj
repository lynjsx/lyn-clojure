(ns lyn.storage
  "Files that the app keeps. In .lynclj files it is there as `storage`."
  (:refer-clojure :exclude [get])
  (:import (dev.lyn.storage LynStorage LynStorage$Disk LynStorage$LocalDisk) (java.nio.file Paths)))
(set! *warn-on-reflection* true)
(defn disk ^LynStorage$Disk [name] (LynStorage/disk (str (symbol name))))
(defn local! "A folder as a disk: (storage/local! :uploads \"storage/uploads\" \"/files\")." [name folder prefix]
  (LynStorage/register (str (symbol name)) (LynStorage$LocalDisk. (Paths/get folder (make-array String 0)) prefix)) nil)
(defn put! [name key ^bytes content] (.put (disk name) ^String key content))
(defn get ^bytes [name key] (.get (disk name) key))
(defn delete! [name key] (.delete (disk name) key))
(defn url [name key] (.url ^LynStorage$LocalDisk (disk name) ^String key))
(defn accept!
  "An uploaded file when it is what it should be, and a 422 otherwise: (storage/accept! file {:max 2000000 :types
  [\"image/png\"]}). It looks at what the file is, not at what it is called."
  ^dev.lyn.http.UploadedFile [^dev.lyn.http.UploadedFile file {:keys [max types]}]
  (when (nil? file) (throw (dev.lyn.LynErrors$HttpError. "Choose a file." 422)))
  (.validate file (long (or max 5000000)) (into-array String types)))
(defn safe-name "A random name with the right ending, for an uploaded file. Never use the name that the visitor's computer gave." [^dev.lyn.http.UploadedFile file] (.safeName file))
(defn signed-url "A link that works for so many seconds, for everybody who has it." [name key seconds] (LynStorage/signedUrl (str (symbol name)) key (long seconds)))
