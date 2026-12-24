(ns lyn.page
  "The page that the server is drawing: its title, address and answer. In .lynclj files it is there as `page`."
  (:import (dev.lyn.runtime Page)))

(set! *warn-on-reflection* true)

(defn title! "Sets the title of the page." [text] (Page/title (str text)) nil)
(defn head! "Adds to the page's head: (page/head! <link rel=\"canonical\" href={url} />)." [markup] (Page/head (.html (dev.lyn.clojure.Scope/shown markup))) nil)
(defn meta! "Adds a meta tag: (page/meta! \"description\" text)." [name content] (Page/meta (str name) (str content)) nil)
(defn status! "Sets the status of the answer." [code] (Page/status (int code)) nil)
(defn header! "Sets a header of the answer." [name value] (Page/header (str name) (str value)) nil)
(defn redirect! "Sends the visitor to another address of the app; nothing more of the page is drawn." ([url] (redirect! url 302))
  ([url status] (Page/redirect (str url) (int status)) (throw (dev.lyn.runtime.Page$Leaving.))))
(defn redirect-external! "Sends the visitor to another site." [url] (Page/redirectExternal (str url)) (throw (dev.lyn.runtime.Page$Leaving.)))
(defn path "The path of the page, as in /orders/12." [] (Page/path))
(defn query "What the address says after the ?: (page/query :tab \"all\")." ([key] (Page/query (name key))) ([key default] (Page/query (name key) default)))
(defn query-long "The same as a whole number." [key default] (Page/queryLong (name key) (long default)))
(defn request "The request that is being answered." ^dev.lyn.http.LynRequest [] (Page/request))
