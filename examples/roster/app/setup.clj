(ns app.setup
  "Runs once, before the first request: sessions, tables, who may do what, the job that fills open shifts."
  (:require [app.demo :as demo]
            [app.seed :as seed]
            [lyn.auth :as auth]
            [lyn.db :as db]
            [lyn.http :as http]
            [lyn.live :as live]
            [lyn.queue :as queue]
            [ui.lib.shifts :as shifts]))

(def labels
  {:shifts.claim "Take open shifts" :shifts.manage "Plan, move and publish shifts" :requests.send "Ask for a swap or time off"
   :requests.review "Decide about requests" :pay.view "See pay and budget" :admin.access "Open Lyn Admin"})

(def may
  (let [staff [:shifts.claim :requests.send]
        lead (into staff [:shifts.manage :requests.review :pay.view])]
    {"staff" staff "lead" lead "admin" (conj lead :admin.access)}))

(defn configure [app]
  (auth/sessions! app)
  ;; while developing, whoever opens the roster is Priya, until they choose somebody else
  (when (demo/developing?)
    (http/use! app (fn [_ next] (when-not (auth/signed-in?) (auth/login (db/find :users 1))) (next))))
  (seed/prepare!)

  (doseq [[key label] labels] (auth/permission! key label))
  (auth/permissions-of! (fn [user] (may (:role user))))

  (queue/job! :fill-open-shifts
    (fn [{:keys [week]}]
      (let [given (shifts/fill-open-shifts week (fn [done all] (queue/progress! (quot (* 100 done) all) (str done " of " all))))]
        (live/notify! "roster")
        {:given given}))))
