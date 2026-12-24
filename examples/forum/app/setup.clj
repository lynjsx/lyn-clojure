(ns app.setup
  "Runs once, before the first request: sessions, tables, who may do what."
  (:require [app.demo :as demo]
            [clojure.string :as str]
            [lyn.auth :as auth]
            [lyn.db :as db])
  (:import (java.util UUID)))

(def tables
  ["CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE, password TEXT NOT NULL, role TEXT NOT NULL)"
   "CREATE TABLE IF NOT EXISTS threads (id INTEGER PRIMARY KEY, category TEXT NOT NULL, title TEXT NOT NULL, user_id INTEGER NOT NULL, created TEXT NOT NULL,
      active TEXT NOT NULL, locked INTEGER NOT NULL DEFAULT 0, solution_id INTEGER)"
   "CREATE TABLE IF NOT EXISTS posts (id INTEGER PRIMARY KEY, thread_id INTEGER NOT NULL, user_id INTEGER NOT NULL, body TEXT NOT NULL, created TEXT NOT NULL, hidden INTEGER NOT NULL DEFAULT 0)"
   "CREATE INDEX IF NOT EXISTS posts_by_thread ON posts (thread_id)"
   "CREATE TABLE IF NOT EXISTS likes (post_id INTEGER NOT NULL, user_id INTEGER NOT NULL, PRIMARY KEY (post_id, user_id))"])

(def threads
  [{:category "news" :title "Welcome, and how we talk here" :locked 1
    :posts [[1 "Be kind, stay on the subject, and say what you tried.\n\nQuestions go into Help."]]}
   {:category "help" :title "How do I keep a filter in the address?" :answer 1
    :posts [[3 "I want to send a colleague the list as I see it."]
            [4 "Read it with (page/query :filter) and make the filters links."]
            [2 "A form with method=\"get\" does it too."]]}
   {:category "show" :title "A reading list for our book club"
    :posts [[4 "Forty lines, one table. It shows who has which book."] [3 "Nice! Does it send reminders?"]]}])

(defn- seed! []
  ;; without a password for the demo nobody can sign in to these: it is one that nobody knows then
  (let [password (auth/hash-password (let [p (demo/password)] (if (= "" p) (str (UUID/randomUUID) (UUID/randomUUID)) p)))
        minute (atom -1)
        now (fn [] (format "2026-01-05 09:%02d" (swap! minute inc)))]
    (doseq [[name role] [["Ada Brandt" "admin"] ["Milo Reyes" "moderator"] ["Nora Kim" "member"] ["Sam Field" "member"]]]
      (db/insert! :users {:name name :email (str (str/lower-case (first (str/split name #" "))) "@commons.example") :password password :role role}))
    (doseq [{:keys [category title locked answer posts]} threads
            :let [at (now)
                  id (db/insert! :threads {:category category :title title :user_id (ffirst posts) :created at :active at :locked (or locked 0)})
                  ids (mapv (fn [[user body]] (db/insert! :posts {:thread_id id :user_id user :body body :created (now)})) posts)]
            :when answer]
      (db/update! :threads {:id id} {:solution_id (ids answer)})
      (db/insert! :likes {:post_id (ids answer) :user_id 3}))))

(def may {"admin" [:posts.moderate :admin.access] "moderator" [:posts.moderate]})

(defn configure [app]
  (auth/sessions! app)
  (run! db/execute! tables)
  (when (zero? (db/count :users)) (db/transaction (seed!)))
  (auth/permission! :posts.moderate "Lock threads and hide posts")
  (auth/permission! :admin.access "Open Lyn Admin")
  (auth/permissions-of! (fn [user] (may (:role user)))))
