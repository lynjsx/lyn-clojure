(ns app.demo
  "Who may sign in how. The word that is in this file is only good while developing."
  (:require [lyn.env :as env]))

(defn developing? [] (not (env/production?)))
(defn- given [] (env/get "DEMO_PASSWORD" ""))

(defn open?
  "DEMO_LOGIN=on makes a public demo: the sign-in page shows the accounts, and a press takes one."
  []
  (or (developing?) (and (= "on" (env/get "DEMO_LOGIN")) (not= "" (given)))))

(defn password
  "The password of the seeded accounts; without one nobody can sign in to them."
  []
  (if (developing?) "demo1234" (given)))
