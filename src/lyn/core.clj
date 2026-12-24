(ns lyn.core
  "What every .lynclj file has at hand without a :require: state, context, live, call, raw-html, permitted?."
  (:import (dev.lyn.clojure Scope Wire)
           (dev.lyn.runtime LynNode)))

(defn- in-let [what] (throw (IllegalStateException. (str "(" what " ...) belongs in the let at the top of a component of a .lynclj file"))))

(defn state
  "A value that belongs to one component on the page: (let [open (state false)] ...). It reads as a plain value, and a
  handler changes it with (set! open true)."
  ([] (in-let "state"))
  ([initial] initial (in-let "state")))

(defn context
  "State that all components of the page with this name share: (context :cart [])."
  [name initial] name initial (in-let "context"))

(defn live
  "What a server function answers, asked again whenever somebody tells the channel: (live \"orders\" (list-orders))."
  [channel call] channel call (in-let "live"))

(defn call
  "What an address answers, as a map that the page follows: (call \"/api/orders\") is {:loading :status :data :error
  :errors :code :progress}. The page asks when it is there, and again with call!; with {:lazy true} only then. Options:
  :method, :body, :headers, :credentials."
  ([url] url (in-let "call"))
  ([url options] url options (in-let "call")))

(defn call!
  "Asks the address of a (call ...) of this component, in a handler, and gives what it answers: (call! saved {:name \"Tea\"})
  sends JSON, (call! upload (:file event)) a file."
  ([to] (call! to nil))
  ([to body] to body (in-let "call!")))

(defn raw-html
  "Text that is markup already and that you trust: nothing in it is escaped."
  [html] (LynNode. (str html)))

(defn permitted?
  "Whether the visitor has a permission: (permitted? \"orders.refund\")."
  [permission] (Scope/allowed permission))

(defmacro defcomponent
  "A piece of markup with a name: (defcomponent Badge [text] <b>{text}</b>). The compiler of .lynclj files reads it."
  [& _] (throw (IllegalStateException. "defcomponent is written in a .lynclj file")))

(defn plain
  "Clojure's data as Java's, with names for keywords: for what the server part takes."
  [x] (Wire/plain x))

(defn data
  "Java's data as Clojure's, with keywords for names: rows of a table, JSON."
  [x] (Wire/own x))

(defn fail!
  "Ends the request with a status and a message that the visitor may read: (fail! 404 \"No such order\")."
  ([message] (fail! 400 message))
  ([status message] (throw (dev.lyn.LynErrors$HttpError. (str message) (int status)))))

(defn validate
  "The values when they keep to the rules, and otherwise the end of the request with a message for each field:
  (validate {:email email} {:email \"required|email|max:200\"}). In a handler (:errors (ex-data e)) has the messages."
  [values rules]
  (Wire/own (Scope/check (Wire/plain values) (Wire/plain rules))))
