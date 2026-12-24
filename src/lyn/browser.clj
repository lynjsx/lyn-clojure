(ns lyn.browser
  "What only a browser can do. These are called in handlers; runtime/clojure.js has them. In .lynclj files the
  namespace is there as `browser`."
  (:refer-clojure :exclude [alert]))

(defn- there [what] (throw (IllegalStateException. (str "(browser/" what " ...) belongs in a handler: the server has no browser"))))

(defn navigate "Goes to an address of the app without loading the page anew." [url] url (there "navigate"))
(defn reload "Asks the server for this page again." [] (there "reload"))
(defn back "One page back." [] (there "back"))
(defn log "Writes to the browser's console." [& values] values (there "log"))
(defn alert "Shows a message and waits." [text] text (there "alert"))
(defn confirm "Asks; true for OK." [text] text (there "confirm"))
(defn focus "Puts the cursor into the first element that the CSS selector finds." [selector] selector (there "focus"))
(defn scroll-to "Scrolls to the first element that the CSS selector finds." [selector] selector (there "scroll-to"))
(defn copy-text "Puts text on the clipboard." [text] text (there "copy-text"))
(defn storage-get "Text that this browser keeps under a name, or nil." [key] key (there "storage-get"))
(defn storage-put "Keeps text in this browser under a name." [key text] key text (there "storage-put"))
(defn storage-remove "Forgets what is kept under a name." [key] key (there "storage-remove"))
(defn after "Runs a function later: (browser/after 300 #(set! open false))." [ms f] ms f (there "after"))
(defn prevent-default "Keeps the browser from doing what it does by itself." [] (there "prevent-default"))
(defn stop-propagation "Keeps the event from the elements around." [] (there "stop-propagation"))
(defn set-drag-data "In on-dragstart: the text that is dragged along." [text] text (there "set-drag-data"))
(defn drag-data "In on-drop: the text that was dragged here." [] (there "drag-data"))
