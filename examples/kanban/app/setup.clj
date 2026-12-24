(ns app.setup
  "Runs once, before the first request: sessions, tables, who may do what, jobs."
  (:require [app.demo :as demo]
            [app.reports :as reports]
            [app.seed :as seed]
            [clojure.string :as str]
            [lyn.auth :as auth]
            [lyn.db :as db]
            [lyn.http :as http]
            [lyn.queue :as queue]
            [lyn.schedule :as schedule]))

(def labels
  {:tasks.create "Add tasks" :tasks.edit "Move and edit tasks" :tasks.delete "Delete tasks" :sprints.manage "Start and finish sprints"
   :insights.view "See the numbers" :insights.export "Export tasks" :users.manage "Manage accounts" :admin.access "Open Lyn Admin"})

(def may
  (let [member [:tasks.create :tasks.edit :insights.view]
        lead (into member [:tasks.delete :sprints.manage :insights.export])]
    {"member" member "lead" lead "admin" (into lead [:users.manage :admin.access])}))

(defn configure [app]
  (auth/sessions! app)
  (seed/prepare!)
  ;; while developing, whoever opens the board is Maya, until they choose somebody else
  (when (demo/developing?)
    (http/use! app (fn [_ next] (when-not (auth/signed-in?) (auth/login (db/find :users 1))) (next))))

  (doseq [[key label] labels] (auth/permission! key label))
  (auth/permissions-of! (fn [user] (may (:role user))))

  (queue/job! :export-tasks
    (fn [{:keys [project]}]
      (queue/progress! 20 "Reading the tasks")
      (let [csv (reports/tasks-as-csv project)]
        (queue/progress! 90 "Writing the file")
        (db/insert! :exports {:project project :content csv})
        {:tasks (dec (count (str/split-lines csv)))})))
  (schedule/daily! :burndown "23:55" (fn [] (doseq [s (db/select :sprints {:status "active"})] (reports/snapshot! (:id s)))))
  (schedule/weekly! :tidy-exports 0 "04:10" (fn [] (db/execute! "DELETE FROM exports WHERE created_at < datetime('now', '-7 days')"))))
