(ns lyn.http
  "Requests and answers of endpoints. In .lynclj files it is there as `http`."
  (:import (dev.lyn.clojure Wire) (dev.lyn.http LynRequest LynResponse)))
(set! *warn-on-reflection* true)
(defn header "A header of a request, or nil." [^LynRequest request name] (.header request name))
(defn body "The JSON or the form of a request as a map." [^LynRequest request] (Wire/own (if (.isJson request) (.json request) (.form request))))
(defn text "The body of a request as text." [^LynRequest request] (.rawBody request))
(defn query "What the address of a request says after the ?." [^LynRequest request key] (.query request (name key)))
(defn json "An answer as JSON with a status and headers: (http/json {:id 1} 201)." ([data] (json data 200 nil)) ([data status] (json data status nil))
  ([data status headers] (LynResponse/json (Wire/plain data) (int status) (into {} (map (fn [[k v]] [(str (symbol k)) (str v)])) headers))))
(defn text-response ([s] (text-response s 200)) ([s status] (LynResponse/text (str s) (int status))))
(defn html-response [markup] (LynResponse/html (.html (dev.lyn.clojure.Scope/shown markup))))
(defn redirect ([location] (redirect location 302)) ([location status] (LynResponse/redirectLocal location (int status))))
