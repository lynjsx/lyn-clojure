(ns app.seed
  "The tables, and what is in them the first time."
  (:require [app.demo :as demo]
            [clojure.string :as str]
            [lyn.auth :as auth]
            [lyn.db :as db])
  (:import (java.time LocalDate)
           (java.util UUID)))

(def tables
  ["CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE,
      password TEXT NOT NULL, role TEXT NOT NULL, title TEXT NOT NULL, color TEXT NOT NULL, capacity INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS projects (id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL, about TEXT NOT NULL,
      color TEXT NOT NULL, next_number INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS columns (id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER NOT NULL, name TEXT NOT NULL, color TEXT NOT NULL,
      most INTEGER NOT NULL, position INTEGER NOT NULL, done INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS sprints (id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER NOT NULL, name TEXT NOT NULL, goal TEXT NOT NULL,
      starts TEXT NOT NULL, ends TEXT NOT NULL, status TEXT NOT NULL)"
   "CREATE TABLE IF NOT EXISTS tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER NOT NULL, column_id INTEGER NOT NULL, sprint_id INTEGER,
      code TEXT NOT NULL UNIQUE, title TEXT NOT NULL, about TEXT NOT NULL DEFAULT '', priority TEXT NOT NULL, kind TEXT NOT NULL, points INTEGER NOT NULL,
      owner_id INTEGER, due TEXT, position INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS comments (id INTEGER PRIMARY KEY AUTOINCREMENT, task_id INTEGER NOT NULL, user_id INTEGER NOT NULL, body TEXT NOT NULL,
      created_at TEXT NOT NULL DEFAULT (datetime('now')))"
   "CREATE TABLE IF NOT EXISTS activity (id INTEGER PRIMARY KEY AUTOINCREMENT, who TEXT NOT NULL, what TEXT NOT NULL,
      created_at TEXT NOT NULL DEFAULT (datetime('now')))"
   "CREATE TABLE IF NOT EXISTS snapshots (sprint_id INTEGER NOT NULL, day TEXT NOT NULL, remaining INTEGER NOT NULL, total INTEGER NOT NULL, PRIMARY KEY (sprint_id, day))"
   "CREATE TABLE IF NOT EXISTS exports (id INTEGER PRIMARY KEY AUTOINCREMENT, project TEXT NOT NULL, content TEXT NOT NULL,
      created_at TEXT NOT NULL DEFAULT (datetime('now')))"])

(defn- day [offset] (str (.plusDays (LocalDate/now) offset)))

(def people
  [["Maya Chen" "admin" "Product lead" "#4f46e5" 16]
   ["Jordan Reyes" "lead" "Backend lead" "#0891b2" 20]
   ["Aisha Khan" "lead" "Design lead" "#db2777" 18]
   ["Lucas Meyer" "member" "Frontend engineer" "#059669" 20]
   ["Nadia Petrova" "member" "Platform engineer" "#d97706" 20]
   ["Rafael Costa" "member" "Quality engineer" "#7c3aed" 16]])

(def columns [["Backlog" "#94a3b8" 0] ["Ready" "#6366f1" 5] ["In Progress" "#f59e0b" 3] ["In Review" "#0ea5e9" 3] ["Done" "#10b981" 0]])

;; [column sprint title priority kind points owner due about]
(def projects
  [{:code "SFL" :name "SprintFlow web" :about "The board that the team works on every day" :color "#6366f1" :first 101
    :sprints [[:old "Sprint 11" "Comments and checklists" -20 "finished"] [:now "Sprint 12" "Moving cards feels instant" -6 "active"] [:next "Sprint 13" "Single sign-on" 8 "planned"]]
    :tasks [[0 nil "Colours of its own for a column" "medium" "feature" 5 nil 18 "Let a project choose the colour of a column and when its limit warns."]
            [0 :next "Sign in with the company's account" "high" "feature" 8 nil 14 "Groups of the company's directory become roles here."]
            [0 nil "A list of the keyboard shortcuts" "low" "chore" 2 nil 12 "Shown when somebody presses the question mark."]
            [1 :now "Progress of an upload in the drawer" "high" "feature" 5 "Lucas" 3 "People think that nothing happens with a large file."]
            [1 :now "A second click on a filter adds to the history" "urgent" "bug" 3 "Rafael" 1 "Going back takes two presses then."]
            [1 :now "Mail about tasks that are due" "medium" "chore" 3 nil 4 "Every morning, to the leads."]
            [2 :now "Cards can be dropped between two others" "urgent" "feature" 8 "Lucas" 1 "With a line that shows where the card will be."]
            [2 :now "Two people move cards at the same time" "high" "bug" 5 "Jordan" 2 "The later one gets an error from the database."]
            [2 :now "Contrast of the dark theme" "medium" "chore" 3 "Aisha" 3 "Every badge has to reach 4.5 to 1."]
            [3 :now "Share tasks out by free capacity" "high" "feature" 5 "Jordan" 1 "A job that gives tasks without an owner to who has the most room."]
            [3 :now "Export tasks in the background" "medium" "feature" 3 "Nadia" 3 "A large project takes longer than a request should."]
            [4 :now "The title of the tab follows the filter" "medium" "feature" 3 "Aisha" -1 ""]
            [4 :now "Try the board as one file on the server" "high" "spike" 5 "Jordan" -2 "Java is all that the machine needs."]
            [4 :old "Comments on a task" "medium" "feature" 5 "Lucas" -9 ""]
            [4 :old "Tests of what people do on the board" "high" "chore" 5 "Rafael" -8 ""]]}
   {:code "API" :name "Public API" :about "What partners build on" :color "#0891b2" :first 201
    :sprints [[:now "API sprint 4" "Keys that change without a pause" -4 "active"]]
    :tasks [[0 nil "Say how many requests are left" "medium" "feature" 3 nil 8 "In the headers of every answer."]
            [1 :now "Ten thousand messages a second" "high" "spike" 5 "Nadia" 5 "For an hour, without losing one."]
            [2 :now "Two keys are valid while they change" "urgent" "feature" 5 "Jordan" 1 "The old one for a day longer."]
            [3 :now "Check the size of a direct upload" "high" "feature" 5 "Nadia" 2 ""]
            [4 :now "A stream of events goes on after a break" "medium" "feature" 3 "Jordan" -1 ""]]}
   {:code "MOB" :name "Mobile" :about "The board on a phone" :color "#db2777" :first 301
    :sprints [[:now "Mobile sprint 2" "One thumb is enough" -3 "active"]]
    :tasks [[1 :now "Move a card with one tap" "high" "feature" 3 "Aisha" 2 ""]
            [2 :now "The numbers fit a small screen" "medium" "feature" 3 "Aisha" 2 ""]
            [3 :now "The app's colour follows the theme" "low" "chore" 2 "Lucas" 5 ""]
            [4 :now "Say when there is no connection" "medium" "bug" 2 "Rafael" -1 ""]]}])

(defn- seed-project! [{:keys [code name about color sprints tasks] number :first} ids]
  (let [project (db/insert! :projects {:code code :name name :about about :color color :next_number (+ number (count tasks))})
        cols (vec (map-indexed (fn [i [title color most]] (db/insert! :columns {:project_id project :name title :color color :most most :position i :done (if (= i 4) 1 0)})) columns))
        sprint-ids (into {} (for [[k title goal from status] sprints] [k (db/insert! :sprints {:project_id project :name title :goal goal :starts (day from) :ends (day (+ from 13)) :status status})]))]
    (doseq [[i [col sprint title priority kind points owner due about]] (map-indexed vector tasks)]
      (db/insert! :tasks {:project_id project :column_id (cols col) :sprint_id (sprint-ids sprint) :code (str code "-" (+ number i)) :title title :about about
                          :priority priority :kind kind :points points :owner_id (ids owner) :due (day due) :position i}))
    sprint-ids))

(defn seed! []
  ;; without a password of its own (see app.demo) an account gets one that nobody knows
  (let [password (auth/hash-password (let [p (demo/password)] (if (= "" p) (str (UUID/randomUUID) (UUID/randomUUID)) p)))
        ids (into {} (for [[name role title color capacity] people :let [short (first (str/split name #" "))]]
                       [short (db/insert! :users {:name name :email (str (str/lower-case short) "@sprintflow.io") :password password :role role :title title :color color :capacity capacity})]))
        sprints (mapv #(seed-project! % ids) projects)
        task (fn [title] (db/value "SELECT id FROM tasks WHERE title = ?" title))]
    (doseq [[title who body] [["Cards can be dropped between two others" "Aisha" "The line should be two pixels, one is lost on a bright screen."]
                              ["Cards can be dropped between two others" "Lucas" "Done, and it moves with the card's column now."]
                              ["Progress of an upload in the drawer" "Rafael" "I test it with a file of 200 MB."]]]
      (db/insert! :comments {:task_id (task title) :user_id (ids who) :body body}))
    (doseq [[who what] [["Jordan Reyes" "started Sprint 12"] ["Lucas Meyer" "moved SFL-107 to In Progress"] ["Aisha Khan" "finished SFL-112"]]]
      (db/insert! :activity {:who who :what what}))
    (doseq [[i left] (map-indexed vector [43 43 38 35 31])]
      (db/execute! "INSERT INTO snapshots (sprint_id, day, remaining, total) VALUES (?, ?, ?, 43)" (:now (first sprints)) (day (- i 5)) left))))

(defn prepare! []
  (run! db/execute! tables)
  (when (zero? (db/count :users)) (db/transaction (seed!))))
