(ns lyn.env
  "What .env and the system's environment say; the system wins. In .lynclj files it is there as `env`."
  (:refer-clojure :exclude [get])
  (:import (dev.lyn.env LynEnv)))
(defn get "A setting, or the default: (env/get \"SHOP_NAME\" \"Shop\")." ([name] (LynEnv/get name)) ([name default] (or (LynEnv/get name) default)))
