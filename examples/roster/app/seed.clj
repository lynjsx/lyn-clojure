(ns app.seed
  "The tables, and what is in them the first time."
  (:require [app.demo :as demo]
            [clojure.string :as str]
            [lyn.auth :as auth]
            [lyn.db :as db])
  (:import (java.time DayOfWeek LocalDate)
           (java.time.temporal TemporalAdjusters)
           (java.util UUID)))

(def tables
  ["CREATE TABLE IF NOT EXISTS departments (id INTEGER PRIMARY KEY, code TEXT NOT NULL, name TEXT NOT NULL, color TEXT NOT NULL, target INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE, password TEXT NOT NULL, role TEXT NOT NULL,
      title TEXT NOT NULL, department_id INTEGER NOT NULL, max_hours INTEGER NOT NULL, rate_cents INTEGER NOT NULL)"
   "CREATE TABLE IF NOT EXISTS shifts (id INTEGER PRIMARY KEY, employee_id INTEGER, department_id INTEGER NOT NULL, day TEXT NOT NULL, start TEXT NOT NULL,
      finish TEXT NOT NULL, pause INTEGER NOT NULL, status TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '')"
   "CREATE INDEX IF NOT EXISTS shifts_by_day ON shifts (day)"
   "CREATE TABLE IF NOT EXISTS swaps (id INTEGER PRIMARY KEY, shift_id INTEGER NOT NULL, from_id INTEGER NOT NULL, to_id INTEGER NOT NULL, reason TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'pending', reviewer TEXT NOT NULL DEFAULT '')"
   "CREATE TABLE IF NOT EXISTS time_off (id INTEGER PRIMARY KEY, user_id INTEGER NOT NULL, first TEXT NOT NULL, last TEXT NOT NULL, reason TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'pending', reviewer TEXT NOT NULL DEFAULT '')"])

(def people
  [["Priya Nair" "admin" "Head of Nursing" 1 40 6200] ["Marcus Webb" "lead" "Shift Lead" 2 40 5100]
   ["Elena Petrova" "staff" "ICU Nurse" 1 36 4400] ["Tom Okafor" "staff" "ICU Nurse" 1 36 4250]
   ["Sofia Reyes" "staff" "ER Nurse" 2 40 4300] ["Jonas Lind" "staff" "Paramedic" 2 32 3900]
   ["Hana Sato" "staff" "Lab Technician" 3 36 3700] ["Ben Carter" "staff" "Lab Assistant" 3 24 2900]])

(defn- seed! []
  (doseq [[code name color target] [["ICU" "Intensive Care" "#6366f1" 2] ["ER" "Emergency" "#ef4444" 2] ["LAB" "Laboratory" "#0ea5e9" 1]]]
    (db/insert! :departments {:code code :name name :color color :target target}))
  ;; without a password for the demo nobody can sign in to these: it is one that nobody knows then
  (let [password (auth/hash-password (let [p (demo/password)] (if (= "" p) (str (UUID/randomUUID) (UUID/randomUUID)) p)))]
    (doseq [[name role title department hours rate] people]
      (db/insert! :users {:name name :email (str (str/lower-case (first (str/split name #" "))) "@shiftgrid.io") :password password :role role
                          :title title :department_id department :max_hours hours :rate_cents rate})))
  (let [monday (.with (LocalDate/now) (TemporalAdjusters/previousOrSame DayOfWeek/MONDAY))
        day (fn [n] (str (.plusDays monday n)))
        shift (fn [n who department start finish status notes]
                (db/insert! :shifts {:employee_id who :department_id department :day (day n) :start start :finish finish :pause 30 :status status :notes notes}))]
    (doseq [week [-7 0] n (range 5)]
      (shift (+ week n) (if (even? n) 3 4) 1 "07:00" "15:30" "published" "")
      (shift (+ week n) (if (even? n) 5 6) 2 "07:00" "15:30" "published" (if (zero? n) "Handover with Marcus" ""))
      (shift (+ week n) (if (< n 3) 7 8) 3 "08:00" "16:30" (if (and (zero? week) (> n 2)) "draft" "published") ""))
    (shift 1 2 2 "15:00" "23:30" "published" "Lead")
    (shift 2 nil 1 "15:00" "23:30" "open" "Evening cover")
    (shift 5 nil 2 "22:00" "06:30" "open" "Night, over midnight")
    (shift 6 nil 1 "07:00" "15:30" "open" "")
    (db/insert! :swaps {:shift_id (db/value "SELECT id FROM shifts WHERE employee_id = 5 AND day >= ? ORDER BY day LIMIT 1" (day 0))
                        :from_id 5 :to_id 6 :reason "Dentist in the morning"})
    (db/insert! :time_off {:user_id 8 :first (day 9) :last (day 11) :reason "A long weekend"})
    (db/insert! :time_off {:user_id 4 :first (day 5) :last (day 6) :reason "Family visit" :status "approved" :reviewer "Priya Nair"})))

(defn prepare! []
  (run! db/execute! tables)
  (when (zero? (db/count :users)) (db/transaction (seed!))))
