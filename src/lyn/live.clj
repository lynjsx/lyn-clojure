(ns lyn.live
  "Channels that pages follow with (live \"orders\" (list-orders)). In .lynclj files it is there as `channel`."
  (:import (dev.lyn.runtime LiveHub)))
(set! *warn-on-reflection* true)
(defn notify! "Tells every page that follows the channel to ask again." ([channel] (notify! channel nil)) ([channel payload] (.notify (LiveHub/global) (str (symbol channel)) (dev.lyn.clojure.Wire/plain payload)) nil))
(defn allow! "Channels that pages may follow, in app/setup.clj: (channel/allow! \"orders\" \"room-*\")." [& channels] (.allow (LiveHub/global) (into-array String (map #(str (symbol %)) channels))) nil)
(defn authorize! "Who may follow which channel: (channel/authorize! (fn [channel user] ...))." [allowed?]
  (.authorize (LiveHub/global) (reify java.util.function.BiPredicate (test [_ c u] (boolean (allowed? c (dev.lyn.clojure.Wire/own u)))))) nil)
