(ns lyn.compiler.reader
  "Reads .lynclj files: Clojure's forms, with markup wherever a form may stand. Every list, vector, map and symbol
  knows its place in the file, so that each message can name it."
  (:require [clojure.string :as str])
  (:import (java.util ArrayList)))

(set! *warn-on-reflection* true)

(defrecord Markup [tag attrs kids])          ; tag nil: a fragment. attrs: {:name :value}, a value is a string, true or an Exprs
(defrecord Exprs [forms])                    ; what stands in { }
(defrecord Quasi [text])                     ; `(...): read again by Clojure's own reader, in the file's namespace

(defn markup? [x] (instance? Markup x))
(defn exprs? [x] (instance? Exprs x))
(defn quasi? [x] (instance? Quasi x))

(defn fail
  "An error at a place: at is {:line :col}, a form that knows its place, or nil."
  ([message at] (fail message at nil))
  ([message at more]
   (let [m (if (and (map? at) (:line at)) at (meta at))]
     (throw (ex-info message (merge {:lyn/error true :line (or (:line m) (::line m)) :col (or (:col m) (:column m) (::col m))} more))))))

(defn place
  "{:line :col} of a form, or nil."
  [x]
  (let [m (meta x)]
    (when-let [l (or (:line m) (::line m))] {:line l :col (or (:column m) (::col m) 1)})))

(defn at
  "x with the place of y, when x can have one and has none."
  [x y]
  (if (and (instance? clojure.lang.IObj x) (nil? (place x)))
    (if-let [p (place y)]
      (if (seq? x)
        (with-meta (if (instance? clojure.lang.IPersistentList x) x (apply list x)) (assoc (meta x) :line (:line p) :column (:col p)))
        (vary-meta x assoc ::line (:line p) ::col (:col p)))
      x)
    x))

(def void-tags #{"area" "base" "br" "col" "embed" "hr" "img" "input" "link" "meta" "param" "source" "track" "wbr"})

(def ^:private entities
  {"amp" "&" "lt" "<" "gt" ">" "quot" "\"" "apos" "'" "nbsp" "\u00a0" "copy" "©" "reg" "®" "trade" "™" "hellip" "…" "mdash" "—" "ndash" "–"
   "middot" "·" "bull" "•" "laquo" "«" "raquo" "»" "lsquo" "‘" "rsquo" "’" "ldquo" "“" "rdquo" "”" "times" "×" "divide" "÷" "deg" "°" "euro" "€"
   "pound" "£" "yen" "¥" "cent" "¢" "sect" "§" "para" "¶" "larr" "←" "rarr" "→" "uarr" "↑" "darr" "↓" "check" "✓" "infin" "∞" "ne" "≠" "le" "≤" "ge" "≥"
   "frac12" "½" "frac14" "¼" "frac34" "¾" "plusmn" "±" "shy" "\u00ad" "ensp" "\u2002" "emsp" "\u2003" "thinsp" "\u2009" "zwnj" "\u200c" "zwj" "\u200d"})

(defn decode-entities [^String s]
  (if (neg? (.indexOf s "&"))
    s
    (str/replace s #"&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{1,30});"
                 (fn [[all ^String e]]
                   (if (= \# (.charAt e 0))
                     (let [n (if (#{\x \X} (.charAt e 1)) (Integer/parseInt (subs e 2) 16) (Integer/parseInt (subs e 1)))]
                       (if (and (Character/isValidCodePoint n) (pos? n) (not (<= 0xd800 n 0xdfff))) (String. (Character/toChars n)) all))
                     (get entities e all))))))

(defn jsx-text
  "Text between tags as JSX reads it: a line break with the blanks around it is nothing, or one blank between words."
  [^String s]
  (let [lines (str/split s #"\r\n|\n|\r" -1)
        n (count lines)]
    (->> (map-indexed (fn [i ^String l]
                        (let [l (str/replace l "\t" " ")
                              l (if (pos? i) (str/replace l #"^ +" "") l)]
                          (if (< i (dec n)) (str/replace l #" +$" "") l)))
                      lines)
         (remove #(= "" %))
         (str/join " "))))

(defprotocol Source
  (line-col [this i]))

(deftype Text [^String s ^ints starts]
  Source
  (line-col [_ i]
    (let [k (java.util.Arrays/binarySearch starts (int i))
          l (if (neg? k) (- (- k) 2) k)]
      {:line (inc l) :col (inc (- (int i) (aget starts l)))})))

(defn- text-of ^Text [^String s]
  (let [out (ArrayList.)]
    (.add out (int 0))
    (loop [i 0]
      (let [k (.indexOf s "\n" i)]
        (when-not (neg? k) (.add out (int (inc k))) (recur (inc k)))))
    (Text. s (int-array out))))

(declare read-form read-markup)

(def ^:private eof (Object.))
(def ^:private skipped (Object.))

(defn- space? [c] (or (Character/isWhitespace (char c)) (= c \,)))
(defn- ends-token? [c] (or (space? c) (case (char c) (\( \) \[ \] \{ \} \" \; \^ \` \~ \@ \\) true false)))
(defn- letter? [c] (let [c (int c)] (or (<= 65 c 90) (<= 97 c 122))))

(deftype Reader [^Text text ^String s ^ints pos opts])
;; opts: a volatile map: :ns the file's namespace (a string), :aliases {"db" "lyn.db"}, :args the % of an open #( ), or nil

(defn- err [^Reader r i message] (fail message (line-col (.text r) i)))
(defn- peek-at [^Reader r k] (let [i (+ (aget ^ints (.pos r) 0) (int k))] (when (< i (.length ^String (.s r))) (.charAt ^String (.s r) i))))
(defn- here ^long [^Reader r] (aget ^ints (.pos r) 0))
(defn- go! [^Reader r i] (aset ^ints (.pos r) 0 (int i)))
(defn- step! [^Reader r n] (go! r (+ (here r) (long n))))

(defn- blanks! [^Reader r]
  (loop []
    (when-let [c (peek-at r 0)]
      (cond
        (space? c) (do (step! r 1) (recur))
        (or (= c \;) (and (= c \#) (= \! (peek-at r 1))))
        (let [e (.indexOf ^String (.s r) "\n" (int (here r)))]
          (go! r (if (neg? e) (count (.s r)) e))
          (recur))))))

(defn- token! ^String [^Reader r]
  (let [from (here r)]
    (loop []
      (let [c (peek-at r 0)]
        (when (and c (or (not (ends-token? c)))) (step! r 1) (recur))))
    (subs (.s r) from (here r))))

(defn- pos-of [^Reader r i] (line-col (.text r) i))

(defn- with-place [^Reader r i x]
  (if (instance? clojure.lang.IObj x)
    (let [{:keys [line col]} (pos-of r i)]
      (if (seq? x)
        (vary-meta x assoc :line line :column col)
        (vary-meta x assoc ::line line ::col col)))
    x))

(defn- items!
  "Forms up to the closing sign."
  [^Reader r open close from]
  (let [out (ArrayList.)]
    (loop []
      (blanks! r)
      (let [c (peek-at r 0)]
        (cond
          (nil? c) (err r from (str "This " open " is never closed"))
          (= c close) (step! r 1)
          (#{\) \] \}} c) (err r (here r) (str "Found " c " where " close " belongs: the " open " in line " (:line (pos-of r from)) " is still open"))
          :else (let [x (read-form r)] (when-not (identical? x skipped) (.add out x)) (recur)))))
    (vec out)))

(defn- lisp-string [^Reader r]
  (let [from (here r)]
    (step! r 1)
    (loop []
      (case (peek-at r 0)
        nil (err r from "This text is never closed: a \" is missing")
        \\ (do (step! r 2) (recur))
        \" (step! r 1)
        (do (step! r 1) (recur))))
    (subs (.s r) from (min (count (.s r)) (here r)))))

(defn- clj-read [^Reader r from ^String t]
  (try (binding [*read-eval* false] (read-string {:read-cond :allow :features #{:clj}} t))
       (catch Exception e (err r from (let [m (str (.getMessage e))] (if (str/starts-with? m "EOF") (str "This isn't complete: " t) m))))))

(defn- atom! [^Reader r]
  (let [from (here r)
        t (token! r)]
    (cond
      (= t "") (err r from (str "Clojure has no form that begins with " (peek-at r 0)))
      (str/starts-with? t "::")
      (let [n (subs t 2)
            i (.indexOf n "/")]
        (cond
          (= n "") (err r from "A keyword needs a name behind ::")
          (neg? i) (keyword (or (:ns @(.opts r)) "user") n)
          :else (let [a (subs n 0 i)]
                  (keyword (or (get (:aliases @(.opts r)) a) (err r from (str "No namespace is required here as " a))) (subs n (inc i))))))
      :else (let [x (clj-read r from t)]
              (if (and (symbol? x) (:args @(.opts r)) (re-matches #"%(&|[1-9][0-9]*)?" (name x)))
                (let [k (cond (= "%" (name x)) 1 (= "%&" (name x)) :rest :else (parse-long (subs (name x) 1)))
                      args (:args @(.opts r))
                      g (or (get args k) (gensym (if (= k :rest) "rest__" (str "p" k "__"))))]
                  (vswap! (.opts r) assoc :args (assoc args k g))
                  (with-place r from g))
                (with-place r from x))))))

(defn- next! [^Reader r what from]
  (loop []
    (blanks! r)
    (when (nil? (peek-at r 0)) (err r from (str "A form is missing behind " what)))
    (when (#{\) \] \}} (peek-at r 0)) (err r (here r) (str "A form is missing behind " what)))
    (let [x (read-form r)] (if (identical? x skipped) (recur) x))))

(defn- map-of [^Reader r from items]
  (when (odd? (count items)) (err r from "A map needs a value for each key: this one has an odd number of forms"))
  (let [ks (take-nth 2 items)]
    (when-not (or (empty? ks) (apply distinct? ks))
      (err r from (str "This map has the key " (pr-str (first (keep (fn [[k n]] (when (> n 1) k)) (frequencies ks)))) " twice"))))
  (apply array-map items))

(defn- meta-of [m] (cond (keyword? m) {m true} (symbol? m) {:tag m} (string? m) {:tag m} (map? m) m (vector? m) {:param-tags m}))

(defn- dispatch! [^Reader r]
  (let [from (here r)
        c (peek-at r 1)]
    (case c
      \( (let [outer (:args @(.opts r))]
           (when outer (err r from "#( ) can't stand inside another #( ): write the inner one as (fn [x] ...)"))
           (vswap! (.opts r) assoc :args {})
           (step! r 1)
           (let [body (with-place r (inc from) (apply list (do (step! r 1) (items! r \( \) (inc from)))))
                 args (:args @(.opts r))
                 most (apply max 0 (filter number? (keys args)))
                 names (mapv #(or (get args %) (gensym (str "p" % "__"))) (range 1 (inc most)))]
             (vswap! (.opts r) assoc :args nil)
             (with-place r from (list 'fn (if-let [more (:rest args)] (conj names '& more) names) body))))
      \{ (do (step! r 2)
             (let [items (items! r \{ \} (inc from))]
               (when-not (or (empty? items) (apply distinct? items)) (err r from "This set has an element twice"))
               (with-place r from (set items))))
      \" (do (step! r 1) (let [t (lisp-string r)] (clj-read r from (str "#" t))))
      \' (do (step! r 2) (with-place r from (list 'var (next! r "#'" from))))
      \_ (do (step! r 2) (next! r "#_" from) skipped)
      \^ (do (step! r 1) (read-form r))
      \# (do (step! r 2) (let [t (token! r)] (clj-read r from (str "##" t))))
      \< (err r from "There is no reader form #<")
      \= (err r from "#= isn't read in .lynclj files")
      \? (let [splice (= \@ (peek-at r 2))]
           (step! r (if splice 3 2))
           (when splice (err r from "#?@ isn't read in .lynclj files: they are for Clojure on the JVM only"))
           (blanks! r)
           (let [items (do (when (not= \( (peek-at r 0)) (err r from "#? needs a list: #?(:clj ...)")) (step! r 1) (items! r \( \) from))
                 hit (first (filter (fn [[k]] (#{:clj :default} k)) (partition 2 items)))]
             (if hit (second hit) skipped)))
      \: (do (step! r 1)
             (let [t (token! r)
                   k (if (str/starts-with? t "::") (or (get (:aliases @(.opts r)) (subs t 2)) (if (= t "::") (:ns @(.opts r)) (err r from (str "No namespace is required here as " (subs t 2))))) (subs t 1))]
               (blanks! r)
               (when (not= \{ (peek-at r 0)) (err r from "#: needs a map"))
               (step! r 1)
               (let [m (map-of r from (items! r \{ \} from))]
                 (with-place r from (into (array-map) (map (fn [[x v]] [(cond (and (keyword? x) (nil? (namespace x))) (keyword k (name x)) (and (keyword? x) (= "_" (namespace x))) (keyword (name x)) :else x) v]) m))))))
      nil (err r from "# is at the end of the file")
      ;; #inst "...", #uuid "..." and the readers of the app
      (do (step! r 1)
          (let [t (token! r)
                x (next! r (str "#" t) from)
                f (or (get *data-readers* (symbol t)) (get default-data-readers (symbol t)))]
            (when-not f (err r from (str "Nothing reads the tag #" t)))
            (try (f x) (catch Exception e (err r from (.getMessage e)))))))))

(defn read-form
  "The next form, or the mark for something that is left out."
  [^Reader r]
  (blanks! r)
  (let [from (here r)
        c (peek-at r 0)]
    (case c
      nil eof
      \( (do (step! r 1) (with-place r from (apply list (items! r \( \) from))))
      \[ (do (step! r 1) (with-place r from (items! r \[ \] from)))
      \{ (do (step! r 1) (with-place r from (map-of r from (items! r \{ \} from))))
      (\) \] \}) (err r from (str "This " c " closes nothing"))
      \" (clj-read r from (lisp-string r))
      \\ (do (step! r 2)
             (when (and (peek-at r 0) (letter? (peek-at r -1)))
               (loop [] (when (and (peek-at r 0) (not (ends-token? (peek-at r 0)))) (step! r 1) (recur))))
             (clj-read r from (subs (.s r) from (min (count (.s r)) (here r)))))
      \' (do (step! r 1) (with-place r from (list 'quote (next! r "'" from))))
      \@ (do (step! r 1) (with-place r from (list 'clojure.core/deref (next! r "@" from))))
      \^ (do (step! r 1)
             (let [m (next! r "^" from)
                   m (or (meta-of (if (instance? clojure.lang.IObj m) (with-meta m nil) m)) (err r from "Metadata is a keyword, a map or a type"))
                   x (next! r "^" from)]
               (when-not (instance? clojure.lang.IObj x) (err r from "Metadata can't be put on this"))
               (vary-meta x #(merge m %))))
      \` (let [o @(.opts r)]
           (step! r 1)
           (vswap! (.opts r) assoc :quoted true)
           (next! r "`" from)
           (vreset! (.opts r) o)
           (with-place r from (->Quasi (subs (.s r) from (here r)))))
      \~ (if (:quoted @(.opts r))
           (do (step! r (if (= \@ (peek-at r 1)) 2 1)) (next! r "~" from))
           (err r from "~ belongs inside `( )"))
      \# (dispatch! r)
      \< (if (let [d (peek-at r 1)] (and d (or (letter? d) (= d \>))))
           (read-markup r)
           (atom! r))
      (atom! r))))

