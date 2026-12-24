# Studio and Admin

## Lyn Studio

While you develop, http://127.0.0.1:8080/_lyn/studio shows the app from inside: pages, endpoints and server functions
with their guards, a graph of the components, the tables of the database, migrations, jobs, the schedule, mails, live
events, and the last requests with their queries. It answers this computer only, and in production there is none.

## Lyn Admin

`^{:admin {...}}` on a function makes a panel at `/_lyn/admin`.

```clojure
;; ui/api/admin.lynclj
(ns ui.api.admin)

(def stock (atom {"Assam" 10 "Sencha" 8}))

(defn ^{:admin {:group "Shop" :type :stats :title "Stock" :order 1}} stock-numbers []
  {"Teas" (count @stock) "Pieces" (reduce + (vals @stock))})

(defn ^{:admin {:group "Shop" :type :table :title "Teas" :order 2}} stock-table
  ([] (stock-table ""))
  ([search] (for [[name pieces] @stock :when (str/includes? name search)] {:name name :pieces pieces})))

(defn ^{:admin {:group "Shop" :type :form :title "Restock" :order 3
                :fields {:tea {:options ["Assam" "Sencha"]} :pieces {:min 1 :max 100}}}}
  restock [tea ^long pieces]
  (when-not (@stock tea) (fail! 404 (str "There is no " tea ".")))
  (str tea ": " (get (swap! stock update tea + pieces) tea)))
```

The types are `:stats`, `:table`, `:chart`, `:log`, `:detail`, `:form`, `:action`, `:import` and `:custom`. Parameters become
fields. Without an address or `^:rpc` such a function can't be called from outside; only Lyn Admin calls it.

In production Lyn Admin is off until the app says who may open it. In `app/setup.clj`, with a gate for the ability as in
[Signing in](auth-and-middleware.md):

```clojure
;; app/setup.clj
(ns app.setup
  (:require [lyn.admin :as admin]
            [lyn.auth :as auth]))

(defn configure [app]
  (auth/sessions! app)
  (auth/gate! :admin (fn [user] (= "admin" (:role user))))
  (admin/open! app {:ability :admin :title "Tea shop"}))
```

With `:ability` you have to sign in while developing too. Its **Docs** tab describes everything else: icons, forms, CSV
import, roles and permissions.
