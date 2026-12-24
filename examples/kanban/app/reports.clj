(ns app.reports
  "What jobs and the schedule write."
  (:require [clojure.string :as str]
            [lyn.db :as db]))

(defn- cell
  "A cell that a spreadsheet would run as a formula gets an apostrophe."
  [v]
  (let [s (str v) s (if (re-find #"^[=+\-@\t\r]" s) (str "'" s) s)]
    (str "\"" (str/replace s "\"" "\"\"") "\"")))

(defn tasks-as-csv [project]
  (let [head [:code :title :status :priority :points :owner :due]
        rows (db/query "SELECT t.code, t.title, c.name AS status, t.priority, t.points, u.name AS owner, t.due
                        FROM tasks t JOIN columns c ON c.id = t.column_id JOIN projects p ON p.id = t.project_id LEFT JOIN users u ON u.id = t.owner_id
                        WHERE p.code = ? ORDER BY c.position, t.position" project)]
    (apply str (map #(str (str/join "," %) "\r\n") (cons (map name head) (map (fn [row] (map (comp cell row) head)) rows))))))

(defn snapshot!
  "How many points of a sprint are left today; one row a day."
  [sprint]
  (let [{:keys [total remaining]} (db/one "SELECT coalesce(sum(points), 0) AS total, coalesce(sum(CASE WHEN c.done = 0 THEN points END), 0) AS remaining
                                           FROM tasks t JOIN columns c ON c.id = t.column_id WHERE t.sprint_id = ?" sprint)]
    (db/execute! "INSERT INTO snapshots (sprint_id, day, remaining, total) VALUES (?, date('now'), ?, ?)
                  ON CONFLICT (sprint_id, day) DO UPDATE SET remaining = excluded.remaining, total = excluded.total" sprint remaining total)))
