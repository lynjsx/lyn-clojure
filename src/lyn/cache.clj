(ns lyn.cache
  "Values kept for a while. In .lynclj files it is there as `cache`."
  (:refer-clojure :exclude [get])
  (:import (dev.lyn.cache LynCache) (dev.lyn.clojure Wire)))
(set! *warn-on-reflection* true)
;; kept in the form that JSON and Redis can hold too, and read back as what it was
(defn get "What is kept under the key, or nil." [key] (Wire/decode (LynCache/get (str (symbol key)))))
(defn put! "Keeps a value, for so many seconds: (cache/put! \"rates\" rates 60)." ([key value] (put! key value nil)) ([key value seconds] (LynCache/put (str (symbol key)) (Wire/encode value) (when seconds (int seconds))) value))
(defn remember-with [key seconds f] (let [v (get key)] (if (some? v) v (put! key (f) seconds))))
(defmacro remember "What is kept under the key; when there is nothing, the forms work it out: (cache/remember \"rates\" 60 (load-rates))." [key seconds & body] `(remember-with ~key ~seconds (fn [] ~@body)))
(defn forget! [key] (LynCache/forget (str (symbol key))) nil)
(defn increment! "Adds to a number and gives the new one." ([key] (increment! key 1)) ([key by] (LynCache/increment (str (symbol key)) (long by) nil)))
