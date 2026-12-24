(ns lyn.queue
  "Work for later: jobs are named in app/setup.clj and run by `lynclj queue:work`. In .lynclj files it is there as `queue`."
  (:import (dev.lyn.clojure Wire) (dev.lyn.queue LynQueue LynQueue$JobContext)))
(set! *warn-on-reflection* true)
(def ^:dynamic *job* nil)
(defn job! "Names a job: (queue/job! :send-receipt (fn [{:keys [order-id]}] ...)). It is tried three times, or :tries." ([name f] (job! name {} f))
  ([name {:keys [tries] :or {tries 3}} f]
   (LynQueue/define (str (symbol name)) (int tries)
     (reify java.util.function.BiFunction (apply [_ payload job] (binding [*job* job] (Wire/plain (f (Wire/own payload)))))))
   nil))
(defn dispatch! "Puts a job into the queue and gives its id: (queue/dispatch! :send-receipt {:order-id 12})." ([name payload] (dispatch! name payload 0))
  ([name payload seconds] (LynQueue/dispatch (str (symbol name)) (Wire/plain (or payload {})) (long seconds))))
(defn progress! "In a job: how far it is, in percent." ([percent] (progress! percent nil)) ([percent message] (when *job* (.progress ^LynQueue$JobContext *job* (int percent) message)) nil))
(defn progress "What a job says about itself." [id] (Wire/own (LynQueue/progress id)))
(defn work! "Runs all jobs that are due, here and now." [] (Wire/own (LynQueue/workAll)))
(defn work-next! "Runs the next job that is due, here and now." [] (Wire/own (LynQueue/workNext)))
(defn stats "How many jobs wait, run, are done and have failed." [] (Wire/own (LynQueue/stats)))
(defn failed "The jobs that have failed for good." [] (Wire/own (LynQueue/failedJobs)))
