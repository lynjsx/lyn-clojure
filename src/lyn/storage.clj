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
