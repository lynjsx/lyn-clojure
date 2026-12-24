(ns lyn.admin
  "Lyn Admin, in app/setup.clj: its tabs, panels that are plain functions, roles, and who gets in."
  (:import (dev.lyn AdminGroups AdminRegistry AdminRegistry$Handler AdminRegistry$ItemBuilder Permissions)
           (dev.lyn.admin AdminPanel AdminPanel$Authenticator AdminPanel$Config)
           (dev.lyn.clojure Wire)
           (dev.lyn.http LynApp)))
(set! *warn-on-reflection* true)

(defn- text ^String [x] (if (or (keyword? x) (symbol? x)) (str (symbol x)) (str x)))
(defn- known! [what given allowed]
  (doseq [k (keys given)] (when-not (contains? allowed k) (throw (IllegalArgumentException. (str what " has no option " k ": it has " (clojure.string/join " " (sort allowed))))))))

(defn open!
  "Opens Lyn Admin in production too: (admin/open! app {:ability :admin :title \"Acme Admin\"})."
  ([app] (open! app {}))
  ([^LynApp app {:keys [title ability guard authenticate built-in-login auto-discover include-all allowed-hosts prefix] :as options}]
   (known! "admin/open!" options #{:title :ability :guard :authenticate :built-in-login :auto-discover :include-all :allowed-hosts :prefix})
   (let [^AdminPanel$Config c (AdminPanel/config)]
     (when title (.title c title))
     (when ability (.ability c (text ability)))
     (when guard (.guard c (reify java.util.function.Predicate (test [_ request] (boolean (guard request))))))
     (when authenticate (.authenticate c (reify AdminPanel$Authenticator (authenticate [_ email password request] (Wire/plain (authenticate email password request))))))
     (when (some? built-in-login) (.builtInLogin c (boolean built-in-login)))
     (when (some? auto-discover) (.autoDiscover c (boolean auto-discover)))
     (when (some? include-all) (.includeAll c (boolean include-all)))
     (when allowed-hosts (.allowedHosts c ^java.util.Collection (mapv str allowed-hosts)))
     (when prefix (.prefix c ^String prefix))
     (.admin app c)
     nil)))

(defn tab! "The order, icon and subtitle of a tab: (admin/tab! \"Users\" \"users\" 2 \"Accounts and roles\")."
  ([name icon order] (AdminGroups/group name icon (int order)))
  ([name icon order description] (AdminGroups/group name icon (int order) description)))

(defn panel!
  "A function as a panel: (admin/panel! :flush {:group \"Operations\" :type :action :params [{:name :tag :type \"String\" :default \"all\"}]} (fn [{:keys [tag]}] ...))."
  [id {:keys [group type title description icon order group-order ability confirm danger auto-load submit-label columns fields params] :as options} f]
  (known! "admin/panel!" options #{:group :type :title :description :icon :order :group-order :ability :confirm :danger :auto-load :submit-label :columns :fields :params})
  (let [^AdminRegistry$ItemBuilder b (AdminRegistry/item (text id) (reify AdminRegistry$Handler
                                                                     (invoke [_ args _] (Wire/plain (f (into {} (map (fn [[k v]] [(keyword k) (Wire/own v)])) args))))))]
    (when group (.group b group))
    (when type (.type b (text type)))
    (when title (.title b title))
    (when description (.description b description))
    (when icon (.icon b (text icon)))
    (when order (.order b (int order)))
    (when group-order (.groupOrder b (int group-order)))
    (when ability (.ability b (text ability)))
    (when confirm (.confirm b confirm))
    (when danger (.danger b true))
    (when (some? auto-load) (.autoLoad b (boolean auto-load)))
    (when submit-label (.submitLabel b submit-label))
    (when columns (.columns b (into-array String (map text columns))))
    (doseq [[k v] fields] (.field b (text k) (into {} (map (fn [[a x]] [(text a) (Wire/plain x)])) v)))
    (doseq [{:keys [name type default required]} params] (.param b (text name) (or type "String") (Wire/plain default) (boolean required)))
    (AdminRegistry/register b)
    nil))

(defn role! "A role and its permissions, once: (admin/role! \"Editors\" :editors \"Write and publish\" [:posts.write :posts.publish])."
  [name slug description permissions]
  (Wire/own (Permissions/createRole name (text slug) description ^java.util.List (mapv text permissions))))
(defn user-group! "People who have some roles, by the ids of both: (admin/user-group! \"Desk\" :desk \"The news desk\" [(:id editors)] [3 4])."
  [name slug description role-ids member-ids]
  (Wire/own (Permissions/createUserGroup name (text slug) description ^java.util.List (mapv int role-ids) ^java.util.List (vec member-ids))))
