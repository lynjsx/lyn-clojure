(ns app.setup
  (:require [lyn.auth :as auth]
            [lyn.db :as db]))

(defn configure
  "Runs once, before the first request: sessions, tables, abilities, jobs."
  [app]
  ;; reads the cookie that auth/sign-in! sets; APP_KEY from .env signs it
  (auth/sessions! app)

  (db/execute! "CREATE TABLE IF NOT EXISTS users (
    id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE, password TEXT NOT NULL,
    role TEXT NOT NULL DEFAULT 'member', created_at TEXT NOT NULL DEFAULT (datetime('now')))")
  ;; %TABLES%
  (auth/permission! :admin.access "Open Lyn Admin")
  (auth/gate! :admin (fn [user] (= "admin" (:role user)))))
