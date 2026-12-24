(ns app.setup
  "Runs once, before the first request: sessions, tables, who may do what."
  (:require [app.demo :as demo]
            [clojure.string :as str]
            [lyn.auth :as auth]
            [lyn.db :as db]
            [lyn.live :as live])
  (:import (java.util UUID)))

(def tables
  ["CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE, password TEXT NOT NULL, role TEXT NOT NULL)"
   ;; the book: a row is never changed. A balance is the sum of its rows. Amounts are cents
   "CREATE TABLE IF NOT EXISTS entries (id INTEGER PRIMARY KEY, member_id INTEGER NOT NULL, account TEXT NOT NULL, amount INTEGER NOT NULL, note TEXT NOT NULL,
      by_id INTEGER NOT NULL, day TEXT NOT NULL)"
   "CREATE INDEX IF NOT EXISTS entries_by_member ON entries (member_id, account)"
   "CREATE TABLE IF NOT EXISTS loans (id INTEGER PRIMARY KEY, member_id INTEGER NOT NULL, amount INTEGER NOT NULL, months INTEGER NOT NULL, purpose TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'waiting', decided_by INTEGER, day TEXT NOT NULL)"])

(defn- seed! []
  ;; without a password for the demo nobody can sign in to these: it is one that nobody knows then
  (let [password (auth/hash-password (let [p (demo/password)] (if (= "" p) (str (UUID/randomUUID) (UUID/randomUUID)) p)))]
    (doseq [[name role] [["Tessa Moor" "treasurer"] ["Bram Okoye" "board"] ["Lena Fuchs" "member"] ["Omar Haddad" "member"]]]
      (db/insert! :users {:name name :email (str (str/lower-case (first (str/split name #" "))) "@harbor.example") :password password :role role}))
    (doseq [[member month cents] [[3 1 50000] [3 2 25000] [4 1 120000] [4 3 -20000] [2 1 80000]]]
      (db/insert! :entries {:member_id member :account "savings" :amount cents :note (if (pos? cents) "Paid in" "Paid out") :by_id 1 :day (format "2026-%02d-05" month)}))
    (db/insert! :loans {:member_id 4 :amount 150000 :months 12 :purpose "A new boiler" :day "2026-03-10"})))

(def may {"treasurer" [:money.record :admin.access] "board" [:loans.decide]})

(defn configure [app]
  (auth/sessions! app)
  (run! db/execute! tables)
  (when (zero? (db/count :users)) (db/transaction (seed!)))
  (doseq [[key label] {:money.record "Record what is paid in and out" :loans.decide "Decide about loans" :admin.access "Open Lyn Admin"}] (auth/permission! key label))
  (auth/permissions-of! (fn [user] (may (:role user))))
  ;; a member follows their own book, and the board the loans
  (live/authorize! (fn [channel user] (or (= channel (str "book-" (:id user))) (and (= channel "loans") (= "board" (:role user)))))))
