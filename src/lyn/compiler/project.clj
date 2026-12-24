(ns lyn.compiler.project
  "A whole app: reads its files, loads their namespaces in the order in which they need each other, and hands the
  server part what it asks for (dev.lyn.compiler.HostCompiler)."
  (:require [clojure.string :as str]
            [lyn.app :as app]
            [lyn.compiler.component :as component]
            [lyn.compiler.js :as js]
            [lyn.compiler.reader :as r])
  (:import (clojure.lang Compiler Compiler$CompilerException)
           (dev.lyn LynConfig LynErrors$CompileError LynErrors$CompileErrors AdminRegistry$AdminMeta)
           (dev.lyn.compiler Analyzer$Analysis Analyzer$AuthAnn Analyzer$CompDef Analyzer$ContextVar Analyzer$FnDef Analyzer$LiveVar Analyzer$Param Analyzer$PermissionAnn
                             Analyzer$RateLimitAnn Analyzer$RouteAnn Analyzer$StateVar FileCompiler FileCompiler$CompiledFile JsEmitter$CompMeta
                             JsxAst$Attr JsxAst$Component JsxAst$Element JsxAst$Expr JsxAst$Fragment JsxAst$Text)
           (java.io File StringReader)
           (java.nio.file Files Path)
           (java.util ArrayList LinkedHashMap TreeSet)))

(set! *warn-on-reflection* true)

;; The names of this language's files stand here and in server/names.sed only
(def extensions [".lynclj" ".lclj"])

(defn without-extension [^String n] (or (some (fn [^String e] (when (.endsWith n e) (subs n 0 (- (count n) (count e))))) (into extensions [".cljc" ".clj"])) n))

