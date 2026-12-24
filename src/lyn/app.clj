(ns lyn.app
  "What a namespace of a .lynclj file begins with."
  (:require [lyn.core] [lyn.browser] [lyn.page] [lyn.db] [lyn.auth] [lyn.live] [lyn.cache] [lyn.queue] [lyn.schedule] [lyn.mail] [lyn.storage] [lyn.env] [lyn.http] [lyn.admin]))

(def aliases '{db lyn.db, auth lyn.auth, page lyn.page, browser lyn.browser, channel lyn.live, cache lyn.cache, queue lyn.queue, schedule lyn.schedule, mail lyn.mail, storage lyn.storage, env lyn.env, http lyn.http, admin lyn.admin, str clojure.string})
(def names '[state context live call call! raw-html permitted? defcomponent fail! validate])

(defn begin!
  "Gives the current namespace the names of lyn.core and the aliases, except those that it has for something of its own."
  [own]
  (require 'clojure.string)
  (let [n *ns* own (set own) there (ns-map n)]
    (refer 'lyn.core :only (vec (remove #(or (own %) (when-let [v (there %)] (not= "lyn.core" (str (.name (.ns ^clojure.lang.Var v)))))) names)))
    (doseq [[a target] aliases :when (not (get (ns-aliases n) a))] (alias a target))))
