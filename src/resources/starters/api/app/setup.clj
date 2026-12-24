(ns app.setup
  (:require [lyn.db :as db]))

(defn configure
  "Runs once, before the first request."
  [app]
  (db/execute! "CREATE TABLE IF NOT EXISTS items (
    id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'open',
    created_at TEXT NOT NULL DEFAULT (datetime('now')))"))
