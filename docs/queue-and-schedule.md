# Queue and schedule

```clojure
;; app/setup.clj
(ns app.setup
  (:require [lyn.queue :as queue]
            [lyn.schedule :as schedule]))

(defn configure [_]
  (queue/job! :report
    (fn [{:keys [rows]}]
      (dotimes [i rows] (queue/progress! (quot (* 100 (inc i)) rows) (str "Row " (inc i))))
      {:rows rows}))
  (schedule/daily! :tidy "04:10" (fn [] (println "tidied up")))
  (schedule/every-minute! :heartbeat (fn [] (println "still here"))))
```

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(defn ^:rpc ^:public start-report [^long rows] (queue/dispatch! :report {:rows (max 1 (min rows 1000))}))

(defn ^:rpc ^:public report-status [job]
  (let [p (or (queue/progress job) (fail! 404 "There is no such job."))]
    (str (:status p) ": " (:message p))))

(defcomponent ^{:page "/"} Reports []
  (let [job (state nil)
        status (state "")]
    <main>
      <button on-click={(do (set! job (start-report 10)) (set! status "started"))}>Start</button>
      <button disabled={(nil? job)} on-click={(set! status (report-status job))}>Look</button>
      <p>{status}</p>
    </main>))
```

`lynclj dev`, `lynclj serve` and a built app also work the jobs, unless `"queue_worker": false` is in `lyn.json` or they are
started with `--no-worker`. `lynclj queue:work` does it in a process of its own; `--once` ends when nothing is left. Jobs
are kept in `.lyn-queue/` and survive a restart.

A job that throws is tried again later, three times in all; `(queue/job! :report {:tries 5} f)` says how often.
A job can run twice when a process dies in the middle: write it so that this does no harm.

The number of a job is random and long. Give it only to who started the job.

`lynclj schedule:work` runs what is due, every minute, until it is stopped. Or let cron call `lynclj schedule:run` each
minute. The web server doesn't do it. Besides `daily!` and `every-minute!` there are `every-five-minutes!`, `hourly!`,
`weekly!` and `cron!`, as in `(schedule/cron! :report "0 9 * * 1" f)`.
