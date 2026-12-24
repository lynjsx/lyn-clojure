(ns lyn.http
  "Requests and answers of endpoints. In .lynclj files it is there as `http`."
  (:import (dev.lyn.clojure Wire) (dev.lyn.http LynRequest LynResponse)))
(set! *warn-on-reflection* true)
(defn encode "A value as a piece of an address, in the browser too: (str \"/api/weather/\" (http/encode city))." [x]
  (-> (java.net.URLEncoder/encode (str x) "UTF-8") (.replace "+" "%20") (.replace "%7E" "~") (.replace "*" "%2A")))
(defn header "A header of a request, or nil." [^LynRequest request name] (.header request name))
(defn body "The JSON or the form of a request as a map." [^LynRequest request] (Wire/own (if (.isJson request) (.json request) (.form request))))
(defn text "The body of a request as text." [^LynRequest request] (.rawBody request))
(defn query "What the address of a request says after the ?." [^LynRequest request key] (.query request (name key)))
(defn json "An answer as JSON with a status and headers: (http/json {:id 1} 201)." ([data] (json data 200 nil)) ([data status] (json data status nil))
  ([data status headers] (LynResponse/json (Wire/plain data) (int status) (into {} (map (fn [[k v]] [(str (symbol k)) (str v)])) headers))))
(defn text-response ([s] (text-response s 200)) ([s status] (LynResponse/text (str s) (int status))))
(defn html-response [markup] (LynResponse/html (.html (dev.lyn.clojure.Scope/shown markup))))
(defn redirect ([location] (redirect location 302)) ([location status] (LynResponse/redirectLocal location (int status))))
(defn use! "Runs f around each request, in app/setup.clj: (http/use! app (fn [request next] ... (next)))." [^dev.lyn.http.LynApp app f]
  (.use app (reify dev.lyn.http.LynApp$Middleware (apply [_ request next] (f request (fn ([] (.apply next request)) ([r] (.apply next r))))))) nil)
(defn response "Text with a type, a status, headers, or a name for a download: (http/response csv {:type \"text/csv\" :download \"tasks.csv\"})."
  [text {:keys [type status headers download]}]
  (let [^LynResponse r (LynResponse/text (str text) (int (or status 200)))]
    (when type (.put (.headers r) "Content-Type" type))
    (when download (.put (.headers r) "Content-Disposition" (str "attachment; filename=\"" (.replaceAll (str download) "[^A-Za-z0-9._-]" "_") "\"")))
    (doseq [[k v] headers] (.put (.headers r) (str (symbol k)) (str v)))
    r))
(defn middleware! "Names a function that ^{:middleware :audit} puts around a page, an endpoint or a server function: (http/middleware! app :audit (fn [request next] ... (next)))."
  [^dev.lyn.http.LynApp app name f]
  (.middleware app (str (symbol name)) (reify dev.lyn.http.LynApp$Middleware (apply [_ request next] (f request (fn ([] (.apply next request)) ([r] (.apply next r))))))) nil)