;; ------------------------------------------------------------------------------------------------
;; Markup

(defn- braces!
  "The forms in { }."
  [^Reader r]
  (let [from (here r)]
    (step! r 1)
    (let [args (:args @(.opts r))
          forms (items! r \{ \} from)]
      args
      (with-place r from (->Exprs forms)))))

(defn- name! ^String [^Reader r]
  (let [from (here r)]
    (loop [] (let [c (peek-at r 0)] (when (and c (or (Character/isLetterOrDigit (char c)) (#{\- \_ \: \. \? \!} c))) (step! r 1) (recur))))
    (subs (.s r) from (here r))))

(defn- attr-text! [^Reader r]
  (let [q (peek-at r 0)
        from (here r)
        e (.indexOf ^String (.s r) (int (int (char q))) (int (inc from)))]
    (when (neg? e) (err r from "This attribute is never closed"))
    (go! r (inc e))
    (decode-entities (subs (.s r) (inc from) e))))

(defn- attrs! [^Reader r tag from]
  (loop [out []]
    (loop [] (when (and (peek-at r 0) (Character/isWhitespace (char (peek-at r 0)))) (step! r 1) (recur)))
    (let [i (here r)
          c (peek-at r 0)]
      (cond
        (nil? c) (err r from (str "<" tag "> is never closed: a > is missing"))
        (= c \>) (do (step! r 1) [out false])
        (= c \/) (if (= \> (peek-at r 1)) (do (step! r 2) [out true]) (err r i "A / in a tag belongs in front of its >"))
        (= c \{) (let [x (braces! r)
                       f (:forms x)]
                   (when-not (and (= 2 (count f)) (= '& (first f))) (err r i "In a tag, { } stands behind a name and =. All of a map is given with {& props}"))
                   (recur (conj out (with-place r i {:name :spread :value (with-place r i (->Exprs [(second f)]))}))))
        :else
        (let [n (name! r)]
          (when (= n "") (err r i (str "A tag can't have " c " here")))
          (if (= \= (peek-at r 0))
            (do (step! r 1)
                (let [v (case (peek-at r 0)
                          \{ (let [x (braces! r)] (when (empty? (:forms x)) (err r i (str n "={} has no value"))) x)
                          (\" \') (attr-text! r)
                          (err r (here r) (str "The value of " n " is written as \"text\" or {form}")))]
                  (recur (conj out (with-place r i {:name n :value v})))))
            (recur (conj out (with-place r i {:name n :value true})))))))))

(defn- kids! [^Reader r tag from]
  (let [out (ArrayList.)
        ^String s (.s r)]
    (loop []
      (let [i (here r)
            e (loop [k i] (if (or (>= k (count s)) (#{\< \{} (.charAt s k))) k (recur (inc k))))
            t (jsx-text (subs s i e))]
        (when-let [k (str/index-of (subs s i e) "}")]
          (err r (+ i k) "This } closes nothing: a } in text is written {\"}\"}"))
        (when (not= t "") (.add out (decode-entities t)))
        (go! r e)
        (cond
          (>= e (count s)) (err r from (if (= tag "") "<> is never closed: </> is missing" (str "<" tag "> is never closed: </" tag "> is missing")))
          (= \{ (peek-at r 0)) (let [x (braces! r)] (when (seq (:forms x)) (.add out x)) (recur))
          (.startsWith s "<!--" (int e)) (let [k (.indexOf s "-->" (int e))] (when (neg? k) (err r e "This comment is never closed")) (go! r (+ k 3)) (recur))
          (= \/ (peek-at r 1)) (do (step! r 2)
                                   (let [n (name! r)]
                                     (blanks! r)
                                     (when (not= \> (peek-at r 0)) (err r e (str "</" n " needs a >")))
                                     (when (not= n tag)
                                       (err r e (str "</" n "> stands where </" tag "> belongs: <" tag "> in line " (:line (pos-of r from)) " is still open")))
                                     (step! r 1)))
          (let [d (peek-at r 1)] (and d (or (letter? d) (= d \>)))) (do (.add out (read-markup r)) (recur))
          :else (err r e "A < in text is written {\"<\"}"))))
    (vec out)))

(defn read-markup [^Reader r]
  (let [from (here r)]
    (step! r 1)
    (let [tag (name! r)]
      (if (= tag "")
        (do (step! r 1) (with-place r from (->Markup nil [] (kids! r "" from))))
        (let [args (:args @(.opts r))
              [attrs closed] (attrs! r tag from)
              kids (if (or closed (void-tags tag)) [] (kids! r tag from))]
          args
          (with-place r from (->Markup tag attrs kids)))))))

;; ------------------------------------------------------------------------------------------------

(defn- aliases-of [form]
  (into {} (for [clause (rest form) :when (and (seq? clause) (#{:require :use} (first clause)))
                 spec (rest clause) :when (vector? spec)
                 :let [m (apply hash-map (if (even? (count (rest spec))) (rest spec) []))
                       a (or (:as m) (:as-alias m))]
                 :when a]
             [(str a) (str (first spec))])))

(defn read-all
  "All forms of a file. ns-name: the namespace that the file has when it names none."
  [^String source ns-name]
  (let [source (if (str/starts-with? source "\ufeff") (subs source 1) source)
        r (Reader. (text-of source) source (int-array 1) (volatile! {:ns ns-name :aliases {}}))
        out (ArrayList.)]
    (loop []
      (let [x (read-form r)]
        (cond
          (identical? x eof) nil
          (identical? x skipped) (recur)
          :else (do (when (and (seq? x) (= 'ns (first x)) (symbol? (second x)))
                      (vswap! (.opts r) assoc :ns (str (second x)) :aliases (aliases-of x)))
                    (.add out x)
                    (recur)))))
    (vec out)))

(defn walk
  "f on each child of a form; what comes back stands in its place, with the metadata of the form."
  [f x]
  (cond
    (markup? x) (with-meta (->Markup (:tag x) (mapv #(if (exprs? (:value %)) (assoc % :value (f (:value %))) %) (:attrs x)) (mapv #(if (string? %) % (f %)) (:kids x))) (meta x))
    (exprs? x) (with-meta (->Exprs (mapv f (:forms x))) (meta x))
    (quasi? x) x
    (record? x) x
    (instance? clojure.lang.IPersistentList x) (with-meta (apply list (map f x)) (meta x))
    (seq? x) (with-meta (doall (map f x)) (meta x))
    (map? x) (with-meta (into (if (sorted? x) (empty x) (if (<= (count x) 8) (array-map) (hash-map))) (map (fn [[k v]] [(f k) (f v)]) x)) (meta x))
    (vector? x) (with-meta (if (map-entry? x) [(f (key x)) (f (val x))] (mapv f x)) (meta x))
    (set? x) (with-meta (into (empty x) (map f x)) (meta x))
    :else x))

(defn some-form
  "The first true (pred form) in x and below."
  [pred x]
  (or (pred x)
      (cond
        (markup? x) (or (some #(when (exprs? (:value %)) (some-form pred (:value %))) (:attrs x)) (some #(when-not (string? %) (some-form pred %)) (:kids x)))
        (exprs? x) (some #(some-form pred %) (:forms x))
        (record? x) nil
        (map? x) (some (fn [[k v]] (or (some-form pred k) (some-form pred v))) x)
        (coll? x) (some #(some-form pred %) x))))

(defn plain
  "The form without this reader's own marks, as Clojure's compiler gets it."
  [x]
  (let [y (if (quasi? x) (binding [*read-eval* false] (read-string (:text x))) (walk plain x))]
    (if (and (instance? clojure.lang.IObj y) (::line (meta y)))
      (with-meta y (not-empty (dissoc (meta y) ::line ::col)))
      y)))
