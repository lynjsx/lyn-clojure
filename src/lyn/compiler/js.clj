(ns lyn.compiler.js
  "Clojure as JavaScript with the same results. runtime/clojure.js has the values and functions of clojure.core that
  the browser knows; what isn't there is an error that says so, never a guess."
  (:require [clojure.string :as str]
            [lyn.compiler.reader :as r :refer [fail]]))

(set! *warn-on-reflection* true)

;; ------------------------------------------------------------------------------------------------
;; What the browser part of the library has (tests/same.mjs compares each with the JVM)

(def core-fns
  (set (map symbol (str/split (str/trim "
    + - * / inc dec quot rem mod max min abs = == not= < > <= >= compare zero? pos? neg? even? odd? identical?
    not true? false? nil? some? boolean number? integer? int? float? double? ratio? rational? pos-int? neg-int? nat-int? string? char? keyword? symbol? map? vector? set? list? seq? coll? sequential?
    associative? counted? fn? ifn? empty? any? boolean? map-entry? reversible? indexed? seqable? ident? simple-keyword? qualified-keyword? NaN? infinite?
    str pr-str print-str name namespace keyword symbol subs format char int long double rand rand-int rand-nth random-uuid parse-long parse-double parse-boolean parse-uuid
    bit-and bit-or bit-xor bit-not bit-shift-left bit-shift-right bit-test
    first second last rest next ffirst fnext nfirst nnext nth nthrest nthnext cons conj seq empty into count get get-in assoc assoc-in update update-in dissoc disj contains? find
    select-keys keys vals key val merge merge-with zipmap hash-map array-map sorted-map sorted-set sorted? hash-set set vec vector list list* peek pop subvec reverse rseq
    map mapv map-indexed mapcat filter filterv remove keep keep-indexed reduce reduce-kv reductions take take-while take-last take-nth drop drop-while drop-last butlast split-at split-with
    partition partition-all partition-by group-by frequencies distinct dedupe interleave interpose concat flatten sort sort-by range repeat repeatedly iterate cycle
    some every? not-every? not-any? apply partial comp complement constantly identity juxt fnil every-pred some-fn max-key min-key run! doall dorun tree-seq distinct? replace update-keys update-vals
    ex-info ex-message ex-data ex-cause atom deref swap! reset! memoize shuffle not-empty reduced re-find re-matches re-seq re-pattern") #"\s+"))))

;; these are listed so that the message can say why
(def not-there
  '{println "the browser has no terminal: use (browser/log x)", prn "the browser has no terminal: use (browser/log x)", print "the browser has no terminal: use (browser/log x)"
    transduce "transducers are the server's: use (reduce f init (map g xs))", sequence "transducers are the server's", eduction "transducers are the server's", completing "transducers are the server's", cat "transducers are the server's: use concat or mapcat"
    with-meta "values have no metadata there", vary-meta "values have no metadata there", meta "values have no metadata there", bigint "whole numbers have 64 bits there", bigdec "decimal numbers are the server's", numerator "work with ratios on the server", denominator "work with ratios on the server",
    +' "whole numbers have 64 bits there: use +", -' "whole numbers have 64 bits there: use -", *' "whole numbers have 64 bits there: use *"
    future "work in the background is the server's", slurp "files are the server's", spit "files are the server's", eval "code isn't made in the browser", read-string "forms aren't read in the browser"
    hash "a hash isn't promised to stay the same", sorted-map-by "a comparator of its own is the server's: sort the entries where they are shown", sorted-set-by "a comparator of its own is the server's: sort where it is shown", agent "the browser has one thread", ref "the browser has one thread"})

(def string-fns '#{blank? capitalize ends-with? escape includes? index-of join last-index-of lower-case replace replace-first reverse split split-lines starts-with? trim trim-newline triml trimr upper-case})
(def set-fns '#{union intersection difference subset? superset? select index rename-keys map-invert})
(def math-fns '#{floor ceil round sqrt signum pow})
(def static-methods '{Math/abs math_abs, Math/max max, Math/min min, Math/floor math_floor, Math/ceil math_ceil, Math/round math_round, Math/sqrt math_sqrt, Math/signum math_signum Math/pow math_pow
                      Long/parseLong parseLong, Integer/parseInt parseInt, Double/parseDouble parseDouble, Character/isDigit isDigit, Character/isLetter isLetter, Character/isUpperCase isUpper, Character/isLowerCase isLower
                      Long/MAX_VALUE MAX, Long/MIN_VALUE MIN})
(def methods-there '{.toUpperCase upperCase, .toLowerCase lowerCase, .trim jtrim, .length jlength, .isEmpty jempty, .startsWith jstarts, .endsWith jends, .contains jcontains, .indexOf jindexOf, .charAt jcharAt, .substring jsubstring, .getMessage exMessage})

;; lyn.browser: only in handlers
(def browser-fns '#{navigate reload log alert confirm focus copy-text storage-get storage-put storage-remove after prevent-default stop-propagation drag-data set-drag-data back scroll-to})

(def reserved
  #{"s" "p" "e" "q" "$" "await" "async" "break" "case" "catch" "class" "const" "continue" "debugger" "default" "delete" "do" "else" "enum" "eval" "export" "extends" "false" "finally" "for" "function" "if" "implements" "import" "in" "instanceof"
    "interface" "let" "new" "null" "package" "private" "protected" "public" "return" "static" "super" "switch" "this" "throw" "true" "try" "typeof" "var" "void" "while" "with" "yield" "arguments" "undefined" "NaN" "Infinity" "window" "document"
    "console" "Math" "Number" "String" "Array" "Object" "BigInt" "Date" "Symbol" "JSON" "Promise" "__pe" "__lyn" "__clj" "location" "setTimeout"})

(defn js-string [^String s]
  (let [b (StringBuilder. "\"")]
    (doseq [c s]
      (case c
        \" (.append b "\\\"") \\ (.append b "\\\\") \newline (.append b "\\n") \return (.append b "\\r") \tab (.append b "\\t")
        (let [n (int c)]
          (if (or (< n 32) (= c \<) (= n 0x2028) (= n 0x2029) (= n 0x7f) (<= 0xd800 n 0xdfff) (= n 0xfeff))
            (.append b (format "\\u%04x" n))
            (.append b (char c))))))
    (str (.append b "\""))))

(defn js-ident [s]
  (let [t (str/replace (str s) #"[^A-Za-z0-9_$]" (fn [m] (or ({"-" "_" "?" "$p" "!" "$x" "*" "$s" "+" "$a" "=" "$e" "<" "$l" ">" "$g" "/" "$d" "'" "$q" "." "$o" "&" "$n" "%" "$c"} m) (format "$u%x" (int (first m))))))]
    (if (re-find #"^[0-9]" t) (str "_" t) t)))

;; ------------------------------------------------------------------------------------------------
;; A script: the browser code of one component with what it needs around it

(defn script [] {:names (volatile! {}) :parts (volatile! []) :named (volatile! {}) :consts (volatile! {}) :modules (volatile! (sorted-set "blocks" "clojure")) :calls (volatile! #{}) :working (volatile! #{})})

(defn fresh
  "A name that the script doesn't have yet."
  [sc wanted]
  (let [w (js-ident wanted)
        w (if (reserved w) (str w "$") w)
        n (get (vswap! (:names sc) update w (fnil inc 0)) w)]
    (if (= 1 n) w (recur sc (str w "$" n)))))

(defn uses-module! [sc m] (vswap! (:modules sc) conj m))
(defn part! [sc code] (vswap! (:parts sc) conj code))

(defn- const! [sc k code]
  (or (get @(:consts sc) k)
      (let [n (fresh sc (str "k$" (if (keyword? k) (name k) "c")))]
        (vswap! (:consts sc) assoc k n)
        (part! sc (str "const " n " = " code ";"))
        n)))

;; ------------------------------------------------------------------------------------------------
;; An env says what a name is:
;;   :state   {:js "s.n"}            :prop {:js "p.title"}       :local {:js "item"}
;;   :derived {:js "label"}          follows state: label(s, p)
;;   :fn      {:js .. :async? ..}    a function of the component: it takes s and p in front of its arguments
;;   :server  the server's           :alias {:tmp sym}           the server's, worked out ahead of a place
;;   :broken  {:error ex}            what the browser can't have; an error only when it is read
;; env: {:ns ns :sc script :locals {} :handler? bool :region r :guards [forms] :hooks {...}}

(defn moving-kind? [k] (contains? #{:state :prop :local :derived :fn :event :broken} k))

(defn symbols-in
  "Every symbol in a form, wherever it stands."
  [form]
  (let [out (volatile! #{})]
    (r/some-form (fn [x] (when (symbol? x) (vswap! out conj x)) false) form)
    @out))

(defn resolved [env sym]
  (when (symbol? sym)
    (try (ns-resolve (:ns env) sym) (catch Throwable _ nil))))

(defn- var-sym [v] (when (var? v) (symbol (str (.name (.ns ^clojure.lang.Var v))) (str (.sym ^clojure.lang.Var v)))))

(defn browser-var? [v] (and (var? v) (= "lyn.browser" (str (.name (.ns ^clojure.lang.Var v))))))
(defn rpc-var? [v] (and (var? v) (:rpc (meta v))))
(defn shared-var? [v] (and (var? v) (:shared (meta v))))

(defn local [env sym] (when (and (symbol? sym) (nil? (namespace sym))) (get (:locals env) sym)))

(defn handler-name? [s] (boolean (re-find #"^on(-|[A-Z])." (str s))))

(defn moves?
  "Whether the form follows state, or belongs to the browser for another reason."
  [env form]
  (boolean
   (or (some (fn [s] (when-let [l (local env s)] (or (moving-kind? (:k l)) (and (= :lfn (:k l)) (:moves? l))))) (symbols-in form))
       (r/some-form (fn [x] (and (r/markup? x)
                                 (some (fn [a] (and (string? (:name a)) (handler-name? (:name a)) (not= true (:value a)))) (:attrs x)))) form)
       (r/some-form (fn [x] (and (seq? x) (symbol? (first x)) (= 'set! (first x)))) form))))

(defn waits?
  "Whether the form asks the server while it runs (functions inside it are counted only when they are called)."
  [env form]
  (letfn [(look [x]
            (cond
              (symbol? x) (if-let [l (local env x)] (boolean (:async? l)) (let [v (resolved env x)] (or (rpc-var? v) (= #'lyn.core/call! v))))
              (and (seq? x) (#{'fn 'fn* 'quote} (first x))) false
              (r/markup? x) false
              (r/exprs? x) (some look (:forms x))
              (record? x) false
              (map? x) (some (fn [[k v]] (or (look k) (look v))) x)
              (coll? x) (some look x)))]
    (boolean (look form))))

(declare emit stmts markup-js fn-js)

(defn- jsonish? [x] (or (nil? x) (string? x) (boolean? x)))

(defn literal
  "JavaScript for a value that is written out in the code; nil when it isn't one."
  [sc x]
  (cond
    (nil? x) "null"
    (true? x) "true"
    (false? x) "false"
    (string? x) (js-string x)
    (keyword? x) (const! sc x (str "$.kw(" (js-string (subs (str x) 1)) ")"))
    (instance? Long x) (if (<= -9007199254740991 x 9007199254740991) (if (neg? (long x)) (str "(" x ")") (str x)) (str "$.big(" (js-string (str x)) ")"))
    (instance? Double x) (let [d (double x)] (cond (Double/isNaN d) "NaN" (Double/isInfinite d) (if (pos? d) "Infinity" "(-Infinity)")
                                                   (= d (Math/rint d)) (str "$.dbl(" (if (and (zero? d) (neg? (/ 1.0 d))) "-0" (str/replace (str d) "E" "e")) ")")
                                                   :else (let [t (str/replace (str d) "E" "e")] (if (neg? d) (str "(" t ")") t))))
    (char? x) (str "$.chr(" (js-string (str x)) ")")
    (ratio? x) (str "$.ratio(" (numerator x) ", " (denominator x) ")")
    (instance? java.util.regex.Pattern x) (const! sc (str "#\"" x "\"") (str "$.regex(" (js-string (str x)) ")"))
    (instance? java.util.UUID x) (str "$.uuid(" (js-string (str x)) ")")
    :else nil))

(defn constant?
  "Data that is the same everywhere: nothing in it has to be worked out."
  [x]
  (cond
    (or (nil? x) (string? x) (boolean? x) (keyword? x) (number? x) (char? x) (instance? java.util.regex.Pattern x)) true
    (symbol? x) false
    (r/markup? x) false
    (record? x) false
    (seq? x) (or (empty? x) (= 'quote (first x)))
    (map? x) (every? (fn [[k v]] (and (constant? k) (constant? v))) x)
    (coll? x) (every? constant? x)
    :else false))

(defn- data-js
  "JavaScript for a quoted form or a constant's value."
  [sc x at]
  (cond
    (symbol? x) (str "$.sym(" (js-string (str x)) ")")
    (map? x) (str "$.map([" (str/join ", " (mapcat (fn [[k v]] [(data-js sc k at) (data-js sc v at)]) x)) "]" (when (instance? clojure.lang.PersistentHashMap x) ", true") ")")
    (set? x) (str "$.setOf([" (str/join ", " (map #(data-js sc % at) x)) "])")
    (vector? x) (str "$.vec([" (str/join ", " (map #(data-js sc % at) x)) "])")
    (sequential? x) (str "$.list([" (str/join ", " (map #(data-js sc % at) x)) "])")
    :else (or (literal sc x) (fail (str "A " (.getSimpleName (class x)) " can't be in the browser") at))))

(defn truth
  "A condition as JavaScript asks it."
  [env form]
  (let [c (emit env form)]
    (if (or (#{"true" "false"} c)
            (and (seq? form) (symbol? (first form)) (nil? (local env (first form)))
                 (#{'= 'not= 'not '< '> '<= '>= '== 'nil? 'some? 'empty? 'zero? 'pos? 'neg? 'even? 'odd? 'contains? 'string? 'true? 'false? 'every? 'keyword? 'map? 'vector? 'number?} (first form))
                 (= "clojure.core" (some-> (resolved env (first form)) var-sym namespace))))
      c
      (str "$.t(" c ")"))))

;; ------------------------------------------------------------------------------------------------
;; Destructuring: [[symbol form] ...], as let binds them

(declare destruct)

(defn- destruct-map [pattern from]
  (let [m (gensym "map__")
        ors (:or pattern)
        look (fn [sym k] [sym (if (contains? ors sym) (list 'clojure.core/get m k (get ors sym)) (list 'clojure.core/get m k))])]
    (concat [[m (list 'lyn.compiler.js/as-map from)]]
            (when-let [a (:as pattern)] [[a m]])
            (mapcat (fn [[k v]]
                      (cond
                        (#{:or :as} k) nil
                        (and (keyword? k) (= "keys" (name k))) (for [s v] (look (r/at (symbol (name s)) s) (keyword (or (namespace s) (namespace k)) (name s))))
                        (and (keyword? k) (= "strs" (name k))) (for [s v] (look s (name s)))
                        (and (keyword? k) (= "syms" (name k))) (for [s v] (look (symbol (name s)) (list 'quote (symbol (or (namespace s) (namespace k)) (name s)))))
                        (symbol? k) [(look k v)]
                        :else (let [t (gensym "part__")] (concat [[t (list 'clojure.core/get m v)]] (destruct k t)))))
                    pattern))))

(defn destruct [pattern from]
  (cond
    (symbol? pattern) [[pattern from]]
    (vector? pattern)
    (let [v (gensym "vec__")]
      (loop [out [[v from]] i 0 [x & more :as all] pattern]
        (cond
          (empty? all) out
          (= '& x) (recur (into out (let [rest-of (list 'clojure.core/nthnext v i)
                                          target (first more)]
                                      (if (map? target) (let [t (gensym "opts__")] (concat [[t (list 'lyn.compiler.js/as-map rest-of)]] (destruct target t))) (destruct target rest-of))))
                          i (rest more))
          (= :as x) (recur (conj out [(first more) v]) i (rest more))
          :else (recur (into out (destruct x (list 'clojure.core/nth v i nil))) (inc i) more))))
    (map? pattern) (destruct-map pattern from)
    :else (fail "A name, a [vector] or a {map} is bound here" pattern)))

(defn bound-names [pattern] (->> (destruct pattern nil) (map first) (remove #(re-find #"^(map|vec|part|opts)__" (str %)))))

;; ------------------------------------------------------------------------------------------------
;; Functions and blocks

(defn- closure
  "Statements where a value is needed."
  [env form]
  (if (waits? env form)
    (do (when-not (:may-wait? env) (fail "A server function can't be called here: its answer comes later. Call it in a handler, in a let, doseq or loop there" form))
        (str "(await (async () => {" (stmts env form true) "})())"))
    (str "(() => {" (stmts (dissoc env :recur) form true) "})()")))

(defn- bind
  "A new JavaScript name for a symbol."
  [env sym]
  (let [n (fresh (:sc env) (name sym))]
    [n (assoc-in env [:locals (with-meta sym nil)] {:k :local :js n})]))

(defn- local-fn-js
  "A function that the code around it knows by its name: it may ask the server."
  [env name form]
  (let [async? (some #(waits? (assoc-in env [:locals name] {:k :local :js "x"}) %) (rest form))
        [n env] (bind env name)
        env (assoc-in env [:locals name :async?] (boolean async?))]
    [n env (fn-js env form async?)]))

(defn- fn-form? [env form]
  (and (seq? form) (or (and (= 'fn (first form)) (not (local env 'fn))) (= 'fn* (first form)) (= 'clojure.core/fn (first form)))))

(defn- let-stmts [env bindings]
  (when (odd? (count bindings)) (fail "A binding needs a name and a value: one is missing here" bindings))
  (reduce (fn [[env code] [pattern init]]
            (if (and (symbol? pattern) (fn-form? env init))
              (let [[n e js] (local-fn-js env (with-meta pattern nil) init)] [e (str code "const " n " = " js "; ")])
              (reduce (fn [[env code] [sym init]]
                        (let [v (emit env init)
                              [n e] (bind env sym)]
                          [e (str code "const " n " = " v "; ")]))
                      [env code] (destruct pattern init))))
          [env ""] (partition 2 bindings)))

(defn- body-stmts [env forms ret?]
  (if (empty? forms)
    (if ret? "return null; " "")
    (str (apply str (map #(stmts (dissoc env :recur) % false) (butlast forms))) (stmts env (last forms) ret?))))

(defn- has-recur? [form]
  (boolean (or (and (seq? form) (= 'recur (first form)))
               (and (coll? form) (not (record? form)) (not (and (seq? form) (#{'fn 'fn* 'loop 'quote} (first form))))
                    (some has-recur? (if (map? form) (mapcat identity form) form))))))

(defn- loop-js [env names inits patterns forms ret?]
  ;; names: JavaScript variables with a $ at the end that go round; each turn has constants of its own
  (let [label (fresh (:sc env) "again")
        vars (mapv #(fresh (:sc env) (str % "_")) names)
        [env code] (let-stmts env (vec (mapcat (fn [p v] [p (with-meta (symbol v) {::raw true})]) patterns vars)))]
    (str "let " (str/join ", " (map #(str %1 " = " %2) vars inits)) "; " label ": while (true) { " code
         (body-stmts (assoc env :recur {:vars vars :label label}) forms ret?)
         (if ret? "" (str "break " label "; ")) "} ")))

(defn- one-arity [env params forms]
  (let [[fixed [_ more]] (split-with #(not= '& %) params)
        forms (if (and (map? (first forms)) (next forms) (or (:pre (first forms)) (:post (first forms)))) (rest forms) forms)
        env (dissoc env :recur)
        tail? (some has-recur? forms)
        names (mapv #(fresh (:sc env) (if (symbol? %) (name %) "a")) fixed)
        rest-name (when more (fresh (:sc env) (if (symbol? more) (name more) "more")))
        patterns (concat fixed (when more [more]))
        js-names (cond-> names more (conj rest-name))
        inputs (map (fn [n rest?] (with-meta (symbol n) {::raw (if rest? :rest true)})) js-names (concat (map (constantly false) names) (when more [(not (map? more))])))]
    {:n (count names) :more? (boolean more)
     :params (str/join ", " (cond-> names more (conj (str "..." rest-name))))
     :body (if tail?
             (loop-js env js-names (map (fn [n i] (if (= :rest (::raw (meta i))) (str "$.restOf(" n ")") n)) js-names inputs) (if (map? more) (concat fixed [more]) patterns) forms true)
             (let [simple (fn [env [pat in]]
                            (if (and (symbol? pat) (not= :rest (::raw (meta in)))) [(assoc-in env [:locals (with-meta pat nil)] {:k :local :js (name in)}) ""]
                                (let-stmts env [pat (if (= :rest (::raw (meta in))) in in)])))
                   [env code] (reduce (fn [[env code] pi] (let [[e c] (simple env pi)] [e (str code c)])) [env ""] (map vector patterns inputs))]
               (str code (body-stmts env forms true))))}))

(defn fn-js
  "(fn name? [params] body) or with several arities."
  [env form async?]
  (let [[_ & more] form
        [self more] (if (symbol? (first more)) [(first more) (rest more)] [nil more])
        sigs (if (vector? (first more)) [more] more)
        _ (when-not (every? #(and (sequential? %) (vector? (first %))) sigs) (fail "A function needs a vector of parameters: (fn [x] ...)" form))
        self-js (when self (fresh (:sc env) (name self)))
        env (cond-> (assoc env :may-wait? (boolean async?)) self (assoc-in [:locals self] {:k :local :js self-js :async? async?}))
        all (mapv (fn [[ps & forms]] (one-arity env ps forms)) sigs)
        a (if async? "async " "")
        one (fn [{:keys [params body]}] (str a "(" params ") => {" body "}"))
        code (if (and (= 1 (count all)))
               (let [x (first all)] (str "$.fn(" (:n x) ", " (:more? x) ", " (one x) ")"))
               (str "$.fns([" (str/join ", " (map #(str "[" (:n %) ", " (:more? %) ", " (one %) "]") all)) "])"))]
    (if self (str "(() => { const " self-js " = " code "; return " self-js "; })()") code)))

;; ------------------------------------------------------------------------------------------------
;; for and doseq

(defn- seq-exprs [bindings]
  ;; [[pattern coll [modifier form]...] ...]
  (reduce (fn [out [k v]] (if (keyword? k) (if (empty? out) (fail "for begins with a name and a collection" bindings) (update out (dec (count out)) conj [k v])) (conj out [k v]))) [] (partition 2 bindings)))

(defn- loops [env bindings inner]
  (if (empty? bindings)
    (inner env)
    (let [[[pattern coll & mods] & more] (if (vector? (first bindings)) bindings (seq-exprs bindings))
          x (fresh (:sc env) (if (symbol? pattern) (name pattern) "x"))
          c (emit env coll)
          [env code] (if (symbol? pattern) [(assoc-in env [:locals (with-meta pattern nil)] {:k :local :js x}) ""] (let-stmts env [pattern (with-meta (symbol x) {::raw true})]))
          [env code] (reduce (fn [[env code] [k v]]
                               (case k
                                 :let (let [[e c] (let-stmts env v)] [e (str code c)])
                                 :when [env (str code "if (!" (truth env v) ") continue; ")]
                                 :while [env (str code "if (!" (truth env v) ") break; ")]
                                 (fail (str "for has :let, :when and :while, not " k) coll)))
                             [env code] mods)]
      (str "for (const " x " of $.each(" c ")) { " code (loops env (or more ()) inner) "} "))))

(defn- for-js [env form]
  (let [[_ bindings body & extra] form]
    (when extra (fail "for has one body: put the forms in one element, or in (do ...)" form))
    (when-not (vector? bindings) (fail "for needs a vector: (for [x xs] ...)" form))
    (str "$.lazy(function* () { " (loops (dissoc env :may-wait? :recur) (seq-exprs bindings) (fn [env] (str "yield " (emit env body) "; "))) "})")))

;; ------------------------------------------------------------------------------------------------
;; Calls

(defn- check-arity [v form n]
  (let [lists (:arglists (meta v))]
    (when (and (seq lists) (not-any? (fn [ps] (let [[f m] (split-with #(not= '& %) ps)] (if (seq m) (>= n (count f)) (= n (count f))))) lists))
      (fail (str (:name (meta v)) " takes " (str/join " or " (map #(pr-str (vec %)) lists)) ", and gets " n (if (= 1 n) " argument" " arguments") " here") form))))

(defn- args-js [env args] (str/join ", " (map #(emit env %) args)))

(defn shared-name
  "The name of a ^:shared function or value in the script; it is written there when it is first needed."
  [env v at]
  (let [sc (:sc env)
        k (var-sym v)]
    (or (get @(:named sc) k)
        (let [n (fresh sc (name k))
              form ((:source-of (:hooks env)) k)]
          (vswap! (:named sc) assoc k n)
          (try
            (let [e {:ns (.ns ^clojure.lang.Var v) :sc sc :locals {} :hooks (:hooks env) :guards []}
                  code (if (fn? (deref v))
                         (if form (fn-js e (cons 'fn (:sigs form)) false) (fail (str (name k) " is ^:shared but isn't in this app's source files") at))
                         (data-js sc (deref v) at))]
              (part! sc (str "const " n " = " code ";")))
            (catch clojure.lang.ExceptionInfo x
              (if (:lyn/shared (ex-data x)) (throw x)
                  (throw (ex-info (str "The browser can't run " (name k) ": " (ex-message x)) (assoc (ex-data x) :lyn/shared true :file (:file form)))))))
          n))))

(defn- rpc-call [env v args form]
  (let [sc (:sc env) n (name (var-sym v))]
    (when-not (:handler? env)
      (fail (str n " is a server function. In markup it would be asked again at each change: call it in a handler, or in the let at the top of the component, where the server calls it") form))
    (when-not (:may-wait? env) (fail (str n " is a server function, and its answer comes later: it can't be called inside a function that is handed on. Use doseq, loop or let") form))
    (check-arity v form (count args))
    (vswap! (:calls sc) conj n)
    (uses-module! sc "server")
    (str "(await $.rpc(" (js-string n) ", [" (args-js env args) "]))")))

(defn- unknown [env sym form]
  (let [n (str sym)
        near (->> (concat (map str (keys (:locals env))) (map str (keys (ns-publics (:ns env)))) (map str core-fns))
                  (map (fn [c] [((:distance (:hooks env)) n c) c])) (filter #(<= (first %) (max 1 (quot (count n) 4)))) sort first second)]
    (fail (str "There is no `" sym "` here" (when near (str ": did you mean " near "?"))) (if (r/place sym) sym form))))

(defn- symbol-js [env sym]
  (let [l (local env sym)]
    (cond
      (::raw (meta sym)) (if (= :rest (::raw (meta sym))) (str "$.restOf(" sym ")") (str sym))
      l (case (:k l)
          (:state :prop) (str "$.r(" (:js l) ")")
          (:local :event) (:js l)
          :derived (str (:js l) "(s, p)")
          :fn (str "$.bound(" ((:fn-name (:hooks env)) env sym l) ", s, p)")
          :lfn (str "$.bound(" ((:fn-name (:hooks env)) env sym l) ", s, p)")
          :broken (throw (:error l))
          (:server :alias) ((:capture (:hooks env)) env sym))
      (static-methods sym) (str "$.c." (static-methods sym))
      :else
      (let [v (resolved env sym)
            k (when (var? v) (var-sym v))]
        (cond
          (nil? v) (unknown env sym sym)
          (class? v) (fail (str "A Java class can't be used in the browser") sym)
          (:macro (meta v)) (fail (str sym " is a macro: it can't be handed on as a value") sym)
          (and (= "clojure.core" (namespace k)) (core-fns (symbol (name k)))) (str "$.c[" (js-string (name k)) "]")
          (and (= "clojure.string" (namespace k)) (string-fns (symbol (name k)))) (str "$.str[" (js-string (name k)) "]")
          (= 'lyn.http/encode k) "$.encode"
          (and (= "clojure.set" (namespace k)) (set-fns (symbol (name k)))) (str "$.sets[" (js-string (name k)) "]")
          (and (= "clojure.math" (namespace k)) (math-fns (symbol (name k)))) (str "$.c.math_" (name k))
          (shared-var? v) (shared-name env v sym)
          (rpc-var? v) (fail (str sym " is a server function: call it, or hand on (fn [x] ...) of your own") sym)
          (browser-var? v) (fail (str sym " is called, not handed on") sym)
          (= "clojure.core" (namespace k)) (fail (str sym " isn't there in the browser" (when-let [w (not-empty (not-there (symbol (name k))))] (str ": " w))) sym)
          (fn? (try (deref v) (catch Throwable _ nil))) (fail (str sym " runs on the server. Mark it ^:rpc to call it from a handler, or ^:shared if the browser may run its code too") sym)
          (and (:region env) (not (:drawn? env))) ((:capture (:hooks env)) env sym)
          (constant? (deref v)) (data-js (:sc env) (deref v) sym)
          :else (fail (str sym " is a value of the server: hand it to the component as a prop") sym))))))

(defn- pure-lookup?
  "Looking into a value of the server: only what is found goes to the browser, not all of the value."
  [env form]
  (and (seq? form)
       (let [[f x & more] form]
         (and (or (and (keyword? f) (empty? more))
                  (and (symbol? f) (nil? (local env f)) (#{'get 'get-in 'count 'first 'last 'second 'empty? 'some? 'nil? 'seq 'str 'name 'keys} f) (every? constant? more)))
              (or (pure-lookup? env x)
                  (and (symbol? x) (#{:server :alias} (:k (local env x)))))))))

(defn stays?
  "Forms that make what can't travel to the page, a function or an atom: the browser works them out itself."
  [env form]
  (if (symbol? form) (let [v (when (nil? (local env form)) (resolved env form))] (and (var? v) (bound? v) (fn? @v)))
   (and (seq? form) (boolean ('#{lyn.compiler.js/as-map atom partial comp complement constantly juxt fnil every-pred some-fn memoize re-pattern fn fn*} (first form))))))

(defn capturable? [env form]
  (and (:region env)
       (if (:handler? env)
         (pure-lookup? env form)
         (and (not (moves? env form)) (not (constant? form)) (not (stays? env form))))))

(defn- sym-named? [env f & names] (and (symbol? f) (nil? (local env f)) (or (some #{f} (map #(symbol (name %)) names)) (some #{f} (map #(symbol "clojure.core" (name %)) names)))
                                       (let [v (resolved env f)] (or (nil? v) (not (var? v)) (= "clojure.core" (namespace (var-sym v)))))))

(defn- with-guard [env form yes]
  (if (:region env)
    (if-let [g ((:guard (:hooks env)) env form yes)] (update env :guards conj g) env)
    env))

(def ^:private statement-forms '#{let let* loop loop* try doseq dotimes while do throw letfn letfn* binding lazy-seq})

(defn- exception-args [form] (if (= 'new (first form)) (nnext form) (rest form)))
(defn- exception-class
  "(IllegalStateException. \"...\") or (new ...): its class, when it is an exception."
  [env form]
  (let [f (first form)
        n (cond (and (= 'new f) (symbol? (second form))) (second form) (and (str/ends-with? (name f) ".") (> (count (name f)) 1)) (let [s (str f)] (symbol (subs s 0 (dec (count s))))))
        c (when n (resolved env n))]
    (when (and (class? c) (.isAssignableFrom Throwable c)) c)))

(def ^:private with-items
  ;; how many values these take at least before they are a transducer
  '{map 2 filter 2 remove 2 keep 2 mapcat 2 map-indexed 2 keep-indexed 2 take 2 drop 2 take-while 2 drop-while 2 take-nth 2 partition-all 2 partition-by 2 interpose 2 distinct 1 dedupe 1 random-sample 2})

(defn- check-regex [re form]
  (when-let [part (or (re-find #"\\[AZzGQEhHRXv]" (str/replace (str re) "\\\\" "")) (re-find #"[*+?}]\+" (str/replace (str/replace (str re) #"\\[pP]\{[^}]*\}|\\." "x") #"\[[^\]]*\]" "")) (re-find #"\(\?>|&&\[|\(\?[a-zA-Z-]+:|(?<=.)\(\?[a-zA-Z-]+\)|\(\?[a-z-]*[^ims:=!<)(>-][a-z-]*\)" (str re)))]
    (fail (str "`" part "` in this regular expression is Java's: JavaScript's have no such thing") form)))

(defn- call-js [env form]
  (let [[f & args] form
        n (count args)
        l (local env f)]
    (doseq [a args :when (instance? java.util.regex.Pattern a)] (check-regex a form))
    ;; the habits of atoms: state is changed with set! and read by its name
    (when-let [to (and (symbol? f) (nil? l) (symbol? (first args)) (#{'clojure.core/swap! 'clojure.core/reset! 'clojure.core/deref} (var-sym (resolved env f))) (local env (first args)))]
      (when (#{:state :derived :server :alias} (:k to))
        (let [x (first args) state? (= :state (:k to))]
          (fail (cond (and state? (= 'deref (symbol (name f)))) (str "`" x "` is state and reads as itself: write " x ", without the @")
                      state? (str "`" x "` is state, not an atom: (set! " x " " (if (= "reset!" (name f)) "...)" (str "(" (if (symbol? (second args)) (second args) "f") " " x "))")))
                      :else (str "`" x "` is a value of the server: an atom stays there. What the page changes is state: (let [" x " (state ...)] ...), and (set! " x " ...) in a handler"))
                form))))
    (when (and (symbol? f) (nil? l) (= "clojure.core" (some-> (resolved env f) var-sym namespace)))
      (let [k (symbol (name f))]
        (when (or (and (= 'into k) (= 3 n)) (when-let [least (with-items k)] (< n (long least))))
          (fail (str "This use of " k " makes or takes a transducer, which isn't there in the browser: give it the collection, as in (into [] (map inc items))") form))))
    (cond
      l (case (:k l)
          (:fn :lfn) (let [nm ((:fn-name (:hooks env)) env f l)
                           code (str nm "(" (str/join ", " (concat ["s" "p"] (map #(emit env %) args))) ")")]
                       (if (:async? (get (:locals env) f))
                         (do (when-not (:may-wait? env) (fail (str f " asks the server: it can't be called here") form)) (str "(await " code ")"))
                         code))
          :prop (if (handler-name? f)
                  (do (when (> n 1) (fail (str f " takes one value: put several in a map") form))
                      (str "$.give(" (:js l) ", s, p" (when (= 1 n) (str ", " (emit env (first args)))) ")"))
                  (str "$.call(" (emit env f) (when (seq args) ", ") (args-js env args) ")"))
          (if (:async? l)
            (do (when-not (:may-wait? env) (fail (str f " asks the server: it can't be called here") form)) (str "(await $.call(" (emit env f) (when (seq args) ", ") (args-js env args) "))"))
            (if (and (#{:server :alias} (:k l)) (handler-name? f)) "null"
                (str "$.call(" (emit env f) (when (seq args) ", ") (args-js env args) ")"))))

      (keyword? f) (do (when-not (<= 1 n 2) (fail (str f " takes a map, and perhaps what to give when it has none") form))
                       (str "$.get(" (args-js env [(first args) f]) (when (= 2 n) (str ", " (emit env (second args)))) ")"))
      (symbol? f)
      (cond
        (static-methods f) (str "$.c." (static-methods f) "(" (args-js env args) ")")
        (methods-there f) (str "$.c." (methods-there f) "(" (args-js env args) ")")
        (= 'lyn.compiler.js/as-map f) (str "$.asMap(" (args-js env args) ")")
        (exception-class env form) (if (> (count (exception-args form)) 1) (fail "An exception has a message in the browser, and nothing else: (ex-info message data) carries more" form)
                                       (str "$.failure(" (js-string (.getSimpleName ^Class (exception-class env form))) (when-let [a (first (exception-args form))] (str ", " (emit env a))) ")"))
        (or (str/starts-with? (name f) ".") (str/ends-with? (name f) ".") (= 'new f) (and (namespace f) (class? (resolved env (symbol (namespace f))))))
        (fail (str "Java isn't there in the browser: " f " runs on the server only") form)
        :else
        (let [v (resolved env f)
              k (when (var? v) (var-sym v))]
          (cond
            (nil? v) (unknown env f form)
            (rpc-var? v) (rpc-call env v args form)
            (browser-var? v) (do (when-not (:handler? env) (fail (str "(" f " ...) belongs in a handler: the server draws this, and has no browser") form))
                                 (check-arity v form n)
                                 (if (= "after" (name k))
                                   (str "$.b.after(" (emit env (first args)) ", " (let [g (second args)] (if (fn-form? env g) (fn-js env g (some #(waits? env %) (rest g))) (emit env g))) ")")
                                   (str "$.b[" (js-string (name k)) "](" (args-js env args) ")")))
            (= "clojure.core" (namespace k)) (do (check-arity v form n) (str (symbol-js env f) "(" (args-js env args) ")"))
            (= "lyn.core" (namespace k))
            (case (name k)
              "permitted?" (if (= "true" (:permissions env)) "" (fail "permitted? is known on the server: ask it in the let at the top of the component" form))
              "call!" (let [[to & body] args l (when (symbol? to) (local env to))]
                        (when-not (:handler? env) (fail "(call! ...) belongs in a handler; a (call ...) without :lazy asks by itself when the page is there" form))
                        (when-not (:asks l) (fail "call! has the name of a (call ...) of this component, and perhaps what is sent: (call! saved {:name \"Tea\"})" form))
                        (when (next body) (fail "call! sends one value: put several in a map" form))
                        (when-not (:may-wait? env) (fail "call! waits for an answer: it can't be called inside a function that is handed on. Use doseq, loop or let" form))
                        (str "(await $.ask(s, " (:asks l) (when (seq body) (str ", " (emit env (first body)))) "))"))
              ("state" "live" "context" "call") (fail (str f " belongs in the let at the top of a component") form)
              (fail (str f " runs on the server only") form))
            :else (let [js (symbol-js env f)] (check-arity v form n) (if (shared-var? v) (str js "(" (args-js env args) ")") (str "$.call(" js (when (seq args) ", ") (args-js env args) ")"))))))
      :else (str "$.call(" (emit env f) (when (seq args) ", ") (args-js env args) ")"))))

(defn- macro-step [env form]
  ;; one step of Clojure's own expansion, with the place of the form
  (let [e (try (binding [*ns* (:ns env)] (macroexpand-1 form))
               (catch clojure.lang.ExceptionInfo x (throw x))
               (catch Throwable x (fail ((:explain (:hooks env)) x) form)))]
    (if (identical? e form) form (r/at e form))))

(defn expand
  "A macro's form one step on; other forms as they are."
  [env form]
  (let [f (when (seq? form) (first form))]
    (if (and (symbol? f) (nil? (local env f)) (:macro (meta (resolved env f)))) (macro-step env form) form)))

(defn- case-js [env form ret]
  (let [[_ x & clauses] form
        default? (odd? (count clauses))
        pairs (partition 2 clauses)
        v (fresh (:sc env) "v")
        tests (fn [t] (str/join " || " (map #(str "$.eq(" v ", " (data-js (:sc env) % form) ")") (if (seq? t) t [t]))))
        x-static? (and (:region env) (not (moves? env x)))
        consts (mapcat (fn [[t]] (if (seq? t) t [t])) pairs)
        inner (fn [g] (if (and x-static? g) (update env :guards conj g) env))
        x* (when x-static? ((:known (:hooks env)) env x))
        inner (if x* inner (constantly env))]
    (str "const " v " = " (emit env x) "; "
         (apply str (map (fn [[t e]] (str "if (" (tests t) ") {" (stmts (inner (when x* (list 'clojure.core/some (set [x*]) (list 'quote (if (seq? t) t (list t)))))) e ret) (if ret "" "") "} else ")) pairs))
         "{" (if default? (stmts (inner (when x* (list 'clojure.core/not-any? (set [x*]) (list 'quote (apply list consts))))) (last clauses) ret) (str "$.noCase(" v ");")) "}")))

(defn stmts
  "Statements for a form; with ret? they return its value."
  [env form ret?]
  (let [f (when (seq? form) (first form))
        done (fn [code] (if ret? (str "return " code "; ") (str code "; ")))]
    (cond
      (or (not (symbol? f)) (local env f)) (if (and (not ret?) (constant? form)) "" (done (emit env form)))
      (and (= 'recur f)) (let [{:keys [vars label]} (or (:recur env) (fail "recur stands at the end of a loop or function" form))
                               args (rest form)]
                           (when (not= (count args) (count vars)) (fail (str "recur gives " (count args) " values where the loop has " (count vars)) form))
                           (str "[" (str/join ", " vars) "] = [" (str/join ", " (map #(emit (dissoc env :recur) %) args)) "]; continue " label "; "))
      (sym-named? env f :do) (body-stmts env (rest form) ret?)
      (= 'if f) (let [[_ c a b & x] form]
                  (when (or x (< (count form) 3)) (fail "if has a condition and one or two answers" form))
                  (if (capturable? env form) (done (emit env form))
                      (str "if (" (truth env c) ") {" (stmts (with-guard env c true) a ret?) "} else {" (if (> (count form) 3) (stmts (with-guard env c false) b ret?) (if ret? "return null; " "")) "} ")))
      (sym-named? env f :let) (if (capturable? env form) (done (emit env form))
                                  (let [[_ bs & body] form]
                                    (when-not (vector? bs) (fail "let needs a vector of names and values" form))
                                    (let [[env2 code] ((:let (:hooks env) (fn [env bs] (let-stmts env bs))) env bs)]
                                      (str "{ " code (body-stmts env2 body ret?) "} "))))
      (= 'let* f) (let [[env2 code] (let-stmts env (second form))] (str "{ " code (body-stmts env2 (nnext form) ret?) "} "))
      (sym-named? env f :letfn) (let [[_ fns & body] form
                                      env2 (reduce (fn [e [n]] (assoc-in e [:locals (with-meta n nil)] {:k :local :js (fresh (:sc env) (name n)) :async? (some #(waits? env %) (rest (first (filter (fn [x] (= n (first x))) fns))))})) env fns)]
                                  (str "{ " (apply str (map (fn [[n & sigs]] (let [l (local env2 n)] (str "const " (:js l) " = " (fn-js env2 (cons 'fn sigs) (:async? l)) "; "))) fns)) (body-stmts env2 body ret?) "} "))
      (sym-named? env f :loop) (let [[_ bs & body] form
                                     ps (take-nth 2 bs)
                                     ;; each initial value sees the names before it
                                     [e2 code names] (reduce (fn [[e code names] [p i]] (let [v (emit e i) n (fresh (:sc env) (if (symbol? p) (name p) "v")) e2 (if (symbol? p) (assoc-in e [:locals (with-meta p nil)] {:k :local :js n}) (first (let-stmts e [p i])))] [e2 (str code "const " n " = " v "; ") (conj names n)])) [env "" []] (partition 2 bs))]
                                 e2
                                 (str "{ " code (loop-js env (mapv #(str % "$") names) names ps body ret?) "} "))
      (sym-named? env f :doseq) (str (loops (dissoc env :recur) (seq-exprs (second form)) (fn [e] (body-stmts e (nnext form) false))) (if ret? "return null; " ""))
      (sym-named? env f :dotimes) (let [[_ [n c] & body] form] (recur env (r/at (list* 'clojure.core/doseq [n (list 'clojure.core/range c)] body) form) ret?))
      (sym-named? env f :while) (str "while (" (truth env (second form)) ") {" (body-stmts (dissoc env :recur) (nnext form) false) "} " (if ret? "return null; " ""))
      (= 'try f) (let [clause (fn [k] (filter #(and (seq? %) (= k (first %))) (rest form)))
                       body (remove #(and (seq? %) (#{'catch 'finally} (first %))) (rest form))
                       e (fresh (:sc env) "err")
                       env* (dissoc env :recur)
                       catches (for [[_ cls sym & forms] (clause 'catch)]
                                 (let [n (str (if (symbol? cls) (let [c (resolved env cls)] (if (class? c) (.getSimpleName ^Class c) cls)) cls))]
                                   (str "if ($.catches(" e ", " (js-string n) ")) { " (let [[jn e2] (bind env* sym)] (str "const " jn " = $.caught(" e "); " (body-stmts e2 forms ret?))) "} else ")))]
                   (str "try {" (body-stmts env* body ret?) "}"
                        (when (seq catches) (str " catch (" e ") {" (apply str catches) "throw " e "; }"))
                        (when-let [[_ & fin] (first (clause 'finally))] (str " finally {" (body-stmts env* fin false) "}")) " "))
      (= 'throw f) (str "throw $.raising(" (emit env (second form)) "); ")
      (sym-named? env f :case) (if (capturable? env form) (done (emit env form)) (str "{ " (case-js env form ret?) "} "))
      (= 'set! f) (done (emit env form))
      (or (sym-named? env f :and :or :fn :for :comment :quote) (= 'fn* f) (= 'quote f)) (done (emit env form))
      :else (let [x (expand env form)]
              (cond
                (not (identical? x form)) (if (capturable? env form) (done (emit env form)) (recur env x ret?))
                (and (not ret?) (constant? form)) ""
                :else (done (emit env form)))))))

(defn emit
  "A form as one JavaScript expression."
  [env form]
  (cond
    (symbol? form) (symbol-js env form)
    (constant? form) (if (seq? form) (data-js (:sc env) (second form) form) (data-js (:sc env) form form))
    (capturable? env form) ((:capture (:hooks env)) env form)
    (r/markup? form) (markup-js env form)
    (r/quasi? form) (fail "`( ) isn't there in the browser" form)
    (vector? form) (str "$.vec([" (args-js env form) "])")
    (map? form) (str "$.map([" (args-js env (mapcat identity form)) "]" (when (> (count form) 8) ", true") ")")
    (set? form) (str "$.setOf([" (args-js env form) "])")
    (seq? form)
    (let [f (first form)]
      (cond
        (or (not (symbol? f)) (local env f)) (call-js env form)
        (= 'if f) (let [[_ c a b] form]
                    (if (or (> (count form) 4) (< (count form) 3)) (fail "if has a condition and one or two answers" form)
                        (str "(" (truth env c) " ? " (emit (with-guard env c true) a) " : " (if (= 4 (count form)) (emit (with-guard env c false) b) "null") ")")))
        (sym-named? env f :and) (if (empty? (rest form)) "true"
                                    (loop [env env [x & more] (rest form) out []]
                                      (if more (recur (with-guard env x true) more (conj out x (emit env x)))
                                          (let [ps (partition 2 out)]
                                            (str (apply str (map (fn [[_ js]] (str "$.and(" js ", () => ")) ps)) (emit env x) (apply str (repeat (count ps) ")")))))))
        (sym-named? env f :or) (if (empty? (rest form)) "null"
                                   (loop [env env [x & more] (rest form) out []]
                                     (if more (recur (with-guard env x false) more (conj out (emit env x)))
                                         (str (apply str (map (fn [js] (str "$.or(" js ", () => ")) out)) (emit env x) (apply str (repeat (count out) ")"))))))
        (or (sym-named? env f :fn) (= 'fn* f)) (do (when (some #(waits? env %) (rest form)) (fail "A server function can't be called inside a function that is handed on: its answer comes later. Use doseq, loop or let" form))
                                                   (fn-js env form false))
        (sym-named? env f :for) (do (when (waits? env form) (fail "A server function can't be called in for: use doseq, or loop and conj" form)) (for-js env form))
        (= 'quote f) (data-js (:sc env) (second form) form)
        (= 'var f) (fail "#' isn't there in the browser" form)
        (= 'set! f) (let [[_ target v & x] form
                          l (local env target)]
                      (when (or x (not= 3 (count form))) (fail "set! has a name and a value: (set! open true)" form))
                      (cond
                        (not (:handler? env)) (fail "State changes in a handler, not while the page is drawn" form)
                        (= :state (:k l)) (str "$.set(s, " (js-string (subs (:js l) 2)) ", " (emit env v) ")")
                        (nil? l) (fail (str "There is no state `" target "` here") form)
                        :else (fail (str "`" target "` isn't state, so it can't be changed: only (state ...), (context ...) and (live ...) make a value that changes") form)))
        (sym-named? env f :comment) "null"
        (and (sym-named? env f :do) (<= (count form) 2)) (if (next form) (recur env (second form)) "null")
        (= 'recur f) (fail "recur stands at the end of a loop or function" form)
        (or (sym-named? env f :case) (and (statement-forms (symbol (name f))) (or (nil? (namespace f)) (= "clojure.core" (namespace f))))) (closure env form)
        :else (let [x (expand env form)] (if (identical? x form) (call-js env form) (recur env x)))))
    (instance? java.util.Date form) (fail "A date can't be written in browser code: use its text" form)
    :else (data-js (:sc env) form form)))

;; ------------------------------------------------------------------------------------------------
;; Markup

(defn prop-key
  "The name of an attribute as a component's parameter: onPick and on-pick are the same."
  [n]
  (if (re-find #"^on[A-Z]" n) (str/lower-case (str/replace n #"([A-Z])" "-$1")) n))

(defn event-name
  "on-click, onClick, on-key-down, onKeyDown: click, keydown."
  [n]
  (let [e (str/lower-case (str/replace (subs n 2) "-" ""))] (get {"doubleclick" "dblclick"} e e)))

(defn js-prop
  "The JavaScript property of a parameter."
  [k]
  (let [k (str k)]
    (if (handler-name? k) (str "on" (apply str (map #(str (str/upper-case (subs % 0 1)) (subs % 1)) (remove empty? (str/split (subs k 2) #"-"))))) (js-ident k))))

(defn attr-name [n] (case n "className" "class" "htmlFor" "for" "class-name" "class" "html-for" "for" n))

(defn handler-js
  "What on-click={...} holds: code that runs then, or a function that gets the event."
  [env event x]
  (let [forms (:forms x)
        form (first forms)
        env (assoc env :handler? true)  ; what guards the markup guards its handlers
        one? (= 1 (count forms))
        event? (or (r/some-form #(= 'event %) forms) false)
        pre (case event "submit" "e.preventDefault(); " "drop" "e.preventDefault(); " "dragover" "e.preventDefault(); " "")
        prop? (= event :prop)
        ;; (browser/stop-propagation) and its like ask which event it is, also in a function that the handler calls
        pre (if (or prop? (and one? (constant? form))) pre (str "$.now(e); " pre))
        ev (if prop? "e" "$.event(e)")
        waits (fn [f] (waits? env f))]
    (cond
      (and one? (fn-form? env form))
      (let [sig (let [m (rest form)] (if (symbol? (first m)) (rest m) m))
            _ (when-not (vector? (first sig)) (fail "A handler has one list of parameters" form))
            ps (first sig)
            _ (when (or (> (count ps) 1) (some #{'&} ps)) (fail "A handler gets one value: the event" form))
            a (some waits (rest sig))
            env (assoc env :may-wait? true)
            [env2 code] (if (seq ps) (let-stmts env [(first ps) (with-meta (symbol (if prop? "e" "ev")) {::raw true})]) [env ""])]
        (str (if a "async " "") "(s, p, e) => { " pre (if (and (seq ps) (not prop?)) "const ev = $.event(e); " "") code (body-stmts env2 (rest sig) false) "}"))
      (and one? (symbol? form) (local env form))
      (let [l (local env form)]
        (case (:k l)
          (:fn :lfn) (let [nm ((:fn-name (:hooks env)) env form l) n (:arity (get (:locals env) form))]
                       (str "(s, p, e) => { " pre "return " nm "(s, p" (if (= 0 n) "" (str ", " ev)) "); }"))
          :prop (str "(s, p, e) => { " pre "return $.give(" (:js l) ", s, p, " ev "); }")
          ;; a handler prop that nobody gave, as in a call of it
          (if (and (#{:server :alias} (:k l)) (handler-name? form)) (str "(s, p, e) => { " pre "return null; }")
          (fail (str "`" form "` isn't a function: a handler is code, as in on-click={(set! open true)}, or a function") form))))
      (and one? (symbol? form)) (fail (str "Write what should happen: on-click={(" form ")}") form)
      (and one? (constant? form)) (fail "A handler is code, as in on-click={(set! open true)}" (or (r/place form) x))
      :else
      (let [a (some waits forms)
            env (cond-> (assoc env :may-wait? true) true (assoc-in [:locals 'event] {:k :event :js "ev"}))]
        (str (if a "async " "") "(s, p, e) => { " pre (if event? (str "const ev = " ev "; ") "") (body-stmts env forms false) "}")))))

(defn- kid-js [env k]
  (cond
    (string? k) (js-string k)
    (r/markup? k) (markup-js env k)
    :else (let [forms (:forms k)]
            (when (next forms) (fail "{ } holds one form: put several in (do ...) or in <>...</>" (or (r/place (second forms)) k)))
            (str "$.show(" (emit env (first forms)) ")"))))

(defn attr-js [env n v]
  (cond
    (true? v) "true"
    (string? v) (js-string v)
    :else (let [forms (:forms v)]
            (when (next forms) (fail (str n "={ } holds one form") v))
            (str (case n "class" "$.classes(" "style" "$.styles(" "html" "$.rawHtml(" "$.attr(") (emit env (first forms)) ")"))))

(defn markup-js [env m]
  (let [{:keys [tag attrs kids]} m]
    (cond
      (nil? tag) (str "__pe.frag(" (str/join ", " (map #(kid-js env %) kids)) ")")
      (Character/isUpperCase (.charAt ^String tag 0)) ((:component (:hooks env)) env m)
      :else
      (str "__pe.h(" (js-string tag) ", "
           (if (empty? attrs) "null"
               (str "{ " (str/join ", " (keep (fn [{n :name v :value :as a}]
                                                (cond
                                                  (= :spread n) (fail "{& attributes} of an HTML tag are for the server: name them in markup that follows state" a)
                                                  (= "permission" n) (fail "permission=\"...\" is for components and elements that the server draws" a)
                                                  (= "key" n) (str "key: $.key(" (if (string? v) (js-string v) (emit env (first (:forms v)))) ")")
                                                  (handler-name? n) (let [ev (event-name n)]
                                                                      (when-not (r/exprs? v) (fail (str n " needs code in { }") a))
                                                                      (str "\"on" (str/upper-case (subs ev 0 1)) (subs ev 1) "\": " (handler-js env ev v)))
                                                  :else (str (js-string (attr-name n)) ": " (attr-js env (attr-name n) v)))) attrs)) " }"))
           (apply str (map #(str ", " (kid-js env %)) kids)) ")"))))
