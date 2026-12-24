(ns lyn.lsp
  "`lynclj lsp`: errors while typing, completion, hover, going to a definition and the outline of a file, for every
  editor that speaks the Language Server Protocol. The errors are those of `lynclj check`, with the open files as they
  are in the editor. What names mean comes from the last state of a file that could be read."
  (:require [clojure.string :as str]
            [lyn.app]
            [lyn.compiler.component :as component]
            [lyn.compiler.js :as js]
            [lyn.compiler.project :as project]
            [lyn.compiler.reader :as r]
            [lyn.core :as lyn])
  (:import (dev.lyn LynConfig LynErrors$CompileError LynErrors$CompileErrors LynProject)
           (dev.lyn.json LynJson)
           (java.io BufferedInputStream InputStream OutputStream PrintStream)
           (java.net URI)
           (java.nio.file Files LinkOption Path)
           (java.util.concurrent LinkedBlockingQueue TimeUnit)))

(set! *warn-on-reflection* true)

;; ------------------------------------------------------------------------------------------------
;; Messages

(def ^:private most (* 64 1024 1024))

(defn- read-line* ^String [^InputStream in]
  (let [b (StringBuilder.)]
    (loop [] (let [c (.read in)] (cond (neg? c) nil (= c 10) (str/trim-newline (str b)) (> (.length b) 8192) nil :else (do (.append b (char c)) (recur)))))))

