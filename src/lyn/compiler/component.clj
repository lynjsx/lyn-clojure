(ns lyn.compiler.component
  "One component: what the server runs, and the browser code for what follows state. The server draws all of the page;
  the places that move get marks, and the values of the server that they need go into the page, each one only when the
  server's own part of the conditions around it holds."
  (:require [clojure.string :as str]
            [lyn.compiler.js :as js]
            [lyn.compiler.reader :as r :refer [fail]])
  (:import (dev.lyn.clojure Html)
           (java.util IdentityHashMap)))

(set! *warn-on-reflection* true)

;; ------------------------------------------------------------------------------------------------
;; What a component takes

(defn params-of
  "[title count] or [{:keys [title] :or {count 1} :as props}] as [{:name :tag :default :optional?}]; :all says the name of all props."
  [v]
  (letfn [(one [sym ors]
            (when (or (namespace sym) (= '& sym)) (fail "A component's parameters are names: [title count], or one map as in [{:keys [title] :or {title \"\"}}]" v))
            (let [bare (with-meta sym nil)]
              (cond-> {:name bare :tag (:tag (meta sym))} (contains? ors bare) (assoc :default (get ors bare) :default? true))))]
    (if (and (= 1 (count v)) (map? (first v)))
      (let [m (first v)]
        (when-let [x (first (remove #{:keys :or :as} (keys m)))] (fail (str "A component's map of parameters has :keys, :or and :as, not " x) m))
        {:params (mapv #(one % (:or m)) (:keys m)) :all (:as m)})
      (do (when-let [x (first (remove symbol? v))] (fail "A component's parameters are names: [title count], or one map as in [{:keys [title] :or {title \"\"}}]" (or (r/place x) v)))
          {:params (mapv #(one % nil) v)}))))

(def signals '{state :state context :context live :live call :call})

(defn- core-named [env form]
  (when (and (seq? form) (symbol? (first form)) (nil? (js/local env (first form))))
    (let [v (js/resolved env (first form))]
      (when (and (var? v) (= "lyn.core" (str (.name (.ns ^clojure.lang.Var v))))) (signals (.sym ^clojure.lang.Var v))))))

(defn component-tag? [m] (and (r/markup? m) (:tag m) (Character/isUpperCase (.charAt ^String (:tag m) 0))))

(defn interactive?
  "Whether a component has state or handlers of its own."
  [ns form]
  (let [env {:ns ns :locals {}}]
    (boolean (r/some-form (fn [x] (or (core-named env x)
                                      (and (r/markup? x) (some (fn [a] (and (string? (:name a)) (js/handler-name? (:name a)) (r/exprs? (:value a)))) (:attrs x)))))
                          form))))

(defn- shows-children-once?
  "Whether a component without state shows its children in one place that is always there or there once."
  [c]
  (let [all (volatile! 0) shown (volatile! 0)]
    (r/some-form (fn [x] (when (= 'children x) (vswap! all inc)) false) (apply list (:body c)))
    (letfn [(look [m] (doseq [k (:kids m)] (cond (r/markup? k) (when-not (component-tag? k) (look k)) (and (r/exprs? k) (= ['children] (:forms k))) (vswap! shown inc))))
            (tail [f] (cond (r/markup? f) (look f)
                            (and (seq? f) ('#{let do} (first f))) (tail (last f))))]
      (tail (last (:body c))))
    (= 1 @all @shown)))

;; ------------------------------------------------------------------------------------------------
;; Regions: the values of the server that a piece of browser code reads

(defn- region [cx obj] {:out (volatile! []) :obj obj :cx cx :ids (IdentityHashMap.) :have (volatile! {})})

(declare plain server-node)

(defn- aliases-in [env form]
  (let [syms (js/symbols-in form)]
    (vec (mapcat (fn [s] (when-let [l (js/local env s)] (when (= :alias (:k l)) [(with-meta s nil) (:tmp l)]))) syms))))

(defn- on-server
  "The form as the server can run it at the region's place."
  [env form]
  (let [as (aliases-in env form)
        f (plain (:cx (:region env)) env form)]
    (if (seq as) (list 'clojure.core/let as f) f)))

(defn- guarded [guards form] (if (empty? guards) form (list 'if (if (next guards) (cons 'clojure.core/and guards) (first guards)) form nil)))

(defn- bind-ahead
  "Works a form out in front of the region's place: the name of its value."
  [env form]
  (let [{:keys [out ^IdentityHashMap ids]} (:region env)]
    (or (.get ids form)
        (let [t (gensym "ahead__")]
          (vswap! out conj {:bind t :form (guarded (:guards env) (on-server env form))})
          (.put ids form t)
          t))))

(defn- asks-only?
  "In a handler: a question about values of the server that can be asked while the page is drawn, before anybody clicks."
  [env form]
  (every? (fn [s] (or (#{:server :alias} (:k (js/local env s)))
                      (and (nil? (js/local env s)) ('#{= not= not == < > <= >= and or some? nil? true? false? empty? contains? get get-in count zero? pos? neg? boolean some} s))))
          (js/symbols-in form)))

(defn- known [env form]
  (cond
    (symbol? form) (let [l (js/local env form)] (case (:k l) :alias (:tmp l) :server form nil (if (js/moves? env form) nil form) nil))
    (js/constant? form) form
    (js/moves? env form) nil
    (and (:handler? env) (not (asks-only? env form))) nil
    :else (bind-ahead env form)))

(defn- key-name! [cx wanted]
  (let [w (js/js-ident wanted)
        n (get (vswap! (:keys cx) update w (fnil inc 0)) w)]
    (if (= 1 n) w (recur cx (str w "_" n)))))

(defn- capture [env form]
  (let [{:keys [out obj cx have]} (:region env)
        l (js/local env form)
        value (if (symbol? form) (if (= :alias (:k l)) (:tmp l) form) (bind-ahead env form))
        guards (if (or (not (symbol? form)) (= :alias (:k l))) [] (:guards env))
        id [(or (:id l) value) guards]
        k (or (get @have id)
              (let [k (or (get @(:shared-keys cx) (:id l)) (key-name! cx (if (symbol? form) (name form) "k")))]
                (when (and (:id l) (= "p" obj)) (vswap! (:shared-keys cx) assoc (:id l) k))
                (vswap! have assoc id k)
                (vswap! out conj {:cap k :form (guarded guards value) :guards guards})
                k))]
    (str "$.r(" obj "." k ")")))

(defn- both [a b] (cond (nil? a) b (nil? b) a :else (list 'clojure.core/and a b)))
(defn- either [a b] (when (and a b) (list 'clojure.core/or a b)))

(defn- may
  "Whether the form can be true (or false) for some state, as far as the server knows: a form for the server, or nil when it may."
  [env form yes]
  (if-let [k (let [x (known env form)] (when (or x (and (js/constant? form))) [x]))]
    (if yes (list 'clojure.core/boolean (first k)) (list 'clojure.core/not (first k)))
    (let [l (js/local env form)
          f (when (seq? form) (first form))
          f (when (and (symbol? f) (nil? (js/local env f))) (symbol (name f)))]
      (cond
        (:init l) (may (assoc (:env l) :region (:region env) :guards []) (:init l) yes)
        (= 'and f) (if yes (reduce both nil (map #(may env % true) (rest form))) (reduce (fn [a b] (if a (either a b) nil)) (or (may env (second form) false) nil) (map #(may env % false) (nnext form))))
        (= 'or f) (if yes (reduce (fn [a b] (if a (either a b) nil)) (may env (second form) true) (map #(may env % true) (nnext form))) (reduce both nil (map #(may env % false) (rest form))))
        (= 'not f) (may env (second form) (not yes))
        (= 'boolean f) (may env (second form) yes)
        ;; (= true x) is true only where x is
        (= 'true? f) (when yes (may env (second form) true))
        (and (#{'= '==} f) (= 3 (count form)) (some true? (rest form))) (when yes (may env (first (remove true? (rest form))) true))
        (= 'if f) (let [[_ c a b] form] (either (both (may env c true) (may env a yes)) (both (may env c false) (may env b yes))))
        (nil? f) nil
        :else (let [x (js/expand env form)] (when-not (identical? x form) (when ('#{if and or} (first x)) (may env x yes))))))))

(defn- ahead-forms
  "The region's own work as let bindings; scope: where the captures go."
  [rg]
  (vec (mapcat (fn [{:keys [bind cap form guards]}]
                 (if bind [bind form]
                     ['_ (let [c (list '.cap 'lyn__ cap form)] (if (seq guards) (guarded guards c) c))]))
               @(:out rg))))

(defn- row-form [rg]
  (let [caps (filter :cap @(:out rg))]
    (list 'clojure.core/let (vec (mapcat (fn [{:keys [bind form]}] (when bind [bind form])) @(:out rg)))
          (cons 'dev.lyn.clojure.Scope/row [(vec (mapcat (fn [{:keys [cap form]}] [cap form]) caps))]))))

;; ------------------------------------------------------------------------------------------------
;; let in browser code: what doesn't move stays the server's, worked out ahead

(defn- region-let [env bindings]
  (if (or (nil? (:region env)) (:handler? env))
    (#'js/let-stmts env bindings)
    (reduce (fn [[env code] [pattern init]]
              (if (or (js/moves? env init) (js/constant? init) (js/stays? env init))
                (let [[e c] (#'js/let-stmts env [pattern init])]
                  [(if (and (symbol? pattern) (not (and (seq? init) ('#{fn fn*} (first init))))) (update-in e [:locals (with-meta pattern nil)] assoc :init init :env env) e) (str code c)])
                (let [names (js/bound-names pattern)
                      tmps (mapv #(gensym (str (name %) "__")) names)
                      out (:out (:region env))]
                  (if (symbol? pattern)
                    (vswap! out conj {:bind (first tmps) :form (guarded (:guards env) (on-server env init))})
                    (let [t (gensym "parts__")]
                      (vswap! out conj {:bind t :form (guarded (:guards env) (list 'clojure.core/let [(r/plain pattern) (on-server env init)] (vec names)))})
                      (doseq [[i x] (map-indexed vector tmps)] (vswap! out conj {:bind x :form (list 'clojure.core/nth t i nil)}))))
                  [(reduce (fn [e [n t]] (assoc-in e [:locals (with-meta n nil)] {:k :alias :tmp t :id t})) env (map vector names tmps)) code])))
            [env ""] (partition 2 bindings))))

;; ------------------------------------------------------------------------------------------------
;; What the server runs, without marks

(defn- static-list?
  "A for whose bindings are the server's: each row's values are worked out there."
  [env form]
  (and (:region env) (not (:handler? env)) (seq? form) (= 'for (first form)) (nil? (js/local env 'for)) (vector? (second form)) (= 3 (count form))
       (not (js/moves? env (second form)))
       (some r/markup? (tree-seq #(and (coll? %) (not (r/exprs? %)) (not (map? %))) seq (nth form 2)))))

(defn- rows-js [env form]
  (let [cx (:cx (:region env))
        [_ bindings body] form
        q (js/fresh (:sc env) "q$")
        inner (region cx q)
        names (mapcat (fn [[k v]] (cond (= :let k) (mapcat js/bound-names (take-nth 2 v)) (keyword? k) nil :else (js/bound-names k))) (partition 2 bindings))
        aliased (aliases-in env bindings)
        env2 (assoc (reduce (fn [e n] (assoc-in e [:locals (with-meta n nil)] {:k :server :id (gensym "row")})) env names) :region inner :guards [])
        ;; what was worked out ahead outside stays readable inside a row under its own name
        code (js/emit env2 body)
        t (gensym "rows__")
        k (key-name! cx "rows")
        {:keys [out obj]} (:region env)
        loop-form (list 'clojure.core/mapv 'clojure.core/identity (list 'clojure.core/for (plain cx env bindings) (row-form inner)))]
    (vswap! out conj {:bind t :form (guarded (:guards env) (if (seq aliased) (list 'clojure.core/let aliased loop-form) loop-form))})
    (vswap! out conj {:cap k :form t})
    (str "$.rows(" obj "." k ").map((" q ") => $.show(" code "))")))

(declare markup-forms)

(defn- drop-handlers [m] (assoc m :attrs (vec (remove #(and (string? (:name %)) (js/handler-name? (:name %))) (:attrs m)))))

(defn plain
  "A form for the server: markup becomes calls that write it, and what was worked out ahead isn't worked out again."
  [cx env form]
  (let [^IdentityHashMap ids (:ids (:region env))
        t (when (and ids (not (symbol? form)) (not (js/constant? form))) (.get ids form))]
    (cond
      t t
      (r/markup? form) (server-node cx env form)
      (r/quasi? form) (r/plain form)
      (and (seq? form) (= 'set! (first form)) (symbol? (second form))) (fail "State changes in a handler, not while the page is drawn" form)
      :else (let [y (r/walk #(plain cx env %) form)]
              (if (and (instance? clojure.lang.IObj y) (::r/line (meta y))) (vary-meta y #(not-empty (dissoc % ::r/line ::r/col))) y)))))

(defn- chunked [ops]
  ;; the JVM takes functions up to 64 KB
  (if (< (count ops) 60) ops (map (fn [part] (list (list* 'clojure.core/fn [] part))) (partition-all 30 ops))))

(defn- joined
  "The calls that write ops: strings, and functions that give a call (or a string, or nil)."
  [ops]
  (->> (mapv #(if (string? %) % (%)) ops)
       (reduce (fn [out op] (cond (or (nil? op) (= "" op)) out
                                  (and (string? op) (string? (peek out))) (conj (pop out) (str (peek out) op))
                                  :else (conj out op))) [])
       (map (fn [op] (cond (not (string? op)) op
                           (< (count op) 16000) (list '.raw 'h__ op)
                           :else (cons 'do (map #(list '.raw 'h__ (apply str %)) (partition-all 16000 op))))))
       chunked))

(defn- node-form [ops element?]
  (list 'clojure.core/let ['h__ '(dev.lyn.clojure.Html.)] (cons 'do (joined ops)) (list '.node 'h__ element?)))

(defn- component-var [target] (list 'var (symbol (str (:ns target)) (:name target))))

(defn- props-form [cx env m value-of]
  (let [target (get (:components cx) (:tag m))]
    (when-not target ((:no-component cx) (:tag m) m))
    (let [names (set (map (comp name :name) (:params target)))
          attrs (for [{n :name v :value :as a} (:attrs m) :when (not (#{"key" "permission"} n))]
                  (if (= :spread n) a
                      (let [k (js/prop-key n)]
                        (when-not (or (:all target) (names k))
                          (fail (str "<" (:tag m) "> has no parameter " k (when-let [near (first (filter #(<= ((:distance cx) k %) 2) names))] (str ": did you mean " near))
                                     (when (seq names) (str ". It takes " (str/join ", " (map (comp name :name) (:params target)))))) a))
                        (assoc a :key k))))
          kids (:kids m)]
      (when (and (seq kids) (not (or (names "children") (:all target)))) (fail (str "<" (:tag m) "> shows nothing that stands between its tags: it has no parameter `children`") m))
      (doseq [[k n] (frequencies (keep :key attrs)) :when (> n 1)] (fail (str "<" (:tag m) "> gets " k " twice") m))
      (let [base (vec (concat (mapcat (fn [{:keys [key value]}] (when key [(keyword key) (cond (js/handler-name? key) nil (r/exprs? value) (do (when (next (:forms value)) (fail (str key "={ } holds one form") value)) (value-of (first (:forms value)))) :else value)])) attrs)
                              (when (seq kids) [:children (value-of (with-meta (r/->Markup nil [] kids) (meta m)))])))
            spreads (for [a attrs :when (= :spread (:name a))] (value-of (first (:forms (:value a)))))
            given (cons 'clojure.core/array-map base)]
        (if (seq spreads) (concat ['clojure.core/merge] spreads [given]) given)))))

(defn- static-attr [n v] (Html/attribute (js/attr-name n) v))

(defn- element-ops
  "What writes an element; hooks say what is done with the parts that move, or nil when nothing here has marks."
  [cx env m hooks]
  (let [{:keys [tag attrs kids]} m
        lower (str/lower-case tag)
        ;; between the tags of a textarea is text and nothing else: what follows state there is its value
        text? (and (= "textarea" lower) (some r/exprs? kids) (not-any? #(#{"value" "html"} (:name %)) attrs))
        _ (when-let [k (and text? (first (remove #(or (string? %) (r/exprs? %)) kids)))] (fail "A textarea holds text only" (or (r/place k) m)))
        attrs (if text? (conj (vec attrs) {:name "value" :value (with-meta (r/->Exprs [(with-meta (cons 'clojure.core/str (mapcat #(if (string? %) [%] (:forms %)) kids)) (meta m))]) (meta m))}) attrs)
        kids (if text? [] kids)
        attr (fn [n] (first (filter #(= n (:name %)) attrs)))
        value (when (#{"textarea" "select"} lower) (attr "value"))
        html (attr "html")
        permission (attr "permission")
        el (volatile! nil)
        mark! (fn [] (or @el (vreset! el ((:next-el hooks)))))
        form-of (fn [v] (if (r/exprs? v) (do (when (next (:forms v)) (fail "{ } holds one form here" v)) (first (:forms v))) v))
        moving (fn [v] (and hooks (r/exprs? v) (js/moves? env v)))
        _ (when-let [[n] (first (filter (fn [[_ c]] (> c 1)) (frequencies (keep #(when (string? (:name %)) (js/attr-name (:name %))) attrs))))] (fail (str "<" tag "> has " n " twice") m))
        _ (when (and html (seq kids)) (fail (str "<" tag " html=...> has its content already: nothing can stand between its tags") m))
        special (volatile! nil)
        parts (vec (for [{n :name v :value :as a} attrs :when (not (#{"key" "permission"} n))]
                     (cond
                       (= :spread n) (let [f (form-of v)] (when (moving v) (fail "{& ...} is for the server: name the attributes that follow state" (or (r/place v) m))) (fn [] (list '.attrs 'h__ (plain cx env f))))
                       (js/handler-name? n) (do (when-not (r/exprs? v) (fail (str n " needs code in { }") a)) (when (empty? (:forms v)) (fail (str n " has no code") a))
                                                (if hooks (let [x ((:event hooks) env (mark!) (js/event-name n) v)] (fn [] (x))) ""))
                       (re-find #"(?i)^(on|srcdoc$)" n) (fail (str n " can't be set: a handler is on-click={...}") a)
                       (or (identical? a value) (identical? a html))
                       (let [f (form-of v)
                             x (if (moving v) ((:attr hooks) env (mark!) (:name a) v) (fn [] (list 'do (plain cx env f))))]
                         (vreset! special [(if (identical? a html) :html (keyword lower)) x])
                         (if (identical? a html) " data-pe-html=\"\"" ""))
                       (moving v) (let [x ((:attr hooks) env (mark!) (js/attr-name n) v)] (fn [] (list '.attr 'h__ (js/attr-name n) (x))))
                       (or (not (r/exprs? v)) (js/constant? (form-of v))) (static-attr n (form-of v))
                       :else (let [f (form-of v)] (fn [] (list '.attr 'h__ (js/attr-name n) (plain cx env f)))))))
        inner (fn [] (vec (mapcat (fn [k] (markup-forms cx env k hooks)) kids)))
        [kind x] @special
        body (case kind
               :html [(fn [] (list '.html 'h__ (x)))]
               :textarea [(fn [] (list '.textarea 'h__ (x)))]
               :select (concat [(fn [] (list '.select 'h__ (x)))] (inner) [(fn [] '(.selected h__))])
               (inner))
        ops (concat [(str "<" tag)] parts [(fn [] (if @el (list '.mark 'h__ @el) nil)) ">"] body (when-not (r/void-tags lower) [(str "</" tag ">")]))]
    (when (#{"script" "base" "style"} lower) (when (js/moves? env m) (fail (str "<" tag "> can't follow state") m)))
    (if permission
      (let [f (form-of (:value permission))] [(fn [] (list 'if (list 'dev.lyn.clojure.Scope/allowed (plain cx env f)) (cons 'do (joined ops)) nil))])
      ops)))

(defn- component-form [cx env m]
  (let [p (props-form cx env m #(plain cx env %))
        perm (first (filter #(= "permission" (:name %)) (:attrs m)))
        call (list '.comp 'h__ (:tag m) (component-var (get (:components cx) (:tag m))) p)]
    (if perm (list 'if (list 'dev.lyn.clojure.Scope/allowed (let [v (:value perm)] (if (r/exprs? v) (plain cx env (first (:forms v))) v))) call nil) call)))

(defn- markup-forms
  "Ops for a child of an element."
  [cx env k hooks]
  (cond
    (string? k) [(Html/escape k)]
    (r/exprs? k) (let [form (first (:forms k))]
                   (when (next (:forms k)) (fail "{ } holds one form: put several in (do ...) or in <>...</>" (or (r/place (second (:forms k))) k)))
                   (if (and hooks (js/moves? env form)) [((:place hooks) env form)] [(fn [] (list '.put 'h__ (plain cx env form)))]))
    (nil? (:tag k)) (mapcat #(markup-forms cx env % hooks) (:kids k))
    (component-tag? k) (if (and hooks (js/moves? env k)) [((:component hooks) env k)] [(fn [] (component-form cx env k))])
    :else (element-ops cx env k hooks)))

(defn- one-element? [m] (and (:tag m) (not (component-tag? m)) (not-any? #(= "permission" (:name %)) (:attrs m))))

(defn server-node [cx env m]
  (node-form (vec (markup-forms cx env m nil)) (boolean (one-element? m))))

;; ------------------------------------------------------------------------------------------------
;; In both: components in browser code, functions of a component

(declare drawn)

(defn- script-name [sc k wanted make]
  (or (get @(:named sc) k)
      (let [n (js/fresh sc wanted)]
        (vswap! (:named sc) assoc k n)
        (js/part! sc (str "const " n " = " (make) ";"))
        n)))

(defn- component-js [cx env m]
  (let [target (get (:components cx) (:tag m))]
    (when-not target ((:no-component cx) (:tag m) m))
    (if (and (:region env) (not (:handler? env)) (not (js/moves? env m)) (not (:interactive? target)))
      (str "$.show(" (capture env m) ")")
      (let [sc (:sc env)
            _ (props-form cx env m (constantly nil))
            _ (js/uses-module! sc "components")
            form (script-name sc [:component (:name target)] (:name target)
                              (fn [] (try (drawn cx target sc)
                                          (catch clojure.lang.ExceptionInfo x
                                            (if (:lyn/drawn (ex-data x)) (throw x)
                                                (throw (ex-info (str "The browser has to draw <" (:name target) "> here, because it follows state or has some of its own, and line " (:line (ex-data x)) " of " (:display target)
                                                                     " can't run there: " (ex-message x)) (merge (ex-data x) (r/place m) {:lyn/drawn true :col (:col (r/place m)) :file nil}))))))))
            attrs (:attrs m)
            props (for [{n :name v :value :as a} attrs :when (not (#{"key" "permission"} n))]
                    (do (when (= :spread n) (fail "{& props} is for the server: name them where the markup follows state" a))
                        (let [k (js/prop-key n)]
                          (str (js/js-prop k) ": "
                               (if (js/handler-name? k)
                                 (if (r/exprs? v) (js/handler-js env :prop v) (fail (str n " needs code in { }") a))
                                 (str "$.w(" (if (r/exprs? v) (js/emit env (first (:forms v))) (js/emit env v)) ")"))))))
            key-of (first (filter #(= "key" (:name %)) attrs))
            _ (when (some #(= "permission" (:name %)) attrs) (fail "permission=\"...\" is known on the server: ask (permitted? \"...\") in the let at the top" m))
            kids (:kids m)]
        (str "__pe.c(" form ", { " (str/join ", " props) " }"
             (when (or (seq kids) key-of) (str ", " (if (seq kids) (str "__pe.frag(" (str/join ", " (map #(#'js/kid-js env %) kids)) ")") "undefined")))
             (when key-of (str ", $.key(" (let [v (:value key-of)] (if (r/exprs? v) (js/emit env (first (:forms v))) (js/emit env v))) ")")) ")")))))

(defn- handlerish?
  "Whether a function does what only a handler does: changes state, asks the server, uses the browser."
  [env form]
  (boolean (or (r/some-form #(and (seq? %) (= 'set! (first %))) form)
               (js/waits? env (list* 'do (rest form)))
               (some (fn [s] (let [l (js/local env s)] (or (:handlerish? l) (and (nil? l) (js/browser-var? (js/resolved env s)))))) (js/symbols-in form)))))

(defn- fn-parts [form]
  (let [m (rest form) m (if (symbol? (first m)) (rest m) m)]
    (if (vector? (first m)) [m] m)))

(defn- fn-info [env sym form]
  (let [e (assoc-in env [:locals sym] {:k :local})
        ps (first (first (fn-parts form)))
        look (js/symbols-in form)]
    {:k :lfn :form form :id (gensym "fn") :async? (boolean (some #(js/waits? e %) (map #(cons 'do (rest %)) (fn-parts form)))) :handlerish? (handlerish? e form)
     :moves? (boolean (or (handlerish? e form) (js/moves? e form) look nil))
     :arity (if (and (= 1 (count (fn-parts form))) (not-any? #{'&} ps)) (count ps) -1)}))

(defn- static-fn? [info env form] (not (or (:handlerish? info) (js/moves? env form))))

(defn- local-fn-name [cx env sym l]
  (if (= :fn (:k l)) (:js l)
      (script-name (:sc env) [:fn (:id l)] (name sym)
                   (fn []
                     (let [e (assoc (or @(:env l) env) :region (:region l) :guards [] :handler? (:handlerish? l) :may-wait? (:async? l))]
                       (str "(s, p, ...a) => " (js/fn-js e (:form l) (:async? l)) "(...a)"))))))

(defn- hooks-for [cx]
  {:capture (fn [env form] (if (static-list? env form) (rows-js env form) (capture env form)))
   :guard may :known known :let region-let
   :component (fn [env m] (component-js cx env m))
   :fn-name (fn [env sym l] (local-fn-name cx env sym l))
   :source-of (:source-of cx) :distance (:distance cx) :explain (:explain cx)})

(defn- expr-js
  "A form that shows something, with rows of the server where a for has them."
  [env form]
  (js/emit env form))

;; for with rows of the server's is asked for before anything else in emit: see js/capturable?
(defn- base-env [cx sc ns] {:ns (the-ns ns) :sc sc :locals {} :guards [] :hooks (hooks-for cx)})

;; ------------------------------------------------------------------------------------------------
;; Drawn by the browser alone: a component inside markup that follows state

(defn- constant-key [form at]
  (cond (keyword? form) (subs (str form) 1) (string? form) form :else (fail "The name of a (context ...) is written out: (context :cart [])" at)))

(defn- broken [env names x] (reduce (fn [e n] (assoc-in e [:locals (with-meta n nil)] {:k :broken :error x})) env names))

(defn- drawn [cx c sc]
  (let [env (assoc (base-env cx sc (:ns c)) :drawn? true)
        env (reduce (fn [e {n :name}] (assoc-in e [:locals n] (if (= 'children n) {:k :local :js "p.children"} {:k :prop :js (str "p." (js/js-prop (name n)))}))) env (:params c))
        env (if (:all c) (assoc-in env [:locals (:all c)] {:k :broken :error (ex-info (str "`" (:all c) "` is all the props, which only the server has: name them") {:lyn/error true :line (:line c)})}) env)
        defaults (str/join ", " (map (fn [{n :name d :default}] (str (js/js-prop (name n)) ": $.w(" (js/emit env d) ")")) (:params c)))
        contexts (volatile! []) inits (volatile! "") states (volatile! [])
        code (volatile! "")
        names (volatile! {})]
    (letfn [(bindings [env ienv bs]
              (reduce (fn [[env ienv] [pattern init]]
                        (let [sig (core-named env init)]
                          (cond
                            sig (let [_ (when-not (symbol? pattern) (fail (str "(" (first init) " ...) is bound to one name") init))
                                      sym (with-meta pattern nil)
                                      n (let [w (js/js-ident sym) i (get (vswap! names update w (fnil inc 0)) w)] (if (= 1 i) w (str w "$" i)))
                                      v (js/fresh sc (name sym))
                                      value (case sig :state (second init) :context (nth init 2 nil) (fail (str "(" (first init) " ...) is for components that the server draws") init))]
                                  (vswap! inits str "const " v " = " (js/emit ienv value) "; ")
                                  (vswap! states conj (str n ": $.w(" v ")"))
                                  (when (= sig :context) (js/uses-module! sc "context") (vswap! contexts conj (str n ": " (js/js-string (constant-key (second init) init)))))
                                  [(assoc-in env [:locals sym] {:k :state :js (str "s." n)}) (assoc-in ienv [:locals sym] {:k :local :js v})])
                            (and (symbol? pattern) (seq? init) ('#{fn fn*} (first init)))
                            (let [sym (with-meta pattern nil) i (fn-info env sym init) j (js/fresh sc (name sym))
                                  e (assoc-in env [:locals sym] (assoc i :k :fn :js j))]
                              (vswap! code str "const " j " = (s, p, ...a) => " (js/fn-js (assoc e :handler? (:handlerish? i) :may-wait? (:async? i)) init (:async? i)) "(...a); ")
                              [e ienv])
                            :else
                            (let [bound (js/bound-names pattern)
                                  one (fn [e keep]
                                        (try (let [[e2 c] (#'js/let-stmts e [pattern init])] (vswap! keep str c) e2)
                                             (catch clojure.lang.ExceptionInfo x (broken e bound x))))]
                              [(one env code) (one ienv inits)]))))
                      [env ienv] (partition 2 bs)))
            (walk-body [env ienv forms]
              (doseq [f (butlast forms)] (when-not (and (seq? f) (symbol? (first f)) (= "page" (namespace (first f)))) (vswap! code str (js/stmts env f false))))
              (let [f (last forms)]
                (cond
                  (and (seq? f) (= 'let (first f)) (nil? (js/local env 'let))) (let [[e i] (bindings env ienv (second f))] (walk-body e i (nnext f)))
                  (and (seq? f) (= 'do (first f))) (walk-body env ienv (rest f))
                  :else (vswap! code str "return $.show(" (js/emit env f) "); "))))]
      (walk-body env env (:body c))
      (when (seq @contexts) (js/uses-module! sc "context"))
      (str "{ name: " (js/js-string (:name c)) (when (seq defaults) (str ", d: () => ({ " defaults " })"))
           (when (seq @states) (str ", init: (p) => { const s = {}; " @inits "return { " (str/join ", " @states) " }; }"))
           (when (seq @contexts) (str ", context: { " (str/join ", " @contexts) " }"))
           ", render: (s, p) => { " @code "} }"))))

;; ------------------------------------------------------------------------------------------------
;; Drawn by the server, alive in the browser

(defn- texty? [env form]
  (and (seq? form) (symbol? (first form)) (nil? (js/local env (first form))) (#{'str 'count 'inc 'dec '+ '- '* 'format 'quot 'pr-str 'max 'min} (first form))))

(defn- tail-if
  "if, when, cond, if-not...: the form as an if, or nil."
  [env form]
  (loop [form form n 0]
    (when (and (seq? form) (symbol? (first form)) (nil? (js/local env (first form))) (< n 8))
      (if (= 'if (first form)) form
          (when ('#{when when-not if-not cond} (symbol (name (first form)))) (recur (js/expand env form) (inc n)))))))

(defn- param-binding [{n :name tag :tag d :default :keys [default?]}]
  [n (list 'dev.lyn.clojure.Scope/prop 'props__ (keyword (name n)) (if default? (list 'clojure.core/fn [] d) nil))])

(defn compile-component
  "{:server a form that defines it, :js the browser code or nil, :modules, :calls}"
  [cx c]
  (let [cx (assoc cx :keys (volatile! {}) :shared-keys (volatile! {}))
        sc (js/script)
        env (reduce (fn [e {n :name}] (assoc-in e [:locals n] {:k :server :id (gensym "prop")})) (base-env cx sc (:ns c)) (:params c))
        env (cond-> env (:all c) (assoc-in [:locals (:all c)] {:k :server :id (gensym "all")}))
        els (volatile! 0) spots (volatile! 0)
        events (volatile! []) texts (volatile! []) attrs (volatile! []) blocks (volatile! []) page (volatile! []) contexts (volatile! []) calls (volatile! [])
        names (volatile! {})
        live (volatile! #{"clojure" "blocks"})
        state-name (fn [sym] (let [w (js/js-ident sym) i (get (vswap! names update w (fnil inc 0)) w)] (if (= 1 i) w (str w "$" i))))
        in-region (fn [env] (let [rg (region cx "p")] [rg (assoc env :region rg :guards [])]))
        with-ahead (fn [rg form] (let [a (ahead-forms rg)] (if (seq a) (list 'clojure.core/let a form) form)))
        slot (fn [env form]
               (let [[rg e] (in-region env)
                     n (vswap! spots inc)
                     text? (texty? env form)
                     code (if text? (str "$.text(" (js/emit e form) ")") (str "$.show(" (js/emit e form) ")"))]
                 (vswap! (if text? texts blocks) conj (str "\"" n "\": (s, p) => " code))
                 (fn [] (with-ahead rg (if text? (list '.text 'h__ n (plain cx e form))
                                           (list 'do (list '.from 'h__ n) (list '.put 'h__ (plain cx e form)) (list '.to 'h__ n)))))))]
    (letfn
     [(hooks []
        {:next-el #(vswap! els inc)
         :event (fn [env el event v]
                  (let [[rg e] (in-region env)]
                    (if (= event "mount")
                      (vswap! events conj (str "{ el: " el ", event: \"mount\", fn: " (js/handler-js e :mount v) " }"))
                      (vswap! events conj (str "{ el: " el ", event: " (js/js-string event) ", fn: " (js/handler-js e event v) " }")))
                    (fn [] (let [a (ahead-forms rg)] (when (seq a) (list 'clojure.core/let a nil))))))
         :attr (fn [env el n v]
                 (let [[rg e] (in-region env)
                       code (js/attr-js e n v)]
                   (vswap! attrs conj (str "{ el: " el ", attr: " (js/js-string n) ", fn: (s, p) => " code " }"))
                   (fn [] (with-ahead rg (plain cx e (first (:forms v)))))))
         :place (fn [env form] (let [x (place env form)] (if x (fn [] (list '.put 'h__ (x))) (slot env form))))
         :component (fn [env m]
                      (let [target (get (:components cx) (:tag m))
                            _ (when-not target ((:no-component cx) (:tag m) m))
                            attrs-move? (some #(or (and (string? (:name %)) (js/handler-name? (:name %))) (js/moves? env (:value %))) (filter #(r/exprs? (:value %)) (:attrs m)))]
                        (if (and (not attrs-move?) (not (:interactive? target)) (shows-children-once? target))
                          (let [kids (with-meta (r/->Markup nil [] (:kids m)) (meta m))
                                x (placed env kids)
                                bare (assoc m :kids [])
                                p (props-form cx env m (fn [f] (if (r/markup? f) ::kids (plain cx env f))))]
                            bare
                            (fn [] (list '.comp 'h__ (:tag m) (component-var target) (map #(if (= ::kids %) (x) %) p))))
                          (slot env m))))})
      (placed [env m]
        ;; markup where it is, with marks
        (let [ops (vec (markup-forms cx env m (hooks)))]
          (fn [] (node-form ops (boolean (one-element? m))))))
      (place [env form]
        ;; a thunk with the server's form when the server alone decides what is there; nil: the browser writes it
        (cond
          (not (js/moves? env form)) (fn [] (plain cx env form))
          (r/markup? form) (if (component-tag? form) nil (placed env form))
          (not (seq? form)) nil
          (and (= 'do (first form)) (= 2 (count form))) (place env (second form))
          (and (= 'let (first form)) (nil? (js/local env 'let)) (vector? (second form)) (not (js/moves? env (second form)))
               (not-any? #(core-named env %) (take-nth 2 (rest (second form)))))
          (when-let [x (and (= 3 (count form)) (place (reduce (fn [e n] (assoc-in e [:locals (with-meta n nil)] {:k :server :id (gensym "let")})) env (mapcat js/bound-names (take-nth 2 (second form)))) (nth form 2)))]
            (fn [] (list 'clojure.core/let (plain cx env (second form)) (x))))
          :else
          (when-let [[_ c a b] (tail-if env form)]
            (when-not (js/moves? env c)
              (let [x (place env a) y (when x (place env b))]
                (when (and x y) (fn [] (list 'if (plain cx env c) (x) (y)))))))))
      (root [env form]
        (cond
          (r/markup? form) (placed env (if (component-tag? form) (with-meta (r/->Markup nil [] [form]) (meta form)) form))
          :else (or (place env form)
                    (placed env (with-meta (r/->Markup nil [] [(with-meta (r/->Exprs [form]) (meta form))]) (meta form))))))
      (statement [env f]
        (let [head (when (seq? f) (first f))
              kind (when (and (symbol? head) (nil? (js/local env head))) (let [v (js/resolved env head)] (when (var? v) (get '{lyn.page/title! "title" lyn.page/head! "head"} (#'js/var-sym v)))))]
          (cond
            (not (js/moves? env f)) (fn [] ['_ (plain cx env f)])
            kind (let [[rg e] (in-region env)]
                   (vswap! page conj (str "{ kind: \"" kind "\", fn: (s, p) => $.text(" (js/emit e (second f)) ") }"))
                   (fn [] ['_ (with-ahead rg (plain cx e f))]))
            :else (fail "This runs while the page is drawn, and its value is used for nothing: what follows state is markup or a value in let; what changes state belongs in a handler" f))))
      (binding-of [env pattern init]
        ;; [env thunk of bindings]
        (let [sig (core-named env init)]
          (cond
            sig
            (let [_ (when-not (symbol? pattern) (fail (str "(" (first init) " ...) is bound to one name: [quantity (state 2)]") init))
                  sym (with-meta pattern nil)
                  _ (when (and (not= :call sig) (js/moves? env (rest init))) (fail (str "`" sym "` begins with a value that follows other state. State begins with a value of the server; what follows from state is an ordinary value in let") init))
                  n (state-name sym)
                  env2 (assoc-in env [:locals sym] {:k :state :js (str "s." n)})
                  args (rest init)]
              (case sig
                :state (do (when-not (<= (count args) 1) (fail "state has one value to begin with: (state 0)" init))
                           [env2 (fn [] [pattern (list '.state 'lyn__ n (plain cx env (first args)))])])
                :context (do (when-not (= 2 (count args)) (fail "context has a name and a value to begin with: (context :cart [])" init))
                             (js/uses-module! sc "context")
                             (vswap! contexts conj (str n ": " (js/js-string (constant-key (first args) init))))
                             [env2 (fn [] [pattern (list '.context 'lyn__ n (constant-key (first args) init) (plain cx env (second args)))])])
                :live (let [[channel call] args
                            v (when (seq? call) (js/resolved env (first call)))]
                        (when-not (and (= 2 (count args)) (js/rpc-var? v)) (fail "live has a channel and a call of an ^:rpc function, which the page asks again when the channel is told: (live \"orders\" (list-orders))" init))
                        (js/uses-module! sc "live") (js/uses-module! sc "server")
                        (vswap! (:calls sc) conj (str (.sym ^clojure.lang.Var v)))
                        (let [as (gensym "args__")]
                          [env2 (fn [] [as (plain cx env (vec (rest call)))
                                        pattern (list '.live 'lyn__ n (plain cx env channel) (str (.sym ^clojure.lang.Var v)) as (list 'clojure.core/apply (first call) as))])]))
                :call (let [[url options & more] args
                            _ (when (or (empty? args) more (not (or (nil? options) (map? options)))) (fail "call has an address, and perhaps a map of options: (call \"/api/orders\" {:method :post :lazy true})" init))
                            _ (when-let [k (first (remove #{:method :body :headers :lazy :credentials} (keys options)))] (fail (str "call has no option " (pr-str k) ": it has :method :body :headers :lazy :credentials") init))
                            _ (when-not (contains? #{nil true false} (:lazy options)) (fail ":lazy is true or false" init))
                            method (:method options)
                            _ (when-not (or (nil? method) (and (or (keyword? method) (string? method)) (#{"get" "post" "put" "patch" "delete"} (str/lower-case (name method))))) (fail ":method is :get, :post, :put, :patch or :delete" init))
                            j (js/fresh sc (name sym))
                            i (count @calls)
                            [rg e] (in-region env)
                            part (fn [k js] (str k ": (s, p) => " js))]
                        (js/uses-module! sc "call")
                        (vswap! calls conj (str "{ " (str/join ", " (cond-> [(str "vars: $.slots(" (js/js-string n) ")") (part "url" (js/emit e url)) (str "lazy: " (true? (:lazy options)))]
                                                                      method (conj (str "method: () => " (js/js-string (str/upper-case (name method)))))
                                                                      (contains? options :body) (conj (part "body" (str "$.plain(" (js/emit e (:body options)) ")")))
                                                                      (contains? options :headers) (conj (part "headers" (str "$.plain(" (js/emit e (:headers options)) ")")))
                                                                      (contains? options :credentials) (conj (part "credentials" (js/emit e (:credentials options)))))) " }"))
                        (js/part! sc (str "const " j " = (s, p) => __pe.d(s, " (js/js-string j) ", () => $.asked(s, " (js/js-string n) "));"))
                        [(assoc-in env [:locals sym] {:k :derived :js j :asks i}) (fn [] (conj (ahead-forms rg) pattern (list '.asked 'lyn__ n)))])))
            (and (symbol? pattern) (seq? init) ('#{fn fn*} (first init)) (nil? (js/local env 'fn)))
            (let [sym (with-meta pattern nil)
                  i (fn-info env sym init)
                  static? (static-fn? i env init)
                  rg (region cx "p")
                  own (volatile! nil)
                  env2 (assoc-in env [:locals sym] (assoc i :moves? (not static?) :region rg :env own))]
              (vreset! own env2)
              ;; a mistake in it is told although nothing calls it
              [env2 (fn []
                      (let [body (if (:handlerish? i) nil (plain cx (assoc env2 :region rg) init))]
                        (conj (ahead-forms rg) pattern (if (nil? body) nil (if static? body (with-meta body (meta init)))))))
               (when (:handlerish? i) #(local-fn-name cx env2 sym (get (:locals env2) sym)))])
            (js/moves? env init)
            (let [[rg e] (in-region env)
                  bound (js/bound-names pattern)]
              (if (symbol? pattern)
                (let [sym (with-meta pattern nil)
                      j (js/fresh sc (name sym))
                      code (js/emit e init)]
                  (js/part! sc (str "const " j " = (s, p) => __pe.d(s, " (js/js-string j) ", () => " code ");"))
                  [(assoc-in env [:locals sym] {:k :derived :js j :init init :env env}) (fn [] (conj (ahead-forms rg) pattern (plain cx e init)))])
                (let [[env2 _] (reduce (fn [[env2 _] n]
                                         (let [j (js/fresh sc (name n))
                                               code (js/emit e (list 'clojure.core/let [pattern init] n))]
                                           (js/part! sc (str "const " j " = (s, p) => __pe.d(s, " (js/js-string j) ", () => " code ");"))
                                           [(assoc-in env2 [:locals (with-meta n nil)] {:k :derived :js j}) nil]))
                                       [env nil] bound)]
                  [env2 (fn [] (conj (ahead-forms rg) (r/plain pattern) (plain cx e init)))])))
            :else [(reduce (fn [e n] (assoc-in e [:locals (with-meta n nil)] {:k :server :id (gensym "let")})) env (js/bound-names pattern))
                   (fn [] [(r/plain pattern) (plain cx env init)])])))
      (body [env forms]
        ;; a thunk of the form that gives the node
        (let [before (mapv #(statement env %) (butlast forms))
              f (last forms)
              wrap (fn [x] (if (seq before) (fn [] (list 'clojure.core/let (vec (mapcat #(%) before)) (x))) x))]
          (cond
            (and (seq? f) (= 'let (first f)) (nil? (js/local env 'let)))
            (let [bs (second f)
                  _ (when-not (and (vector? bs) (even? (count bs))) (fail "let needs a vector of names and values, two by two" f))
                  _ (when (empty? (nnext f)) (fail "This let shows nothing: the markup stands inside it, behind the names" f))
                  [env thunks checks] (reduce (fn [[env out checks] [p i]] (let [[e t c] (binding-of env p i)] [e (conj out t) (if c (conj checks c) checks)])) [env [] []] (partition 2 bs))
                  x (body env (nnext f))]
              (doseq [c checks] (c))
              (wrap (fn [] (list 'clojure.core/let (vec (mapcat #(%) thunks)) (x)))))
            (and (seq? f) (= 'do (first f)) (nil? (js/local env 'do))) (let [x (body env (rest f))] (wrap x))
            :else (do (r/some-form (fn [x] (when (core-named env x) (fail (str "(" (first x) " ...) belongs in the let at the top of the component, where it gets a name") x))) f)
                      (wrap (root env f))))))]
      (when (empty? (:body c)) (fail (str (:name c) " shows nothing: write its markup behind the parameters") c))
      (when-let [v (let [f (last (:body c)) f (if (and (seq? f) (= 'let (first f))) (last f) f)] (when (and (vector? f) (keyword? (first f))) f))]
        (fail (str "Markup is written as tags, not as a vector: <" (name (first v)) ">...</" (name (first v)) ">") (if (:line (meta v)) v c)))
      (let [x (body env (:body c))
            alive? (or (seq @events) (seq @texts) (seq @attrs) (seq @blocks) (seq @page) (seq @names))
            node (x)
            modules (filterv @(:modules sc) ["blocks" "clojure" "components" "context" "server" "live" "call"])
            params (vec (mapcat param-binding (map #(update % :default (fn [d] (plain cx env d))) (:params c))))
            node (if alive? (list '.done 'lyn__ node (str/join "," modules)) node)
            defs (cond-> []
                   (seq @contexts) (conj (str "context: { " (str/join ", " @contexts) " }"))
                   (seq @calls) (conj (str "calls: [" (str/join ", " @calls) "]"))
                   (seq @events) (conj (str "events: [" (str/join ",\n  " @events) "]"))
                   (seq @texts) (conj (str "texts: { " (str/join ",\n  " @texts) " }"))
                   (seq @attrs) (conj (str "attrs: [" (str/join ",\n  " @attrs) "]"))
                   (seq @blocks) (conj (str "blocks: { " (str/join ",\n  " @blocks) " }"))
                   (seq @page) (conj (str "page: [" (str/join ", " @page) "]")))]
        live
        {:server (with-meta (list 'clojure.core/defn (with-meta (symbol (:name c)) {:lyn/component true})
                                  ['props__]
                                  (list 'clojure.core/let (cond-> params (:all c) (into [(:all c) 'props__]) alive? (into ['lyn__ (list 'dev.lyn.clojure.Scope. (:name c))]))
                                        (list 'dev.lyn.clojure.Scope/shown node)))
                   {:line (:line c) :column 1})
         :js (when alive? (str "(() => { const $ = __clj;\n" (str/join "\n" @(:parts sc)) "\n__lyn.register(" (js/js-string (:name c)) ", { " (str/join ",\n" defs) " });\n})();"))
         :modules (if alive? modules [])
         :calls @(:calls sc)}))))

;; ------------------------------------------------------------------------------------------------
;; For the rest of the compiler

(def ^:private tick '(. dev.lyn.clojure.Limit tick))

(defn ticking
  "The server's form with a look at the clock in each loop: see dev.lyn.clojure.Limit."
  [form]
  (letfn [(inside [x]
            (let [y (cond (map-entry? x) [(go (key x)) (go (val x))] (seq? x) (apply list (map go x)) (record? x) x
                          (map? x) (into (empty x) (map (fn [[k v]] [(go k) (go v)])) x) (coll? x) (into (empty x) (map go) x) :else x)]
              (if (or (identical? x y) (map-entry? x)) y (with-meta y (meta x)))))
          (go [x]
            (if-not (and (seq? x) (symbol? (first x))) (inside x)
                    (let [f (first x) n (when (contains? #{nil "clojure.core"} (namespace f)) (name f))]
                      (case n
                        "quote" x
                        "recur" (with-meta (list 'do tick (inside x)) (meta x))
                        "while" (let [[_ c & body] (inside x)] (with-meta (list* f (list 'do tick c) body) (meta x)))
                        ("doseq" "dotimes") (let [[_ bs & body] (inside x)] (with-meta (list* f bs tick body) (meta x)))
                        "for" (let [[_ bs & body] (inside x)] (if (= 1 (count body)) (with-meta (list f bs (list 'do tick (first body))) (meta x)) (inside x)))
                        (inside x)))))]
    (go form)))

(defn plain-top
  "A form outside of components: markup in it becomes calls that write it, on the server."
  [cx env form]
  (if (r/some-form r/markup? form) (plain cx env form) (r/plain form)))

(defn signals-in
  "[name kind form] of each state, context and live of a component."
  [env body]
  (let [out (volatile! [])]
    (r/some-form (fn [x] (when (and (seq? x) (= 'let (first x)) (vector? (second x)))
                           (doseq [[n init] (partition 2 (second x))] (when-let [k (core-named env init)] (vswap! out conj [n k init]))))
                   false) (apply list body))
    @out))
