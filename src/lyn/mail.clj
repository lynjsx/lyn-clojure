(ns lyn.mail
  "Mail. In .lynclj files it is there as `mail`."
  (:import (dev.lyn.mail LynMail LynMail$SmtpDriver LynMail$LogDriver)))
(set! *warn-on-reflection* true)
(defn- html-of [h] (if (instance? dev.lyn.runtime.LynNode h) (.html ^dev.lyn.runtime.LynNode h) h))
(defn send! "Sends now: (mail/send! {:to \"...\" :subject \"...\" :html <p>...</p> :text \"...\"})." [{:keys [to from subject html text]}]
  (if from (LynMail/deliver to from subject (html-of html) text) (LynMail/deliver to subject (html-of html) text)) nil)
(defn queue! "Hands the mail to the queue." [{:keys [to from subject html text]}] (if from (LynMail/queue to from subject (html-of html) text) (LynMail/queue to subject (html-of html) text)))
(defn smtp! "Mail goes out through this server: (mail/smtp! {:host \"...\" :port 587 :user \"...\" :password \"...\" :from \"...\"})." [{:keys [host port user password from tls domain]}]
  (let [d (LynMail$SmtpDriver. host (int (or port 587)) (or domain "localhost"))]
    (case (or tls :start) :start (.startTls d) :implicit (.implicitTls d) :none nil)
    (when user (.auth d user password))
    (LynMail/use d) (when from (LynMail/defaultFrom from)) nil))
(defn log! "Mail is only written to the terminal." [] (LynMail/use (LynMail$LogDriver.)) nil)