(defn- read-message
  "The next message's text, or nil at the end."
  [^InputStream in]
  (loop [length nil]
    (let [l (read-line* in)]
      (cond (nil? l) nil
            (= "" l) (if length (let [b (.readNBytes in (int length))] (when (= (count b) length) (String. b "UTF-8"))) (recur nil))
            :else (recur (or (when-let [[_ n] (re-find #"(?i)^content-length:\s*(\d{1,9})\s*$" l)] (let [n (parse-long n)] (when (<= (long n) (long most)) n))) length))))))

(defn- send! [^OutputStream out m]
  (let [b (.getBytes (LynJson/stringify (lyn/plain (assoc m :jsonrpc "2.0"))) "UTF-8")]
    (locking out
      (.write out (.getBytes (str "Content-Length: " (count b) "\r\n\r\n") "US-ASCII"))
      (.write out b)
      (.flush out))))

;; ------------------------------------------------------------------------------------------------
;; Files

(defn- file-of ^Path [uri]
  (try (let [u (URI. (str uri))] (when (= "file" (.getScheme u)) (.normalize (Path/of u)))) (catch Exception _ nil)))
(defn- uri-of [^Path p] (str (.toUri p)))
(defn- file? [^Path p] (Files/isRegularFile p (make-array LinkOption 0)))
(defn- ours? [p] (boolean (some #(str/ends-with? (str p) %) project/extensions)))

(defn- root-of
  "The app's folder: the next one above with a lyn.json, or nil."
  ^Path [^Path file]
  (loop [d (.getParent file)] (when d (if (file? (.resolve d "lyn.json")) d (recur (.getParent d))))))

(defn- under [^Path dir]
  (when (Files/isDirectory dir (make-array LinkOption 0))
    (with-open [s (Files/walk dir (make-array java.nio.file.FileVisitOption 0))]
      (vec (for [^Path p (iterator-seq (.iterator s)) :when (and (ours? p) (file? p))] (.normalize (.toAbsolutePath p)))))))

(defonce ^:private open-files (atom {}))   ; path -> text
(defonce ^:private units (atom {}))        ; path -> the last unit that could be read, with the :text of it
(defonce ^:private told (atom {}))         ; root or file -> files that had errors

(defn- relative [^Path root ^Path p] (str/replace (str (if (and root (.startsWith p root)) (.relativize root p) (.getFileName p))) "\\" "/"))

(defn- remember! [root ^Path p text]
  (when-not (= text (:source (get @units p)))
    (try (swap! units assoc p (assoc (project/read-unit (str p) (relative root p) text) :root root :path p)) (catch Throwable _ nil))))

;; ------------------------------------------------------------------------------------------------
;; Errors

(def ^:private word #"[^\s()\[\]{}\"`,;<>@^~]+")

(defn- problem [^LynErrors$CompileError e text]
  (let [line (nth (str/split (str text) #"\r?\n" -1) (dec (max 1 (.line e))) "")
        from (min (count line) (max 0 (dec (.col e))))
        n (count (or (let [m (re-matcher word (subs line from))] (when (.lookingAt m) (.group m))) "x"))]
    {:range {:start {:line (dec (max 1 (.line e))) :character from} :end {:line (dec (max 1 (.line e))) :character (+ from n)}}
     :severity 1 :source "lynclj" :message (.rawMessage e)}))

(defn- check!
  "Compiles the app that the file belongs to, or the file alone, and tells the editor what is wrong."
  [out ^Path file]
  (let [root (root-of file)
        now @open-files
        config (when root (LynConfig/load root))
        sources (java.util.LinkedHashMap.)
        dirs (when config (mapv #(.normalize (.toAbsolutePath ^Path %)) (.sourceDirs ^LynConfig config)))
        _ (doseq [d dirs, p (sort (under d))] (.put sources p (or (now p) (Files/readString p))))
        _ (doseq [[^Path p t] now :when (and (ours? p) (if config (some #(.startsWith p ^Path %) dirs) (= p file)))] (.put sources p t))
        _ (doseq [[p t] sources] (remember! root p t))
        errors (try (cond (.isEmpty sources) nil
                          config (project/compile-project config sources (LynProject/helperFiles config) true true)
                          :else (project/compile-one (.get sources file) file))
                    nil
                    (catch LynErrors$CompileErrors e (vec (.errors e)))
                    (catch LynErrors$CompileError e [e]))
        by (group-by (fn [^LynErrors$CompileError e] (.normalize (.toAbsolutePath (if (str/blank? (.file e)) file (Path/of (.file e) (make-array String 0)))))) errors)
        place (or root file)]
    (doseq [^Path p (distinct (concat (keys by) (get @told place) (filter #(contains? sources %) (keys now))))]
      (send! out {:method "textDocument/publishDiagnostics"
                  :params {:uri (uri-of p) :diagnostics (mapv #(problem % (or (.get sources p) (try (Files/readString p) (catch Exception _ "")))) (by p))}}))
    (swap! told assoc place (set (keys by)))))

;; ------------------------------------------------------------------------------------------------
;; What stands at a place

(defn- at
  "{:path :line :before :after :unit}: the text on both sides of the cursor."
  [p]
  (let [path (file-of (get-in p ["textDocument" "uri"]))
        text (when path (or (@open-files path) (try (Files/readString path) (catch Exception _ nil))))
        line (get-in p ["position" "line"]) ch (get-in p ["position" "character"])]
    (when (and text (nat-int? line) (nat-int? ch))
      (let [lines (str/split text #"\n" -1) l (nth lines line "") ch (min (count l) (long ch))]
        {:path path :text text :line (inc (long line)) :col (inc ch) :before (subs l 0 ch) :after (subs l ch)
         :all-before (str (str/join "\n" (take line lines)) "\n" (subs l 0 ch)) :unit (@units path)}))))

(defn- token [{:keys [before after]}]
  (let [t (str (re-find #"[^\s()\[\]{}\"`,;<>@^~=]*$" before) (re-find #"^[^\s()\[\]{}\"`,;<>@^~=]*" after))]
    (when-not (or (= "" t) (re-find #"^\d" t)) t)))

(defn- tag? [{:keys [before]}] (boolean (re-find #"</?[A-Za-z][A-Za-z0-9.-]*$|</?$" (str (re-find #".*?[\w<>/-]*$" before)))))

(defn- top-form-at [unit line]
  (last (take-while #(<= (long (or (:line (r/place %)) 1)) (long line)) (:forms unit))))

(defn- names-in
  "The names that a pattern on the left of a binding gives."
  [p]
  (cond (symbol? p) (when-not (= '& p) [p])
        (vector? p) (mapcat names-in (remove keyword? p))
        (map? p) (mapcat (fn [[k v]] (cond (#{:keys :strs :syms} k) v (= :as k) [v] (= :or k) nil (keyword? k) nil :else (names-in k))) p)
        :else nil))

(def ^:private binders '#{let loop for doseq when-let if-let when-some if-some binding with-open dotimes when-first})

(defn- bindings-of
  "Every name that a form binds somewhere: {:name :line :col :kind :init}."
  [form]
  (let [out (volatile! [])
        add (fn [kind init p] (doseq [s (names-in p) :let [pl (r/place s)] :when (symbol? s)] (vswap! out conj {:name (str (with-meta s nil)) :line (:line pl) :col (:col pl) :kind kind :init init :pattern? (not (symbol? p))})))]
    (r/some-form (fn [x]
                   (when (and (seq? x) (symbol? (first x)))
                     (let [f (symbol (name (first x))) [_ a b] x]
                       (cond (and (binders f) (vector? a)) (loop [ps (partition 2 a)] (when-let [[[p init] & more] (seq ps)]
                                                                                         (if (= :let p) (doseq [[p i] (partition 2 (if (vector? init) init []))] (add :let i p))
                                                                                             (when-not (keyword? p) (add (if ('#{for doseq} f) :each :let) init p)))
                                                                                         (recur more)))
                             (= 'catch f) (add :caught a b)
                             (= 'letfn f) (when (vector? a) (doseq [g a :when (seq? g)] (add :let (cons 'fn (rest g)) (first g)) (when (vector? (second g)) (add :param nil (second g)))))
                             ('#{fn fn* defn defn- defcomponent defmacro} f)
                             (doseq [part (rest x)] (cond (vector? part) (add :param nil part) (and (seq? part) (vector? (first part))) (add :param nil (first part)))))))
                   false)
                 form)
    @out))

(defn- local-at [{:keys [unit line col]} n]
  (when-let [f (and unit (top-form-at unit line))]
    (let [all (filter #(and (= n (:name %)) (:line %)) (bindings-of f))]
      (or (last (sort-by (juxt :line :col) (filter #(neg? (compare [(:line %) (:col %)] [line (inc (long col))])) all))) (first all)))))

(defn- unit-ns [unit] (or (find-ns (:ns unit)) (find-ns 'lyn.analysis) (find-ns 'lyn.core)))

(defn- var-at [unit n]
  (when-not (re-find #"^[:.]|[.]$" n) (let [v (try (ns-resolve (unit-ns unit) (symbol n)) (catch Throwable _ nil))] (when (var? v) v))))

(defn- component-named [root n] (some (fn [u] (when (= root (:root u)) (some #(when (= n (:name %)) (assoc % :unit u)) (:components u)))) (vals @units)))

(defn- function-of
  "What a file of the app says about a var: {:unit :function}."
  [^clojure.lang.Var v]
  (some (fn [u] (when (= (:ns u) (ns-name (.ns v))) (some #(when (= (.sym v) (:name %)) {:unit u :function %}) (:functions u)))) (vals @units)))

;; ------------------------------------------------------------------------------------------------
;; Hover

(defn- code [x] (binding [*print-meta* false *print-length* 12 *print-level* 5]
                  (let [t (pr-str (r/walk (fn go [y] (cond (r/markup? y) (symbol (str "<" (:tag y) ">")) (r/quasi? y) '... :else (r/walk go y))) x))] (if (> (count t) 200) (str (subs t 0 200) " ...") t))))

(def ^:private words
  {"state" "(state initial)\n\nA value that belongs to one component on the page. It reads as a plain value; a handler changes it with (set! name value), and what is computed from it follows."
   "context" "(context :name initial)\n\nState that all components of the page with this name share."
   "live" "(live \"channel\" (server-function))\n\nWhat a server function answers, asked again whenever somebody tells the channel."
   "event" "event: what happened, in a handler\n\n(:value event) (:checked event) (:key event) (:x event) (:y event) (:form event) (:files event) ... A form's own answer by the browser is held back; (:data event) has data- attributes."
   "children" "children: what stands between the opening and the closing tag of a component"
   "request" "request: a parameter with this name is the request (the namespace lyn.http reads it)"
   "set!" "(set! name value)\n\nChanges state, in a handler."
   ":rpc" "^:rpc\n\nHandlers in the browser may call this function. It needs ^:public, ^:auth or ^{:permission \"...\"} beside it."
   ":public" "^:public\n\nEverybody may call this, also without signing in."
   ":auth" "^:auth or ^{:auth \"admin\"}\n\nWhoever is signed in may, or whoever has this role."
   ":permission" "^{:permission \"orders.refund\"}\n\nWhoever has the permission may."
   ":page" "^{:page \"/orders/{id}\"}\n\nThe address of this page. A page without it has the one of its file."
   ":shared" "^:shared\n\nThe browser may run this function's code too."
   ":rate-limit" "^{:rate-limit [30 60]}\n\nAt most 30 requests of one address in 60 seconds."
   ":admin" "^{:admin {:type :query :title \"...\"}}\n\nA panel or an action of Lyn Admin."
   ":middleware" "^{:middleware [\"name\"]}\n\nWhat runs before the page or function."})

(defn- signature [n sigs] (str/join "\n" (map #(code (cons (symbol n) (map (fn [p] (if (coll? p) p (with-meta p nil))) %))) sigs)))
(defn- marks [m] (str/join " " (for [k [:rpc :public :auth :permission :shared :get :post :put :patch :delete :rate-limit :service] :when (get m k)] (if (true? (get m k)) (str "^" k) (str "^{" k " " (code (get m k)) "}")))))

(defn- component-line [c]
  (str "<" (:name c) (apply str (map (fn [p] (str " " (:name p) (when (:default? p) (str "=" (let [t (code (:default p))] (if (string? (:default p)) t (str "{" t "}"))))))) (remove #(= 'children (:name %)) (:params c)))) (if (some #(= 'children (:name %)) (:params c)) (str ">...</" (:name c) ">") " />")))

(defn- hover-text [{:keys [unit path before] :as here} n]
  (let [root (:root unit)]
    (or (when (or (tag? here) (re-find #"^[A-Z]" n)) (when-let [c (component-named root n)] (str (component-line c) (when-let [d (or (:doc c) (:doc (:meta c)))] (str "\n\n" d)))))
        (when-let [l (local-at here n)]
          (let [{:keys [kind init pattern?]} l
                env {:ns (unit-ns unit) :locals {}}
                signal (when (seq? init) (component/signals (when (symbol? (first init)) (symbol (name (first init))))))
                fn-params (when (and (seq? init) (#{'fn 'fn*} (first init))) (some #(when (vector? %) %) (if (seq? (second init)) (map first (rest init)) (rest init))))]
            (cond (= :param kind) (str n "\n\nA parameter" (when (= "children" n) ": what stands between the component's tags"))
                  (= :caught kind) (str n "\n\nThe error that was caught (" init "); (ex-message " n ") is its text")
                  (= :each kind) (str n "\n\nEach of " (code init))
                  fn-params (str (signature n [fn-params]) "\n\nA function of this component")
                  signal (str n "  " (code init) "\n\n" (case signal :state (str "State: it reads as a plain value, and a handler changes it with (set! " n " ...)") :context "State that components with the same name share" :live "What the server answers, kept up to date" "What the address answers"))
                  :else (str n "  " (code init) (when (and unit (not pattern?) (r/some-form #(and (symbol? %) (some (fn [b] (and (= (name %) (:name b)) (seq? (:init b)) (component/signals (first (:init b))))) (bindings-of (top-form-at unit (:line here))))) init)) "\n\nComputed: it follows the state that it is made of")))))
        (when-let [t (words n)] t)
        (when-let [^clojure.lang.Var v (and unit (var-at unit n))]
          (let [{f :function} (function-of v) m (if f (:meta f) (meta v))]
            (str (when-let [t (not-empty (marks m))] (str t "\n"))
                 (if-let [sigs (if f (map first (:sigs f)) (:arglists (meta v)))] (signature (name (.sym v)) sigs) (str (.sym v)))
                 (when-let [d (or (:doc f) (:doc m))] (str "\n\n" d)) "\n\n" (ns-name (.ns v))))))))

(defn- hover [p]
  (when-let [here (at p)]
    (when-let [n (token here)]
      (when-let [t (hover-text here (str/replace n #"^#'|^'" ""))]
        (let [[head & more] (str/split t #"\n\n" 2)]
          {:contents {:kind "markdown" :value (str "```clojure\n" head "\n```" (when more (str "\n\n" (first more))))}})))))

;; ------------------------------------------------------------------------------------------------
;; Definition and outline

(defn- location [^Path p line col n]
  (let [l (dec (long (or line 1))) c (dec (long (or col 1)))] {:uri (uri-of p) :range {:start {:line l :character c} :end {:line l :character (+ c (count n))}}}))

(defn- definition [p]
  (when-let [here (at p)]
    (when-let [n (token here)]
      (let [unit (:unit here) of (fn [u d] (let [pl (r/place (:symbol d))] (location (:path u) (or (:line pl) (:line d)) (:col pl) (str (:name d)))))]
        (or (when-let [c (and (re-find #"^[A-Z]" n) (component-named (:root unit) n))] (of (:unit c) c))
            (when-let [l (local-at here n)] (location (:path here) (:line l) (:col l) n))
            (when-let [^clojure.lang.Var v (and unit (var-at unit n))]
              (if-let [{u :unit f :function} (function-of v)] (of u f)
                      (let [{:keys [file line column]} (meta v) ^Path root (:root unit)
                            q (when (and root file) (.normalize (.resolve root (str file))))]
                        (when (and q (.startsWith ^Path q root) (file? q))
                          (let [text (nth (str/split (Files/readString q) #"\n" -1) (dec (long (or line 1))) "") i (.indexOf ^String text (name (.sym v)))]
                            (location q line (if (neg? i) (or column 1) (inc i)) (name (.sym v)))))))))))))

(defn- outline [p]
  (let [path (file-of (get-in p ["textDocument" "uri"])) u (@units path)]
    (vec (for [d (sort-by :line (concat (:components u) (:functions u)))
               :let [pl (r/place (:symbol d)) l (dec (long (or (:line pl) (:line d)))) c (dec (long (or (:col pl) 1))) range {:start {:line l :character c} :end {:line l :character (+ c (count (str (:name d))))}}]]
           {:name (str (:name d)) :kind (if (string? (:name d)) 5 12) :range range :selectionRange range}))))

;; ------------------------------------------------------------------------------------------------
;; Completion

(def ^:private tags (str/split "a abbr address article aside audio b blockquote br button canvas caption code col colgroup data dd del details dialog div dl dt em fieldset figcaption figure footer form h1 h2 h3 h4 h5 h6 header hr i iframe img input ins kbd label legend li link main mark menu meta meter nav ol optgroup option output p picture pre progress q s samp section select small source span strong sub summary sup svg table tbody td template textarea tfoot th thead time tr u ul var video" #" "))
(def ^:private attributes (str/split "class style id key href src alt title name value type placeholder disabled checked selected required readonly multiple maxlength minlength min max step pattern rows cols for role tabindex lang dir hidden autofocus autocomplete action method target rel width height permission aria-label aria-live aria-current data- on-click on-input on-change on-submit on-key-down on-key-up on-focus on-blur on-mouse-enter on-mouse-leave on-pointer-down on-pointer-move on-pointer-up on-drag-start on-drag-over on-drop on-scroll" #" "))
(def ^:private event-words [":value" ":checked" ":key" ":code" ":shift" ":ctrl" ":alt" ":meta" ":x" ":y" ":name" ":id" ":data" ":form" ":file" ":files" ":type" ":scroll-top"])
(def ^:private specials ["if" "do" "let" "fn" "loop" "recur" "quote" "set!" "try" "catch" "finally" "throw" "event" "children"])

(defn- open-tag
  "The name of the tag whose attributes are being written, or nil."
  [^String text]
  (loop [i (dec (count text)) depth 0 steps 0]
    (when (and (>= i 0) (< steps 5000))
      (let [c (.charAt text i)]
        (cond (= c \}) (recur (dec i) (inc depth) (inc steps))
              (= c \{) (if (zero? depth) nil (recur (dec i) (dec depth) (inc steps)))
              (pos? depth) (recur (dec i) depth (inc steps))
              (= c \") (let [j (.lastIndexOf text "\"" (int (dec i)))] (when (>= j 0) (recur (dec j) depth (inc steps))))
              (= c \>) nil
              (= c \<) (second (re-find #"^<([A-Za-z][A-Za-z0-9.-]*)\s" (subs text i (min (count text) (+ i 80)))))
              :else (recur (dec i) depth (inc steps)))))))

(defn- item [kind label & [detail]] (cond-> {:label label :kind kind} detail (assoc :detail detail)))

(defn- keywords-used [root]
  (let [out (volatile! #{})]
    (doseq [u (vals @units) :when (= root (:root u)), f (:forms u)]
      (r/some-form (fn [x] (cond (keyword? x) (vswap! out conj (str x)) (and (map? x) (:keys x) (every? symbol? (:keys x))) (vswap! out into (map #(str ":" (name %)) (:keys x)))) false) f))
    @out))

(defn- of-var [n ^clojure.lang.Var v]
  (let [m (meta v)] (item (cond (:lyn/component m) 7 (:macro m) 14 (or (:arglists m) (function-of v)) 3 :else 6) n (when-let [a (or (:arglists m) (some->> (function-of v) :function :sigs (map first)))] (binding [*print-meta* false] (pr-str (apply list a)))))))

(defn- completion [p]
  (if-let [{:keys [before all-before line unit] :as here} (at p)]
    (let [root (:root unit) n (unit-ns unit)
          comps (for [u (vals @units) :when (= root (:root u)) c (:components u)] c)
          starts (fn [prefix items] (vec (filter #(str/starts-with? (str/lower-case (:label %)) (str/lower-case prefix)) items)))]
      (if-let [[_ prefix] (re-find #"(?:^|[\s({\[>])</?([A-Za-z][\w.-]*)?$" before)]
        (starts (or prefix "") (concat (map #(item 7 (:name %) (component-line %)) (sort-by :name comps)) (map #(item 10 %) tags)))
        (if-let [[_ prefix] (re-find #"\^\{?(:?[\w-]*)$" before)]
          (starts prefix (map #(item 14 % (first (str/split (words %) #"\n"))) [":rpc" ":public" ":auth" ":permission" ":page" ":shared" ":rate-limit" ":admin" ":middleware"]))
          (if-let [prefix (re-find #":[\w.*!?-]*$" before)]
            (starts prefix (map #(item 10 %) (sort (into (keywords-used root) event-words))))
            (if-let [[_ a prefix] (re-find #"([\w.-]+)/([\w*!?<>=+-]*)$" before)]
              (let [target (or (get (ns-aliases n) (symbol a)) (find-ns (symbol a)))]
                (starts prefix (when target (map (fn [[s v]] (of-var (str s) v)) (sort-by key (ns-publics target))))))
              (if-let [tag (and (re-find #"(\s)[\w-]*$" before) (open-tag all-before))]
                (let [prefix (re-find #"[\w-]*$" before) c (component-named root tag)]
                  (starts prefix (if c (concat (map #(item 5 (str (:name %))) (:params c)) [(item 5 "key")]) (map #(item 5 %) attributes))))
                (let [prefix (or (re-find #"[^\s()\[\]{}\"`,;<>@^~=]*$" before) "")]
                  (starts prefix (concat (map #(item 6 % ) (distinct (map :name (some-> unit (top-form-at line) bindings-of))))
                                         (map #(item 14 %) specials)
                                         (map #(item 9 (str %)) (keys (ns-aliases n)))
                                         (for [[s v] (sort-by key (ns-map n)) :when (var? v)] (of-var (str s) v)))))))))))
    []))

;; ------------------------------------------------------------------------------------------------
;; The conversation

(defn- answer [method p]
  (case method
    "initialize" {:serverInfo {:name "lynclj" :version LynConfig/VERSION}
                  :capabilities {:textDocumentSync {:openClose true :change 1 :save true}
                                 :completionProvider {:triggerCharacters ["<" "/" ":" "^" " "]}
                                 :hoverProvider true :definitionProvider true :documentSymbolProvider true}}
    "shutdown" nil
    "textDocument/hover" (hover p)
    "textDocument/definition" (definition p)
    "textDocument/documentSymbol" (outline p)
    "textDocument/completion" (completion p)
    ::unknown))

(defn- tree [x]
  (cond (instance? java.util.Map x) (into {} (map (fn [[k v]] [k (tree v)])) x) (instance? java.util.List x) (mapv tree x) :else x))

(defn serve
  "Answers until the editor says exit; the exit status."
  []
  (let [in (BufferedInputStream. System/in)
        out System/out
        queue (LinkedBlockingQueue. 10000)
        dirty (atom {})  ; root or file -> the file that changed last
        change (fn [d wait] (when-let [f (file-of (get d "uri"))] (swap! dirty assoc (or (root-of f) f) [f (+ (System/currentTimeMillis) (long wait))]) f))]
    ;; whatever an app's file prints while it is loaded must not end up between the messages
    (System/setOut (PrintStream. System/err true))
    (doto (Thread. ^Runnable (fn [] (loop [] (let [m (try (read-message in) (catch Exception _ nil))] (.put queue (or m ::end)) (when m (recur))))) "lynclj-lsp-reader") (.setDaemon true) (.start))
    (binding [*out* (java.io.OutputStreamWriter. System/err)]
      (loop [over false]
        (let [due (when (seq @dirty) (apply min (map second (vals @dirty))))
              m (if due (.poll queue (max 0 (- (long due) (System/currentTimeMillis))) TimeUnit/MILLISECONDS) (.take queue))]
          (cond
            (nil? m) (do (doseq [[k [f t]] @dirty :when (<= (long t) (System/currentTimeMillis))]
                           (swap! dirty dissoc k)
                           (try (check! out f) (catch Throwable t (.println System/err (str "lynclj lsp: " (or (.getMessage t) t))))))
                         (recur over))
            (= ::end m) 1
            :else
            (let [m (try (LynJson/parse m) (catch Throwable _ nil))
                  m (if (instance? java.util.Map m) (into {} m) {})
                  id (get m "id") method (get m "method") p (get m "params") p (if (instance? java.util.Map p) (tree p) {})]
              (if (= "exit" method)
                (if over 0 1)
                (do
                  (try
                    (case method
                      "textDocument/didOpen" (let [d (get p "textDocument")] (when-let [f (change d 0)] (swap! open-files assoc f (str (get d "text")))))
                      "textDocument/didChange" (when-let [t (get (last (get p "contentChanges")) "text")]
                                                 (when-let [f (change (get p "textDocument") 200)] (swap! open-files assoc f t) (remember! (root-of f) f t)))
                      "textDocument/didSave" (change (get p "textDocument") 0)
                      "textDocument/didClose" (when-let [f (change (get p "textDocument") 0)] (swap! open-files dissoc f))
                      (when (and (string? method) (some? id))
                        (let [a (answer method p)]
                          (send! out (if (= ::unknown a) {:id id :error {:code -32601 :message (str "lynclj lsp doesn't know " method)}} {:id id :result a})))))
                    (catch Throwable t (when (some? id) (send! out {:id id :error {:code -32603 :message (str (or (.getMessage t) t))}}))))
                  (recur (or over (= "shutdown" method))))))))))))
