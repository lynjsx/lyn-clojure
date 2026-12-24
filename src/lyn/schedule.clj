(ns lyn.schedule
  "What happens by the clock: named in app/setup.clj, run by `lynclj schedule:work`. In .lynclj files it is there as `schedule`."
  (:import (dev.lyn.schedule LynSchedule)))
(set! *warn-on-reflection* true)
(defn cron! "By a cron line: (schedule/cron! :clean-up \"0 3 * * *\" (fn [] ...))." [name line f] (LynSchedule/cron (str (symbol name)) line ^Runnable f))
(defn every-minute! [name f] (LynSchedule/everyMinute (str (symbol name)) ^Runnable f))
(defn every-five-minutes! [name f] (LynSchedule/everyFiveMinutes (str (symbol name)) ^Runnable f))
(defn hourly! "At this minute of each hour." [name minute f] (LynSchedule/hourly (str (symbol name)) (int minute) ^Runnable f))
(defn daily! "Each day at a time: (schedule/daily! :report \"07:30\" (fn [] ...))." [name time f] (LynSchedule/dailyAt (str (symbol name)) time ^Runnable f))
(defn weekly! "Each week: (schedule/weekly! :tidy 0 \"04:10\" (fn [] ...)); 0 is Sunday." [name day time f] (LynSchedule/weekly (str (symbol name)) (int day) time ^Runnable f))
(defn tasks "What is named: [{:name :line}]." [] (mapv (fn [^dev.lyn.schedule.LynSchedule$Task t] {:name (.name t) :line (.expression t)}) (LynSchedule/tasks)))