(defn derived-ns
  "ui/pages/order_items.lynclj: ui.pages.order-items. A page for [id] is ...in-id."
  [relative]
  (let [parts (str/split (str/replace (without-extension relative) "\\" "/") #"/")
        clean (fn [p] (let [q (-> p (str/replace #"^\[(\.\.\.)?(.*)\]$" "by-$2") (str/replace "_" "-") (str/replace #"[^A-Za-z0-9-]" "-"))] (if (re-find #"^[0-9]" q) (str "n" q) q)))]
    (symbol (str/join "." (map clean (remove empty? parts))))))

;; ------------------------------------------------------------------------------------------------
;; Errors

(defn distance [^String a ^String b]
  (if (> (abs (- (count a) (count b))) 3) 99
      (loop [prev (vec (range (inc (count b)))) i 0]
        (if (= i (count a)) (peek prev)
            (recur (reduce (fn [row j] (conj row (min (inc (peek row)) (inc (nth prev (inc j))) (+ (nth prev j) (if (= (Character/toLowerCase (.charAt a i)) (Character/toLowerCase (.charAt b j))) 0 1))))) [(inc i)] (range (count b))) (inc i))))))

(defn- nearest [n names] (let [best (first (sort (keep (fn [c] (let [d (distance n c)] (when (<= d (max 1 (quot (count n) 4))) [d c]))) (distinct (remove #{n} names)))))] (when best (str ": did you mean " (second best) "?"))))

(defn- root-cause ^Throwable [^Throwable t] (loop [^Throwable t t] (if-let [c (.getCause t)] (recur c) t)))

(defn- spec-message [data]
  (let [p (last (sort-by #(count (:path %)) (:clojure.spec.alpha/problems data)))
        what (:clojure.spec.alpha/args data)]
    (if (= 'even-number-of-forms? (some-> (:pred p) (as-> x (when (symbol? x) (symbol (name x)))))) (str (pr-str (:val p)) " binds names to values, two by two: one is missing in this let or loop")
    (str (if (= "Insufficient input" (:reason p)) "something is missing"
             (str (pr-str (:val p)) " isn't what stands here" (when-let [s (:pred p)] (when (symbol? s) (str " (" (name s) " says no)")))))
         " in " (let [t (pr-str what)] (if (> (count t) 90) (str (subs t 0 90) " ...") t))))))

(defn explain
  "Clojure's own messages in plain words."
  ([t] (explain t (if (instance? clojure.lang.Namespace *ns*) *ns* (the-ns 'clojure.core))))
  ([^Throwable t ns]
   (let [^Throwable c (root-cause t)
         m (str (or (.getMessage c) (.getSimpleName (class c))))
         known (fn [] (concat (map str (keys (ns-map ns))) (map str (keys (ns-aliases ns)))))]
     (or (when-let [d (and (instance? clojure.lang.ExceptionInfo c) (ex-data c))]
           (cond (:lyn/error d) m
                 (:clojure.spec.alpha/problems d) (spec-message d)))
         (when-let [[_ s] (re-find #"^Unable to resolve symbol: (\S+) in this context" m)] (str "There is no `" s "` here" (nearest s (known))))
         (when-let [[_ s] (re-find #"^No such namespace: (\S+)" m)] (str "There is no namespace or alias `" s "` here" (nearest s (map str (keys (ns-aliases ns))))))
         (when-let [[_ s] (re-find #"^No such var: (\S+)" m)]
           (let [[a n] (str/split s #"/" 2)
                 target (or (get (ns-aliases ns) (symbol a)) (find-ns (symbol a)))]
             (str "There is no `" s "`" (when target (nearest n (map str (keys (ns-publics target))))))))
         (when-let [[_ s] (re-find #"^Unable to resolve classname: (\S+)" m)] (str "There is no class " s))
         (when-let [[_ s] (re-find #"^Could not locate (\S+)__init\.class" m)] (str "There is no namespace " (-> s (str/replace "/" ".") (str/replace "_" "-")) ": it isn't in this app and in none of its libraries"))
         (when-let [[_ s] (re-find #"^Can't take value of a macro: #'(\S+)" m)] (str (last (str/split s #"/")) " is a macro: it can't be handed on as a value"))
         (when (instance? ClassNotFoundException c) (str "There is no class " m))
         m))))

(defn- error-of
  "Any exception of a file's compilation as {:message :file :line :col}."
  [unit ^Throwable t]
  (when (System/getenv "LYNCLJ_TRACE") (.printStackTrace t))
  (let [d (ex-data t)]
    (if (:lyn/error d)
      {:message (ex-message t) :file (or (:file d) (:file unit)) :line (or (:line d) 1) :col (or (:col d) 1)}
      (let [x (loop [x t best nil] (if (nil? x) best (recur (.getCause ^Throwable x) (if (instance? Compiler$CompilerException x) x best))))
            cd (when x (ex-data x))
            inner (ex-data (root-cause t))]
        (if (:lyn/error inner)
          {:message (ex-message (root-cause t)) :file (or (:file inner) (:file unit)) :line (or (:line inner) 1) :col (or (:col inner) 1)}
          (let [line (:clojure.error/line cd)
                running? (= :execution (:clojure.error/phase cd))
                where (when (or running? (nil? cd)) (dev.lyn.clojure.Where/of t))
                own (when where (re-find (re-pattern (str "^" (java.util.regex.Pattern/quote (:display unit)) ":(\\d+)")) where))]
            {:message (str (when (or running? (nil? cd)) "This file's code stopped while it was loaded: ") (explain t (or (find-ns (:ns unit)) (the-ns 'clojure.core)))
                           (when (and where (not own)) (str " (at " where ")")))
             :file (:file unit) :line (if own (parse-long (second own)) (if (and line (pos? (long line))) line 1)) :col (let [c (:clojure.error/column cd)] (if (and c (pos? (long c)) (not own)) c 1))}))))))

(defn- raise [errors]
  (let [es (mapv (fn [{:keys [message file line col]}] (LynErrors$CompileError. (str message) (str file) (int line) (int col))) (distinct errors))]
    (throw (if (= 1 (count es)) (first es) (LynErrors$CompileErrors. es)))))

;; ------------------------------------------------------------------------------------------------
;; What a file says

(defn- def-parts
  "(defn name doc? attr? sigs...) taken apart; the metadata of all places together."
  [form]
  (let [[_ name & more] form
        _ (when-not (symbol? name) (r/fail (str (first form) " needs a name first") form))
        [doc more] (if (string? (first more)) [(first more) (rest more)] [nil more])
        [attrs more] (if (and (map? (first more)) (next more)) [(first more) (rest more)] [nil more])
        m (merge (meta form) (meta name) attrs)
        sigs (if (vector? (first more)) [more] more)]
    {:name (with-meta name nil) :symbol name :doc doc :meta (dissoc m :line :column ::r/line ::r/col) :sigs sigs :line (or (:line (meta form)) 1) :form form}))

(def ^:private fn-keys #{:rpc :public :auth :permission :rate-limit :middleware :get :post :put :patch :delete :admin :service :shared :doc :tag :private :arglists :added :deprecated :const :dynamic :no-doc :static :inline :declared :redef :author :see-also :param-tags})
(def ^:private comp-keys #{:page :public :auth :permission :rate-limit :middleware :doc})

(defn- check-keys [d allowed what outside?]
  (doseq [k (keys (:meta d)) :when (and (keyword? k) (nil? (namespace k)) (not (allowed k)))]
    (let [near (first (filter #(<= (long (distance (name k) (name %))) 2) (sort allowed)))]
      ;; a word that Lyn doesn't know may have been meant as a guard: who is let in must not hang on a letter
      (when (or near outside? (contains? (into fn-keys comp-keys) k))
        (r/fail (str "^" k " says nothing about " what (if near (str ": did you mean ^" near "?") (when-not (contains? (into fn-keys comp-keys) k) ". A key of your own has a namespace, as in ^:shop/note"))) (:form d))))))

(defn- known-options [m allowed what form]
  (doseq [k (keys m) :when (not (allowed k))]
    (let [near (when (or (keyword? k) (string? k)) (first (filter #(<= (long (distance (name k) (name %))) 2) (sort allowed))))]
      (r/fail (str what " has no option " (pr-str k) (if near (str ": did you mean " near "?") (str ". It has " (str/join " " (sort allowed))))) form))))

(def ^:private outside-keys #{:rpc :public :auth :permission :rate-limit :middleware :page :admin :get :post :put :patch :delete})

(defn- stray-guards
  "Metadata that says who may do something counts in front of the name of a defn or defcomponent at the top of a file.
  Elsewhere Clojure keeps it without a word, and the function would be open."
  [form]
  (let [named (when (and (seq? form) (symbol? (first form)) (#{"defn" "defn-" "defcomponent"} (name (first form)))) (second form))]
    (r/some-form (fn [x]
                   (when-not (or (identical? x form) (identical? x named))
                     (when-let [k (and (instance? clojure.lang.IObj x) (some outside-keys (keys (meta x))))]
                       (r/fail (str "^" k " does nothing here. It stands in front of the name of a function or component: (defn ^" k " name [...] ...)") (if (r/place x) x form))))
                   false)
                 form)))

(defn- text [x] (cond (nil? x) nil (or (keyword? x) (symbol? x)) (str (symbol x)) :else (str x)))

(defn- guards [d]
  (let [m (:meta d)
        auth (:auth m)
        perms (when-let [p (:permission m)] (if (and (sequential? p) (not (map? p))) p [p]))
        _ (doseq [p perms :when (map? p)]
            (known-options p #{:key :label :group :description :fallback :enforce} "^:permission" (:form d))
            (when-not (:key p) (r/fail "^{:permission {:key \"orders.refund\" :label \"Refund orders\"}} needs the :key" (:form d))))
        rate (:rate-limit m)]
    (when (and rate (not (and (vector? rate) (<= 1 (count rate) 2) (every? pos-int? rate)))) (r/fail "^{:rate-limit [30 60]}: at most 30 requests of one address in 60 seconds" (:form d)))
    [(when auth (Analyzer$AuthAnn. (if (true? auth) nil (text auth))))
     (when rate (Analyzer$RateLimitAnn. (int (first rate)) (int (or (second rate) 60))))
     (mapv (fn [p] (if (map? p) (Analyzer$PermissionAnn. (text (:key p)) (str (:label p)) (str (:group p)) (str (:description p)) (text (:fallback p)) (not (false? (:enforce p)))) (Analyzer$PermissionAnn. (text p) "" "" "" nil true))) perms)
     (let [w (:middleware m)] (mapv text (cond (nil? w) [] (sequential? w) w :else [w])))]))

(def ^:private http-methods {:get "GET" :post "POST" :put "PUT" :patch "PATCH" :delete "DELETE"})

(defn- check-route [path d]
  (when-not (and (string? path) (str/starts-with? path "/")) (r/fail "An address begins with /, as in \"/orders/{id}\"" (:form d)))
  (str/replace path #"\{([A-Za-z_][A-Za-z0-9_-]*)\}" ":$1"))

(defn- admin-meta [d]
  (when-let [a (:admin (:meta d))]
    (let [a (if (map? a) a {})
          fields (LinkedHashMap.)]
      (known-options a #{:group :type :title :description :icon :order :group-order :ability :fields :columns :confirm :danger :auto-load :submit-label :hidden} "^:admin" (:form d))
      (doseq [[_ f] (:fields a) :when (map? f)] (known-options (update-keys f #(if (string? %) (keyword %) %)) #{:name :type :label :options :placeholder :help :default :required :min :max :step :rows} "A field of ^:admin" (:form d)))
      (doseq [[k v] (:fields a)] (.put fields (text k) (let [m (LinkedHashMap.)] (doseq [[fk fv] v] (.put m (text fk) (dev.lyn.clojure.Wire/plain fv))) m)))
      (try (AdminRegistry$AdminMeta. (or (text (:group a)) "General") (or (text (:type a)) "action") (:title a) (or (:description a) (:doc d) "") (or (text (:icon a)) "") (int (:order a 100)) (some-> (:group-order a) int) (text (:ability a))
                                     fields (mapv text (:columns a)) (:confirm a) (boolean (:danger a)) (when (contains? a :auto-load) (boolean (:auto-load a))) (:submit-label a) (boolean (:hidden a)))
           (catch IllegalArgumentException x (r/fail (str/replace (ex-message x) "@Admin" "^:admin") (:form d)))))))

(defn- params-of-fn
  "The parameters of the longest list; those that a shorter list leaves out are optional."
  [d]
  (let [lists (map first (:sigs d))
        fixed (map (fn [ps] (vec (take-while #(not= '& %) ps))) lists)
        longest (last (sort-by count fixed))
        least (apply min (map count fixed))]
    (map-indexed (fn [i p]
                   (let [nm (cond (symbol? p) (name p) (map? p) (if (:as p) (name (:as p)) (str "values" (when (pos? (long i)) i))) :else (str "values" (when (pos? (long i)) i)))]
                     (Analyzer$Param. (or (text (:tag (meta p))) (if (= "request" nm) "LynRequest" "")) nm (when (>= (long i) (long least)) "nil"))))
                 longest)))

(defn- source-of-form [^String source d]
  ;; the text from the form's line up to the next form that begins a line
  (let [lines (str/split-lines source) from (dec (long (:line d)))]
    (str/join "\n" (cons (nth lines from "") (take-while #(not (re-find #"^[\(<]" %)) (drop (inc from) lines))))))

(defn- defn? [f] (and (seq? f) ('#{defn defn-} (first f))))
(defn- component-form? [f] (and (seq? f) (= 'defcomponent (first f))))

(defn- jsx-of [m]
  (cond
    (string? m) (JsxAst$Text. m)
    (r/exprs? m) (JsxAst$Expr. (str/join " " (map #(binding [*print-meta* false] (pr-str (r/walk (fn [x] (if (r/markup? x) '<markup> x)) %))) (:forms m))) (int (or (:line (r/place m)) 0)))
    :else (let [line (int (or (:line (r/place m)) 0)) kids (mapv jsx-of (:kids m))
                attrs (mapv (fn [{:keys [name value]}] (cond (true? value) (JsxAst$Attr. (text name) "bool" "true") (string? value) (JsxAst$Attr. (text name) "string" value)
                                                             :else (JsxAst$Attr. (if (= :spread name) "..." (text name)) "expr" (.code ^JsxAst$Expr (jsx-of value)) line))) (:attrs m))]
            (cond (nil? (:tag m)) (JsxAst$Fragment. kids line)
                  (component/component-tag? m) (JsxAst$Component. (:tag m) attrs kids line)
                  :else (JsxAst$Element. (:tag m) attrs kids line)))))

(defn- outer-markup [form]
  (let [out (volatile! [])]
    (letfn [(look [x] (cond (r/markup? x) (vswap! out conj x) (record? x) nil (map? x) (doseq [[k v] x] (look k) (look v)) (coll? x) (run! look x)))] (look form))
    @out))

(defn read-unit
  "One .lynclj file: its namespace, components and functions. display: its path as messages name it."
  [file display ^String source]
  (let [own-ns (derived-ns display)
        forms (r/read-all source (str own-ns))
        ns-form (first (filter #(and (seq? %) (= 'ns (first %))) forms))
        ns-name (if ns-form (with-meta (second ns-form) nil) own-ns)
        _ (when (and ns-form (not (identical? ns-form (first forms)))) (r/fail "(ns ...) is the first form of a file" ns-form))
        _ (when (and ns-form (not (symbol? (second ns-form)))) (r/fail "(ns ...) needs a name" ns-form))
        forms (if ns-form (rest forms) forms)
        _ (run! stray-guards forms)
        comps (for [f forms :when (component-form? f)]
                (let [d (def-parts f)
                      _ (when-not (re-matches #"[A-Z][A-Za-z0-9]*" (str (:name d))) (r/fail (str "A component's name begins with a capital letter and has only letters and digits: " (str/join (map str/capitalize (str/split (str (:name d)) #"[^A-Za-z0-9]+")))) f))
                      _ (when-not (and (= 1 (count (:sigs d))) (vector? (first (first (:sigs d))))) (r/fail "A component has a vector of parameters and its markup: (defcomponent Badge [text] <b>{text}</b>)" f))
                      _ (check-keys d comp-keys "a component" true)
                      [ps & body] (first (:sigs d))]
                  (merge d (component/params-of ps) {:name (str (:name d)) :ns ns-name :body body :file file :display display})))
        fns (for [f forms :when (defn? f)]
              (let [d (def-parts f)]
                (check-keys d fn-keys "a function" (some outside-keys (keys (:meta d))))
                (when-not (and (seq (:sigs d)) (every? #(and (sequential? %) (vector? (first %))) (:sigs d))) (r/fail "A function has a vector of parameters: (defn total [items] ...)" f))
                (when (and (= 'defn- (first f)) (:rpc (:meta d))) (r/fail "A private function can't be ^:rpc: use defn" f))
                (let [m (:meta d)]
                  (when (and (:rpc m) (not (or (:public m) (:auth m) (:permission m))))
                    (r/fail (str (:name d) " can be called by everybody who knows the address of this app. Say who may: ^:public, ^:auth (whoever is signed in) or ^{:permission \"...\"} beside ^:rpc") f))
                  (when (and (some m [:get :post :put :patch :delete]) (not (or (:public m) (:auth m) (:permission m))))
                    (r/fail (str (:name d) " answers everybody who knows its address. Say who may: ^:public, ^:auth (whoever is signed in) or ^{:permission \"...\"} beside it") f))
                  (when (and (:rpc m) (:shared m)) (r/fail "^:rpc runs on the server and ^:shared in the browser too: choose one" f)))
                d))]
    {:file file :display display :source source :ns ns-name :ns-form (or ns-form (list 'ns ns-name)) :forms (vec forms) :components (vec comps) :functions (vec fns)
     :defines (set (keep #(when (and (seq? %) (symbol? (first %)) (str/starts-with? (name (first %)) "def") (symbol? (second %))) (with-meta (second %) nil)) forms))
     :hash (FileCompiler/sha1Hex source)}))

(defn- needed
  "The namespaces that an ns form asks for."
  [ns-form]
  (set (mapcat (fn [clause]
                 (when (and (seq? clause) (#{:require :use :require-macros} (first clause)))
                   (mapcat (fn look [x] (cond (symbol? x) [x] (and (vector? x) (symbol? (first x))) [(first x)] (and (seq? x) (symbol? (first x))) (map #(symbol (str (first x) "." (if (vector? %) (first %) %))) (rest x)))) (rest clause))))
               (rest ns-form))))

(defn- helper-ns-form [^String source]
  (binding [*read-eval* false *default-data-reader-fn* tagged-literal]
    (let [rd (java.io.PushbackReader. (StringReader. source))]
      (loop []
        (let [f (read {:eof ::end :read-cond :allow} rd)]
          (cond (= ::end f) nil (and (seq? f) (= 'ns (first f))) f :else (recur)))))))

(defn read-helper [file display source]
  (let [f (try (helper-ns-form source) (catch Throwable _ nil))]
    {:file file :display display :source source :helper? true :ns (if f (with-meta (second f) nil) (derived-ns display)) :ns-form f :hash (FileCompiler/sha1Hex source)
     :macros? (boolean (re-find #"\(defmacro|\^:const" source))}))

;; ------------------------------------------------------------------------------------------------
;; Clojure's compiler gets each form as the reader of this package made it

(def ^:private ^:dynamic *forms* nil)
(defn- form-reader [n] (nth *forms* n))

(defn- loader-text [forms] (str/join "\n" (map-indexed (fn [i _] (str "#lyn/form " i)) forms)))

(defn- run-forms
  "Evaluates forms in the namespace, as if they stood in the file."
  [ns-name display forms]
  (binding [*ns* (or (find-ns ns-name) (the-ns 'user)) *forms* (vec forms) *data-readers* (assoc *data-readers* 'lyn/form form-reader) *warn-on-reflection* false *unchecked-math* false]
    (Compiler/load (StringReader. (loader-text forms)) display display)))

(def ^:private stripped-tags '#{long int double boolean Long Integer Double Boolean UploadedFile LynRequest})

(defn- without-tags [form]
  ;; hints on parameters are for requests; the function itself takes any value
  (letfn [(param [p] (if (and (symbol? p) (stripped-tags (:tag (meta p)))) (vary-meta p dissoc :tag) p))
          (sig [s] (if (and (seq? s) (vector? (first s))) (with-meta (cons (with-meta (mapv param (first s)) (meta (first s))) (rest s)) (meta s)) s))]
    (with-meta (apply list (map (fn [x] (cond (vector? x) (with-meta (mapv param x) (meta x)) (seq? x) (sig x) :else x)) form)) (meta form))))

(defn- top-form
  "A form of a file that isn't a component, as Clojure compiles it."
  [cx unit form]
  (let [f (if (and (seq? form) (= 'defcomponent (first form))) (r/fail "defcomponent" form) form)
        f (if (defn? f) (let [t (without-tags f)
                              m (meta form)
                              extra (dissoc m :line :column ::r/line ::r/col)]
                          (if (seq extra) (with-meta (list* (first t) (vary-meta (second t) merge extra) (nnext t)) m) t)) f)]
    (component/ticking (component/plain-top cx {:ns (or (find-ns (:ns unit)) *ns*) :locals {}} f))))

(defn- begin-forms [unit] [(r/plain (:ns-form unit)) (list `app/begin! (list 'quote (vec (:defines unit))))])
(defn- declared [unit] (when (seq (:components unit)) [(cons 'clojure.core/declare (map #(with-meta (symbol (:name %)) {:lyn/component true}) (:components unit)))]))

;; where forms are read before their file has a namespace (clojure.main makes this one; other ways to start don't)
(when-not (find-ns 'user) (binding [*ns* (create-ns 'user)] (refer 'clojure.core)))

;; what is loaded now, by namespace: {:hash :defines :own}
(defonce ^:private loaded (atom {}))
(defonce ^:private lock (Object.))

(defn- clear-names!
  "Takes away what the namespace had from its last version: aliases, referred names, and own names that are gone."
  [unit]
  (when-let [n (find-ns (:ns unit))]
    (doseq [[a _] (ns-aliases n)] (ns-unalias n a))
    (doseq [[s v] (ns-map n) :when (and (var? v) (not= (.ns ^clojure.lang.Var v) n) (not= "clojure.core" (str (.name (.ns ^clojure.lang.Var v)))))] (ns-unmap n s))
    (doseq [s (:own (get @loaded (:ns unit)))] (when-not (or (contains? (:defines unit) s) (some #(= (str s) (:name %)) (:components unit))) (ns-unmap n s)))))

(defn- load-helper [unit]
  (when (find-ns (:ns unit)) (doseq [[a _] (ns-aliases (:ns unit))] (ns-unalias (:ns unit) a)))
  (binding [*ns* (the-ns 'user) *warn-on-reflection* false *unchecked-math* false *data-readers* (merge *data-readers* default-data-readers)]
    (Compiler/load (StringReader. (:source unit)) (:display unit) (:display unit)))
  (when-not (find-ns (:ns unit)) (r/fail (str "This file begins with (ns " (:ns unit) ")") {:line 1 :col 1}))
  (dosync (alter @#'clojure.core/*loaded-libs* conj (:ns unit))))

(defn- in-order
  "Units so that each comes behind the ones that it needs."
  [units]
  (let [by-ns (into {} (map (juxt :ns identity) units))
        out (volatile! []) done (volatile! #{})]
    (letfn [(visit [u path]
              (when-not (@done (:ns u))
                (when (some #{(:ns u)} path) (r/fail (str "These namespaces need each other in a circle: " (str/join " -> " (conj (vec (drop-while #(not= % (:ns u)) path)) (:ns u))) ". Move what both need into one of its own") {:line 1 :col 1} {:file (:file u)}))
                (doseq [n (sort (needed (:ns-form u))) :let [o (by-ns n)] :when o] (visit o (conj path (:ns u))))
                (vswap! done conj (:ns u))
                (vswap! out conj u)))]
      (doseq [u units] (visit u []))
      @out)))

(defn- context-of [units]
  (let [comps (into {} (for [u units c (:components u)] [(:name c) (assoc c :interactive? (component/interactive? (or (find-ns (:ns u)) (the-ns 'clojure.core)) (:form c)))]))
        shared (into {} (for [u units d (:functions u)] [(symbol (str (:ns u)) (str (:name d))) (assoc (select-keys d [:sigs :line]) :file (:file u))]))]
    {:components comps
     :no-component (fn [tag at] (r/fail (str "There is no component <" tag ">" (nearest tag (keys comps))) at))
     :source-of shared :distance distance :explain explain}))

(defn- interactive-later [cx units]
  (update cx :components (fn [cs] (into {} (for [[n c] cs] [n (assoc c :interactive? (component/interactive? (the-ns (:ns c)) (:form c)))])))))

(defn- in-unit [unit f] (try (f) nil (catch StackOverflowError _ {:message "The code is nested too deeply" :file (:file unit) :line 1 :col 1}) (catch Throwable t (error-of unit t))))

(defn- load-unit!
  "Loads a file's namespace, all but the components. The errors, or nil."
  [cx unit check?]
  (if (:helper? unit)
    (some-> (in-unit unit #(load-helper unit)) vector)
    (let [ns-error (in-unit unit #(do (clear-names! unit) (run-forms 'user (:display unit) [(first (begin-forms unit))]) (run-forms (:ns unit) (:display unit) (rest (begin-forms unit)))
                                      (when-let [d (declared unit)] (run-forms (:ns unit) (:display unit) d))))]
      (if ns-error [ns-error]
          (vec (keep (fn [form]
                       (when-not (component-form? form)
                         (in-unit unit #(let [f (top-form cx unit form)
                                              f (if (and check? (not (and (seq? form) ('#{defmacro declare} (first form)))) (not (and (seq? form) (= 'def (first form)) (js/constant? (last form)))))
                                                  (list 'fn* [] f) f)]
                                          (run-forms (:ns unit) (:display unit) [f])
                                          (when (and check? (defn? form))
                                            (let [d (def-parts (without-tags form)) v (ns-resolve (the-ns (:ns unit)) (:name d))]
                                              (alter-meta! v merge (:meta d) {:arglists (map first (:sigs d)) :name (:name d) :ns (the-ns (:ns unit))})))))))
                     (:forms unit)))))))

(defn- fn-def [unit d]
  (let [m (:meta d) [auth rate perms middleware] (guards d)
        routes (for [[k method] http-methods :when (get m k)] [(check-route (get m k) d) method])
        _ (when (> (count (distinct (map first routes))) 1) (r/fail "One function answers at one address" (:form d)))
        admin (admin-meta d)
        f (Analyzer$FnDef. (or (text (:tag m)) "") (str (:name d)) (vec (params-of-fn d)) (source-of-form (:source unit) d) (int (:line d))
                           (when (seq routes) (Analyzer$RouteAnn. (ffirst routes) (vec (map second routes)))) auth rate perms admin (or (:doc d) (:doc m) ""))]
    (set! (.isPrivate f) (not (or (:rpc m) (seq routes) admin (:service m))))
    (set! (.calledFromHandlers f) (boolean (:rpc m)))
    (set! (.bodyLine f) (int (:line d)))
    (set! (.middleware f) (ArrayList. ^java.util.Collection middleware))
    (set! (.service f) (text (:service m)))
    f))

(defn- comp-def [unit c nodes]
  (let [[auth rate perms middleware] (guards c)
        page (:page (:meta c))
        markup (outer-markup (:body c))
        body (str (str/join " " (map (fn [m] (.add ^ArrayList nodes (jsx-of m)) (str "__lyn_jsx__(" (dec (.size ^ArrayList nodes)) ")")) markup)) "\n" (source-of-form (:source unit) c))
        d (Analyzer$CompDef. (:name c) (mapv (fn [p] (Analyzer$Param. (or (text (:tag p)) (if (= 'request (:name p)) "LynRequest" "")) (str (:name p)) (when (:default? p) (pr-str (:default p))))) (:params c)) body [] (int (:line c))
                             (when page (Analyzer$RouteAnn. (check-route page c) ["GET"])) auth rate perms)
        env {:ns (the-ns (:ns unit)) :locals {}}]
    (set! (.bodyLine d) (int (:line c)))
    (set! (.middleware d) (ArrayList. ^java.util.Collection middleware))
    (set! (.isInteractive d) (boolean (component/interactive? (the-ns (:ns unit)) (:form c))))
    (doseq [[n kind init] (component/signals-in env (:body c))]
      (case kind
        :state (.add (.stateVars d) (Analyzer$StateVar. (str n) (pr-str (second init))))
        :context (.add (.contextVars d) (Analyzer$ContextVar. (str n) (str "\"" (subs (str (second init)) (if (keyword? (second init)) 1 0)) "\"") (pr-str (nth init 2 nil))))
        :live (.add (.liveVars d) (Analyzer$LiveVar. (str n) (pr-str (second init)) (pr-str (nth init 2 nil))))
        nil))
    d))

(defn- compiled-file [cx unit check?]
  ;; [CompiledFile errors component-forms]
  (let [js-of (LinkedHashMap.) metas (LinkedHashMap.) calls (TreeSet.) nodes (ArrayList.) errors (volatile! []) server (volatile! [])
        note (fn [c f] (try (f) (catch Throwable t (vswap! errors conj (error-of unit t)) nil)))
        comps (vec (keep (fn [c]
                           (note c #(let [out (update (component/compile-component cx c) :server component/ticking)]
                                      (run-forms (:ns unit) (:display unit) [(if check? (list 'fn* [] (:server out)) (:server out))])
                                      (vswap! server conj (:server out))
                                      (.put js-of (:name c) (or (:js out) ""))
                                      (.put metas (:name c) (JsEmitter$CompMeta. (boolean (:js out)) (vec (:modules out)) [] (count (str (:js out)))))
                                      (.addAll calls (:calls out))
                                      (comp-def unit c nodes))))
                         (:components unit)))
        fns (vec (keep (fn [d] (note d #(fn-def unit d))) (:functions unit)))]
    [(FileCompiler$CompiledFile. (:file unit) (str (:ns unit)) (:hash unit) (binding [*print-meta* false] (str/join "\n" (map pr-str @server))) js-of metas
                                 (Analyzer$Analysis. (:file unit) (:source unit) "" nodes (vec (map str (needed (:ns-form unit)))) [] comps fns) calls)
     @errors @server]))

(defonce ^:private last-build (atom nil))

(defn- relative [^LynConfig config ^Path p]
  (let [p (.normalize (.toAbsolutePath p)) root (.normalize (.toAbsolutePath (.root config)))]
    (str/replace (str (if (.startsWith p root) (.relativize root p) (.getFileName p))) File/separator "/")))

(defn compile-project
  "What dev.lyn.compiler.HostCompiler/compile describes."
  [^LynConfig config sources helpers check? foreign?]
  (locking lock
    (let [migrations (some-> (.migrationsDir config) .toAbsolutePath .normalize)
          read-one (fn [f] (try [(f) nil] (catch Throwable t [nil t])))
          pairs (concat (for [[^Path p src] sources :let [d (relative config p)]] [p d (read-one #(read-unit (str p) d src))])
                        (for [^Path p helpers :when (not (and migrations (.startsWith (.normalize (.toAbsolutePath p)) ^Path migrations)))]
                          (let [d (relative config p)] [p d (read-one #(read-helper (str p) d (slurp (.toFile p))))])))
          bad (keep (fn [[p d [_ t]]] (when t (error-of {:file (str p) :display d :ns 'user} t))) pairs)
          _ (when (seq bad) (raise bad))
          units (map (fn [[_ _ [u]]] u) pairs)
          _ (doseq [[n us] (group-by :ns units) :when (next us)]
              (raise [{:message (str "The namespace " n " is " (:display (first us)) " too: a namespace has one file") :file (:file (second us)) :line 1 :col 1}]))
          units (try (in-order units) (catch clojure.lang.ExceptionInfo t (raise [(error-of (first units) t)])))
          cx (context-of units)
          before @loaded
          changed (reduce (fn [out u] (let [old (get before (:ns u))]
                                        (if (or check? (nil? old) (:check? old) (not= (:hash old) (:hash u)) (not= (:file old) (:file u)) (some #(and (contains? out %) (:macros? (first (filter (fn [x] (= % (:ns x))) units)))) (needed (:ns-form u)))) (conj out (:ns u)) out))) #{} units)
          _ (doseq [[n _] before :when (and (not check?) (not-any? #(= n (:ns %)) units))] (swap! loaded dissoc n))
          errors (reduce (fn [errors u]
                           (if-not (contains? changed (:ns u)) errors
                                   (let [es (load-unit! cx u check?)]
                                     (if (seq es) (do (swap! loaded dissoc (:ns u)) (into errors es))
                                         (do (swap! loaded assoc (:ns u) {:hash (:hash u) :file (:file u) :check? check? :own (into (set (:defines u)) (map #(symbol (:name %)) (:components u)))}) errors)))))
                         [] units)
          _ (when (seq errors) (raise errors))
          cx (interactive-later cx units)
          results (doall (for [u units :when (not (:helper? u))] [u (compiled-file cx u check?)]))
          errors (mapcat (fn [[_ [_ es]]] es) results)
          _ (when (seq errors) (doseq [[u] results] (swap! loaded dissoc (:ns u))) (raise errors))
          out (LinkedHashMap.)]
      (doseq [[p] pairs, [u [cf]] results :when (= (str p) (:file u))] (.put out p cf))
      (when-not check? (reset! last-build {:units units :server (into {} (map (fn [[u [_ _ s]]] [(:ns u) s]) results)) :cx cx :root (.root config)}))
      out)))

(defn compile-one [source file]
  (let [d (last (str/split (str file) #"[/\\]"))
        u (try (read-unit (str file) d source) (catch Throwable t (raise [(error-of {:file (str file) :display d :ns 'user} t)])))
        cx (context-of [u])
        es (load-unit! cx u true)
        _ (when (seq es) (raise es))
        ;; a file on its own may use components that are elsewhere
        cx (assoc (interactive-later cx [u]) :no-component (fn [_ _] nil) :alone? true)
        [cf errors] (compiled-file cx u true)]
    (when (seq errors) (raise errors))
    cf))

(defn analyze [source file]
  (let [d (last (str/split (str file) #"[/\\]"))
        u (try (read-unit (str file) d source) (catch Throwable t (raise [(error-of {:file (str file) :display d :ns 'user} t)])))
        nodes (ArrayList.)
        plain-ns (do (when-not (find-ns 'lyn.analysis) (binding [*ns* (create-ns 'lyn.analysis)] (refer 'clojure.core) (app/begin! []))) 'lyn.analysis)
        u* (assoc u :ns plain-ns)]
    (Analyzer$Analysis. (str file) source "" nodes (vec (map str (needed (:ns-form u)))) [] (mapv #(comp-def u* % nodes) (:components u)) (mapv #(fn-def u* %) (:functions u)))))

;; ------------------------------------------------------------------------------------------------
;; Setup, migrations, and what `lynclj build` compiles

(defn setup-namespace [^LynConfig config]
  (let [^String named (some-> (.bootstrap config) str/trim not-empty)
        ^Path file (.resolve ^Path (.root config) ^String (or (when (and named (str/includes? named "/")) named) "app/setup.clj"))]
    (cond
      (and named (not (str/includes? named "/")) (not (str/ends-with? named ".clj"))) (do (when-not (find-ns (symbol named)) (throw (IllegalStateException. (str "lyn.json's \"bootstrap\" names " named ", and there is no such namespace in app/")))) named)
      (Files/isRegularFile file (make-array java.nio.file.LinkOption 0)) (str (:ns (read-helper (str file) (relative config file) (slurp (.toFile file)))))
      named (throw (IllegalStateException. (str "lyn.json's \"bootstrap\" names " named ", which isn't there"))))))

(defonce ^:private migrations-loaded (atom {}))
(defn load-migration [^Path file ns-part]
  (let [src (slurp (.toFile file))
        u (read-helper (str file) (str "database/migrations/" (.getFileName file)) src)
        n (or (when (:ns-form u) (:ns u)) (symbol (str "database.migrations." ns-part)))]
    (when (not= src (get @migrations-loaded n))
      (when-let [e (in-unit u #(binding [*ns* (create-ns n)]
                                 (when-not (:ns-form u) (refer 'clojure.core) (when-not (get (ns-aliases *ns*) 'db) (alias 'db 'lyn.db)))
                                 (Compiler/load (StringReader. src) (:display u) (:display u))))]
        (raise [e]))
      (swap! migrations-loaded assoc n src))
    (str n)))

(defn class-path-of [n] (str (str/replace (munge (str n)) "." "/")))

(defn compile-ahead!
  "Writes classes of everything that compile-project has loaded into a folder: namespaces in their order."
  [^String folder migration-files]
  (let [{:keys [units server cx]} @last-build]
    (binding [*compile-path* folder *compile-files* true *warn-on-reflection* false *unchecked-math* false *ns* (the-ns 'user)
              *compiler-options* {:elide-meta [:line :column :file :doc :added]}]
      (doseq [u units]
        (let [path (str (class-path-of (:ns u)) ".clj")]
          (if (:helper? u)
            (Compiler/compile (StringReader. (:source u)) path (:display u))
            (let [forms (concat [(first (begin-forms u)) '(clojure.core/require (quote lyn.app))] (rest (begin-forms u)) (declared u) (map #(top-form cx u %) (remove component-form? (:forms u))) (get server (:ns u)))]
              (when-let [n (find-ns (:ns u))] (doseq [[a _] (ns-aliases n)] (ns-unalias n a)))
              (binding [*forms* (vec forms) *data-readers* (assoc *data-readers* 'lyn/form form-reader)]
                (Compiler/compile (StringReader. (loader-text forms)) path (:display u)))))))
      (doseq [^Path f migration-files]
        (let [ns-part (str/replace (without-extension (str (.getFileName f))) "_" "-") n (symbol (load-migration f ns-part)) src (slurp (.toFile f))
              src (if (helper-ns-form src) src (str "(ns " n " (:require [lyn.db :as db])) " src))]
          (Compiler/compile (StringReader. src) (str (class-path-of n) ".clj") (str "database/migrations/" (.getFileName f))))))))
