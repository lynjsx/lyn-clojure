(ns lyn.auth
  "Who is signed in. In .lynclj files it is there as `auth`."
  (:import (dev.lyn.auth LynAuth)
           (dev.lyn.clojure Wire)
           (dev.lyn.http LynResponse)
           (dev.lyn.runtime Page)
           (java.util Map)))

(set! *warn-on-reflection* true)

(defn user "The signed-in user as a map, or nil for a guest." [] (Wire/own (LynAuth/user)))
(defn id "The id of the signed-in user, or nil." [] (when-let [u (user)] (get u (keyword (LynAuth/idColumn)))))
(defn signed-in? [] (LynAuth/check))
(defn can? "Whether the visitor has an ability that (auth/gate! ...) or a role gives." [ability] (LynAuth/can (str (symbol ability))))
(defn attempt "The account with this email and password, or nil. It takes as long for an address that has no account." [email password]
  (Wire/own (LynAuth/attempt (.trim (str email)) (str password))))
(defn- cookie! [^LynResponse res] (when-let [c (.get (.headers res) "Set-Cookie")] (Page/header "Set-Cookie" c)) nil)
(defn sign-in! "Signs an account in: the answer sets a session cookie, signed with APP_KEY." [account]
  (let [^Map row (Wire/plain account)]
    (cookie! (LynAuth/startSession (LynResponse/text "" 200) row (Page/request)))
    (LynAuth/login (LynAuth/stripPassword row))
    nil))
(defn sign-out! "Clears the cookie; the session it named is worth nothing from now on." [] (cookie! (LynAuth/endSession (LynResponse/text "" 200) (Page/request))))
(defn hash-password [password] (LynAuth/hashPassword (str password)))
(defn verify-password [password hash] (LynAuth/verifyPassword (str password) (str hash)))
(defn gate! "Says who has an ability, in app/setup.clj: (auth/gate! :staff (fn [user] (= \"staff\" (:role user))))." [ability allowed?]
  (LynAuth/defineGate (str (symbol ability)) (reify java.util.function.Predicate (test [_ u] (boolean (when u (allowed? (Wire/own u))))))) nil)
(defn accounts! "The table of accounts, and where a guest is sent to sign in: (auth/accounts! {:table :users :sign-in \"/login\"})." [{:keys [table id password sign-in]}]
  (when table (LynAuth/setTableConfig (str (symbol table)) (if id (str (symbol id)) "id") (if password (str (symbol password)) "password")))
  (when sign-in (LynAuth/setLoginRedirect sign-in)) nil)
(defn sessions! "Reads the session cookie of each request, in app/setup.clj: (auth/sessions! app)." [^dev.lyn.http.LynApp app] (.use app (dev.lyn.http.LynApp/sessionMiddleware nil)) nil)
(defn login "Treats an account as the visitor of this request only, without a cookie." [account] (LynAuth/login (LynAuth/stripPassword (Wire/plain account))) nil)
(defn permission! "Names a permission for Lyn Admin and `lynclj list`: (auth/permission! :orders.refund \"Refund orders\")." ([key label] (permission! key label nil))
  ([key label group] (let [k (str (symbol key))] (dev.lyn.Permissions/define k label (or group (first (.split k "\\."))) ""))))
(defn permissions-of! "Says which permissions somebody has, in app/setup.clj: (auth/permissions-of! (fn [user] (roles (:role user))))." [f]
  (dev.lyn.Permissions/resolveUsing (reify java.util.function.Function (apply [_ u] (java.util.ArrayList. ^java.util.Collection (mapv #(str (symbol %)) (when u (f (Wire/own u)))))))) nil)
