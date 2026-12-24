// What the server draws and what the browser draws must be the same HTML. The whole part goes away and comes back:
// after two clicks every expression in it was worked out by the browser.
//   node tests/same.mjs [part of an expression]
import { app, check, done, open, same, serve } from './lib.mjs';

// The names are state: see STATE
const FORMS = String.raw`
n neg num two half big huge none on text bare kw c items words rows m byn ks nested
(+ n 1) (- n 100) (* n n) (/ n 2) (/ n 7) (/ 6 4) (/ 1 n) (+ 1/3 2/3) (* 1/2 n) (+ 1/2 0.5) (- 1/3) (/ 1.0 3) (/ num 2) (/ 7 2.0) (/ n 0.0) (/ n 0) (+) (*) (- n) (- num) (+ n num) (* two 3) (+ num 0.5) (- 5 5.0) (+ 0.1 0.2) (* 1.0 0)
(inc n) (dec n) (inc 0.5) (quot n 2) (quot neg 2) (rem neg 3) (mod neg 3) (mod 7 -3) (mod 5.5 2) (rem -5.5 2) (quot 7 0) (quot 7.5 2) (mod 7/2 1) (max n 9 3) (min n 2.5) (max 1 2.0) (abs neg) (abs -2.5)
(+ huge 1) (* huge 1000) (* huge huge) (- huge) (quot huge 10) (rem huge 7) (inc 9223372036854775807) (* 3037000500 3037000500) 9223372036854775807 (str huge) (= huge 9007199254740993) (< big huge) (* big big) 1e21 1e7 12345678.9 0.000001 1e-3 100.0 -0.0 (* -1 0.0) 1.5e300 (/ 1.0 0) (/ -1.0 0) (- (/ 0.0 0) 1)
(= 1 1.0) (== 1 1.0) (= 2.0 two) (= 1/2 0.5) (= 0.0 -0.0) (= "a" "a" "a") (= [1 2] '(1 2)) (= {:a 1} {:a 1}) (= #{1 2} #{2 1}) (= nil false) (= :a "a") (not= n 7) (< 1 2 3) (< 1 3 2) (<= 1 1 2) (> 3 2 2) (>= 3 2 2) (= [1 [2 3]] [1 [2 3]]) (= {1 2} {1 2.0})
(zero? 0) (zero? 0.0) (pos? n) (neg? n) (even? n) (odd? n) (even? big) (nil? none) (some? none) (true? on) (false? on) (string? text) (number? n) (integer? 2.0) (int? n) (float? num) (double? n) (ratio? 1/2) (rational? 1/2) (keyword? kw) (symbol? 'a) (map? m) (vector? items) (list? '(1)) (seq? (rest items)) (set? ks) (coll? m) (sequential? items) (sequential? m) (char? c) (fn? inc) (ifn? :a) (fn? :a) (boolean? on) (boolean none) (boolean 0) (pos-int? n) (nat-int? 0) (neg-int? neg) (empty? items) (empty? "") (empty? nil) (associative? m) (counted? items) (simple-keyword? kw) (qualified-keyword? ::x) (ident? kw) (not none) (not 0) (any? nil) (identical? kw kw) (compare 1 2) (compare "a" "c") (compare :b :a) (compare [1 2] [1 3]) (compare nil 1) (compare 1.5 1) (NaN? 1.0) (infinite? 1.0)
(str n) (str num) (str two) (str none) (str kw) (str c) (str n " and " text) (str 1/3) (str items) (str m) (str ks) (str "a" nil :b 'c 1.0) (str true) (str [nil "a" \b :c 1.0 1/2]) (str {:a "x"}) (str '(1 "two")) (str) (str #"a+") (str (list)) (str [:a [:b {:c "d"}]]) (str (map inc items)) (str (range 3)) (str (vec (map inc items)))
(pr-str text) (pr-str "a\"b\\c\n\t") (pr-str \a \space \newline) (pr-str (map inc items)) (print-str ["a" \b]) (pr-str nil) (pr-str :a/b 'x/y) (pr-str) (pr-str "é☃") (pr-str ##Inf ##NaN) (pr-str (random-uuid-fixed))
(name kw) (name 'a/b) (name "x") (namespace :a/b) (namespace kw) (keyword "x") (keyword "a" "b") (symbol "x") (keyword 'q) (name nil) (keyword nil)
(subs text 4) (subs text 0 3) (subs text 100) (count text) (first text) (last text) (nth text 2) (nth text 99) (nth text 99 \z) (get text 1) (get text 99) (seq "abc") (reverse "abc") (apply str (reverse text)) (vec "ab") (map str "ab") (apply str (map #(str % "-") "abc"))
(format "%d of %s" n text) (format "%.2f" num) (format "%.2f" 0.125) (format "%.1f" 0.25) (format "%.0f" 2.5) (format "%5d|" n) (format "%-5d|" n) (format "%05d" n) (format "%,d" big) (format "%,.2f" 1234567.891) (format "%s %s" kw items) (format "%x" 255) (format "%%") (format "%5.1f|" num) (format "%s" nil) (format "%d" num) (format "%b" nil) (format "%2$s %1$s" "a" "b") (format "%.2f" 1.005) (format "%.3f" 1e10) (format "%+d" n) (format "%S" text) (format "%.2f" 0.0) (format "%.2f" -0.001) (format "%s" 1.0) (format "%c" c) (format "%d" 1 2) (format "%d")
(int 2.7) (int -2.7) (int \a) (long 2.9) (double n) (char 97) (long 1/3) (double 1/3) (int 99999999999) (http/encode "a b/c?d=e&f~g*h!i'(j)+%ñ€") (http/encode "😀") (http/encode n) (http/encode nil) (http/encode :k) (parse-long "12") (parse-long "x") (parse-long "1.5") (parse-long "") (parse-long "+7") (parse-long "-7") (parse-long " 7") (parse-long "99999999999999999999") (parse-double "2.5") (parse-double "2") (parse-double "1e3") (parse-double "x") (parse-double "") (parse-double ".5") (parse-double " 1 ") (parse-boolean "true") (parse-boolean "yes") (Long/parseLong "12") (Long/parseLong "x") (Integer/parseInt "7") (Double/parseDouble "1.5") (Double/parseDouble "x") (parse-uuid "x") (str (parse-uuid "B6883C0A-0342-4007-9966-BC2DFA6B109E"))
(bit-and 12 10) (bit-or 12 10) (bit-xor 12 10) (bit-not 5) (bit-shift-left 1 10) (bit-shift-right -8 1) (bit-test 5 2) (bit-shift-left 1 63) (bit-and big 255)
(Math/abs neg) (Math/max 1 2) (Math/floor 2.5) (Math/ceil 2.1) (Math/round 2.5) (Math/round -2.5) (Math/round 1e30) (Math/sqrt 16) (Math/signum -2.0) (Math/floor neg) (Math/pow 2 10) (clojure.math/round 2.4) (clojure.math/floor 2.5) (clojure.math/sqrt 2) (Math/round 0.49999999999999994)
(first items) (first nil) (first []) (second items) (last items) (rest items) (rest nil) (next items) (next [1]) (rest [1]) (ffirst nested) (nnext items) (nth items 1) (nth items 9) (nth items 9 :no) (nth nil 1) (nthrest items 1) (nthnext items 5) (cons 0 items) (cons 1 nil) (conj items 4) (conj '(1) 0) (conj nil 1) (conj ks :z) (conj m [:q 1]) (conj m {:r 2}) (conj m nil) (conj items 4 5) (conj m [1 2 3]) (seq items) (seq []) (seq m) (empty items) (empty m) (into [] '(1 2)) (into '() [1 2 3]) (into {} [[:a 1] [:b 2]]) (into #{} items) (into m {:z 1}) (into nil [1 2]) (count items) (count m) (count nil) (count ks) (count (map inc items)) (count 5)
(get m :a) (get m :zz) (get m :zz 5) (get items 0) (get items 9) (get items 9 :x) (get nil :a) (get ks :x) (:a m) (:zz m 3) (m :a) (items 0) (items 9) (ks :x) ('a {'a 1}) (:a nil) (:a 5) (:a "x") (get-in nested [0 1]) (get-in {:a {:b 1}} [:a :b]) (get-in {:a {:b 1}} [:a :c] 9) (get-in {:a nil} [:a :b] 9) (none 1) (5 1)
(assoc m :b 2) (assoc m :a 9 :c 3) (assoc nil :a 1) (assoc items 0 :x) (assoc items 3 :x) (assoc items 9 :x) (assoc-in {} [:a :b] 1) (assoc-in [[1]] [0 0] 2) (update m :a inc) (update m :a + 1 2) (update m :zz (fnil inc 0)) (update-in {:a {:b 1}} [:a :b] inc) (dissoc m :a) (dissoc m :zz) (dissoc nil :a) (disj ks :x) (disj ks :q) (contains? m :a) (contains? items 0) (contains? items 3) (contains? ks :x) (contains? '(1) 1) (contains? "abc" 1) (find m :a) (find m :zz) (find items 0) (select-keys m [:a :q]) (select-keys rows [0]) (keys m) (vals m) (keys {}) (keys nil) (vals nil) (key (first m)) (val (first m)) (merge m {:a 5}) (merge nil {:a 1}) (merge) (merge nil nil) (merge {:a 1} nil) (merge-with + {:a 1 :b 2} {:a 3}) (zipmap [:a :b :c] items) (zipmap [:a] items) (hash-map :a 1) (array-map :z 1 :a 2) (hash-set 1 2) (set items) (set nil) (vec '(1 2)) (vec nil) (vector 1 2) (list 1 2) (list* 1 2 [3 4]) (list) (update-vals m inc) (update-keys m name)
(peek items) (pop items) (peek '(1 2)) (pop '(1 2)) (peek []) (pop []) (subvec items 1) (subvec items 0 2) (subvec items 5) (reverse items) (rseq items) (reverse nil)
{:a 1 :b 2 :c 3 :d 4 :e 5 :f 6 :g 7 :h 8} {:a 1 :b 2 :c 3 :d 4 :e 5 :f 6 :g 7 :h 8 :i 9 :j 10} (zipmap (range 20) (range 20)) (set (range 40)) (zipmap (map keyword words) words) (set words) (set (map #(* 1000 %) (range 12))) (set [nil :a "a" 1 2.5 1/2 \a 'a [1] {:a 1} #{1} true false]) (frequencies text) (assoc (zipmap (range 8) (range 8)) 8 8) (into {} (map (fn [i] [i i]) (range 9))) (group-by even? (range 10)) (set (map str (range 30))) (dissoc (zipmap (range 9) (range 9)) 8) (hash-map 3 1 2 1 1 1) (into #{} (map #(/ % 3) (range 10))) (set (map double (range 5))) (set [-1 -2 -3 huge big])
(map inc items) (map + items items) (map vector items words) (map (fn [[k v]] v) m) (mapv inc items) (mapv + items [1 1]) (map-indexed vector items) (mapcat (fn [x] [x x]) items) (filter odd? items) (filterv odd? items) (remove odd? items) (keep #(when (odd? %) (* % 2)) items) (keep-indexed (fn [i x] (when (pos? i) x)) items) (reduce + items) (reduce + 10 items) (reduce + []) (reduce max items) (reduce (fn [a x] (if (> x 1) (reduced a) (+ a x))) 0 items) (reduce-kv (fn [a k v] (+ a v)) 0 m) (reductions + items) (reductions + 1 items) (map :name rows) (map m [:a :b]) (map ks [:x :q]) (filter ks [:x :q :y]) (map #(* 2 %) nil)
(take 2 items) (take 0 items) (take 9 items) (take 3 (iterate inc 1)) (take 3 (repeat :a)) (repeat 3 :a) (take 4 (cycle [1 2])) (take 3 (range)) (take-while #(< % 3) items) (take-last 2 items) (take-nth 2 items) (drop 1 items) (drop 9 items) (drop-while #(< % 3) items) (drop-last items) (drop-last 2 items) (butlast items) (butlast [1]) (split-at 1 items) (split-with #(< % 3) items) (partition 2 (range 7)) (partition 2 1 items) (partition 3 3 [:pad] (range 7)) (partition-all 2 (range 5)) (partition 2 3 (range 9)) (partition-by odd? [1 3 2 4 5]) (group-by :name rows) (group-by odd? items) (frequencies [1 1 2]) (distinct [1 2 1 3]) (dedupe [1 1 2 1]) (interleave [1 2] [:a :b]) (interpose 0 items) (concat items [4] nil) (flatten [1 [2 [3]] '(4)]) (range 5) (range 1 5) (range 0 1 0.25) (range 5 0 -2) (range 0) (repeatedly 2 (constantly 1))
(sort [3 1 2]) (sort > [3 1 2]) (sort words) (sort-by count words) (sort-by :name rows) (sort-by :price > rows) (sort-by (juxt count identity) words) (sort-by second m) (sort [[2 1] [1 5]]) (sort [1 :a]) (sort nil) (sort-by - items) (sort compare ["b" "A" "a"]) (sort [:b :a :c/d]) (sort [2.5 1 1/2])
(some odd? items) (some #{2} items) (some #{9} items) (every? pos? items) (not-every? odd? items) (not-any? zero? items) (every? odd? []) (apply + items) (apply + 1 2 items) (apply max items) (apply str ["a" 1 nil]) ((partial + 1) 2) ((comp inc inc) 1) ((comp) 1) ((complement odd?) 1) ((constantly 5) 1 2) (identity 1) ((juxt inc dec) 1) ((fnil + 0) nil 2) ((every-pred odd? pos?) 1 3) ((some-fn even? neg?) 1 -1) (max-key count "a" "bbb" "cc") (min-key count "a" "bbb") (apply max-key val m) (tree-seq vector? seq [1 [2 [3]]]) (distinct? 1 2 1) (replace {1 :one} items) (not-empty []) (not-empty [1]) (doall (map inc items)) (run! inc items)
(let [[a b & more] items] [a b more]) (let [{:keys [a zz] :or {zz 5} :as all} m] [a zz all]) (let [{x :a} m] x) (let [[a [b]] [1 [2]]] [a b]) (let [[a :as v] items] [a v]) (let [{:strs [a]} {"a" 1}] a) (let [[x y] nil] [x y]) (let [{:a/keys [b]} {:a/b 1}] b) (let [[k v] (first m)] [k v]) (let [{[a b] :p} {:p [1 2]}] [a b]) (let [x 1 x (inc x)] x)
((fn [a & more] [a more]) 1 2 3) ((fn [a & more] more) 1) (#(+ %1 %2) 1 2) (#(vector % %&) 1 2 3) ((fn ([a] :one) ([a b] :two)) 1 2) ((fn [a & {:keys [b]}] b) 1 :b 2) ((fn [x] x)) ((fn [{:keys [a]}] a) m) ((fn f [x] (if (> x 100) x (f (* x 2)))) 3)
(for [x items] (* x x)) (for [x items y [:a :b]] [x y]) (for [x items :when (odd? x)] x) (for [x items :let [y (* x 2)] :when (> y 2)] y) (for [x items :while (< x 3)] x) (for [[k v] m] [v k]) (for [{:keys [name]} rows] name)
(loop [i 0 acc []] (if (< i 3) (recur (inc i) (conj acc i)) acc)) (loop [[x & xs] items t 0] (if x (recur xs (+ t x)) t)) (loop [i n fs []] (if (pos? i) (recur (dec i) (conj fs #(* i 2))) (mapv #(%) fs))) (let [a (atom 0)] (doseq [x items y [1 2]] (swap! a + (* x y))) @a) (let [a (atom 0)] (dotimes [i 4] (swap! a + i)) @a) (let [a (atom 5)] (while (pos? @a) (swap! a dec)) @a) (let [a (atom {})] (swap! a assoc :x 1) (reset! a [@a]) @a)
(if none 1 2) (if 0 1 2) (if "" 1 2) (when none 1) (when on 1 2) (when-not on 1) (if-not on 1 2) (if-let [x (:a m)] x :no) (if-let [x (:zz m)] x :no) (when-let [x (:a m)] (inc x)) (if-some [x false] 1 2) (when-some [x nil] 1) (cond (= n 1) :one (= n 7) :seven :else :more) (cond false 1) (condp = n 1 :one 7 :seven :more) (condp = n 1 :one) (case n 1 :one 7 :seven :more) (case n (1 7) :both :more) (case text "a" 1 :no) (case kw :a 1 :x 2) (case n 1 1) (case [1 2] [1 2] :v) (case 'a a 1 b 2) (cond-> n on inc none dec) (cond->> items on (map inc)) (and 1 2) (and 1 nil 2) (and) (or nil 2) (or nil false) (or) (and on (> n 3)) (as-> n x (+ x 1) (* x 2)) (some-> m :a inc) (some-> m :zz inc) (some->> items (map inc) first) (-> m (assoc :b 2) :b) (->> items (filter odd?) (map inc)) (doto 5 inc) (do 1 2) (letfn [(ev? [x] (if (zero? x) true (od? (dec x)))) (od? [x] (if (zero? x) false (ev? (dec x))))] (ev? n)) (let [f (fn [x] (* x 2))] (map f items)) (comment 1) (when-first [x items] x)
(try (/ 1 0) (catch ArithmeticException e :zero)) (try (/ 1 0) (catch Exception e (ex-message e))) (try (throw (ex-info "no" {:a 1})) (catch Exception e (ex-data e))) (try (throw (ex-info "no" {})) (catch clojure.lang.ExceptionInfo e (.getMessage e))) (try 1 (finally 2)) (try (nth items 9) (catch IndexOutOfBoundsException e :none)) (try (try (/ 1 0) (catch NumberFormatException e 1)) (catch ArithmeticException e 2)) (try (Long/parseLong "x") (catch NumberFormatException e (ex-message e))) (try (inc nil) (catch NullPointerException e :npe)) (try (inc "a") (catch ClassCastException e :cce)) (try ((fn [a] a)) (catch clojure.lang.ArityException e :arity)) (try (throw (IllegalArgumentException. "bad")) (catch IllegalArgumentException e (ex-message e))) (try (assert (= 1 2)) (catch Throwable e :assert))
(str/upper-case text) (str/lower-case text) (str/capitalize "hELLO") (str/capitalize "") (str/trim "  a ") (str/triml " a ") (str/trimr " a ") (str/trim-newline "a\n") (str/blank? " ") (str/blank? nil) (str/blank? "\u00a0") (str/join items) (str/join ", " items) (str/join ", " [1.0 nil :a "b"]) (str/join \- words) (str/split "a,b,,c,," #",") (str/split "a b  c" #"\s+") (str/split "abc" #"") (str/split "a,b,c" #"," 2) (str/split "" #",") (str/split ",a" #",") (str/split-lines "a\nb\r\nc") (str/replace "a.b.c" "." "-") (str/replace "aab" #"a+" "x") (str/replace "ab" #"(a)(b)" "$2$1") (str/replace "abc" #"[ac]" #(str/upper-case %)) (str/replace "a-b" #"(\w)-(\w)" (fn [[_ a b]] (str b a))) (str/replace "a" "a" "$1") (str/replace "abc" \b \x) (str/replace-first "aa" "a" "b") (str/replace-first "aa" #"a" "b") (str/includes? text "cup") (str/starts-with? text "Tea") (str/ends-with? text "x") (str/index-of text "cup") (str/index-of text "zz") (str/last-index-of "abab" "a") (str/reverse "abc") (str/escape "a<b" {\< "&lt;"}) (str/index-of "abab" "a" 1)
(re-find #"\d+" "ab12cd34") (re-find #"(\w)(\d)" "a1") (re-find #"x" "a") (re-matches #"\d+" "12") (re-matches #"\d+" "12a") (re-matches #"(\d+)-(\d+)?" "12-") (re-seq #"\d+" "1 22 333") (re-seq #"(\w)(\d)" "a1 b2") (re-seq #"x" "a") (boolean (re-matches #"[^@\s]+@[^@\s]+\.[a-z]{2,}" "ada@example.com")) (re-find #"(?i)TEA" text) (re-find (re-pattern "c.p") text) (re-find #"a$" "ba\n") (re-seq #"\p{L}+" "é a") (re-find #"\s" " ") (re-find #"[\s,]+" "a, b") (re-find #"^\w+" "one two")
(.toUpperCase text) (.length text) (.trim " a ") (.contains text "cup") (.startsWith text "Tea") (.indexOf text "c") (.charAt text 0) (.substring text 1 3) (Character/isDigit \7) (Character/isLetter \7) (Character/isUpperCase \A)
(sorted-map 3 :c 1 :a) (into (sorted-map) m) (assoc (sorted-map :b 1) :a 2) (into (sorted-set) [3 1 2]) (conj (sorted-set 3 1) 2) (disj (sorted-set 3 1) 3) (dissoc (sorted-map 2 1 1 1) 2) (into (sorted-map) (zipmap (range 20) (range 20))) (keys (sorted-map :z 1 :b 2 :c 3)) (first (sorted-set 5 4)) (seq (sorted-set)) (empty (sorted-set 1)) (conj (empty (sorted-set 1)) 9 2) (sorted? (sorted-map)) (sorted? {}) (= (sorted-map :a 1) {:a 1}) (= (sorted-set 1 2) #{2 1}) (merge (sorted-map :z 1) {:a 2}) (clojure.set/union (sorted-set 3 2) #{1}) (clojure.set/union #{1} (sorted-set 9 5 7)) (update-vals (sorted-map :b 1 :a 2) inc) (reduce-kv (fn [a k v] (conj a k)) [] (sorted-map 2 1 1 1)) (map inc (sorted-set 3 1)) (into {} (sorted-map 2 1 1 1)) (str (sorted-map "b" 1 "a" 2)) (sort (sorted-set 2 1)) (group-by odd? (sorted-set 3 1 2)) (clojure.set/union #{1} #{2}) (clojure.set/intersection #{1 2} #{2 3}) (clojure.set/difference #{1 2} #{2}) (clojure.set/subset? #{1} #{1 2}) (clojure.set/superset? #{1 2} #{1}) (clojure.set/rename-keys {:a 1} {:a :b}) (clojure.set/map-invert {:a 1}) (clojure.set/select odd? #{1 2 3}) (clojure.set/index #{{:a 1 :b 2}} [:a])
(total rows) (twice n) (twice "x") LIMIT (greet "Ada") (greet) (map twice items) server (str server n) (:deep server-map) (get server-map :deep) (count server-map) (+ (:deep server-map) n) (str (:deep server-map) n)
'(a b) '[a :b "c"] 'x '() [] {} #{} [n [n]] {:n n} #{n} {n 1} #{(+ n 1) 1} [none] '(1 . 2) #uuid "b6883c0a-0342-4007-9966-bc2dfa6b109e" (= #uuid "b6883c0a-0342-4007-9966-bc2dfa6b109e" (parse-uuid "b6883c0a-0342-4007-9966-bc2dfa6b109e"))
(map (fn [x] (if (= x 2) nil x)) items) (hash-map) (assoc {} nil 1) (get {nil 1} nil) (get {1 :a} 1.0) (get {1.0 :a} 1.0) (contains? #{nil} nil) (get #{nil} nil :no) (conj #{} [1 2] '(1 2)) (= '() []) (= nil '()) (first {:a 1}) (nth [1 2] 1.7) (vector? (first m)) (map-entry? (first m)) (apply hash-map [:a 1]) (first (seq #{5})) (pr-str bare) (double 0.1) (Math/pow 2 0.5) (Math/pow 2 -1) (reduce conj () items) (map list items) (mapv (partial apply +) (partition 2 (range 6))) (str (first m)) (take 2 (map inc (range))) (letfn [(f [x] (* x 2))] (f 2)) (max 1 "a") (< "a" 1) (sort-by :zz rows) (iterate-first inc)
`;
const MARKUP = String.raw`
<p>{n}{" "}{text}</p> <p title={text} class={(if (= n 7) "on" "off")}>x</p> <p hidden={(= n 7)}>x</p> <p hidden={(= n 8)}>x</p> <input type="text" value={text} disabled={(> n 100)} required /> <input type="checkbox" checked={(= n 7)} /> <a href={url}>bad</a> <img src={url} alt="" /> <a href={dataurl}>d</a>
<p style={{:color "red" :fontSize (str n "px")}}>w</p> <p style={(str "width:" n "px")}>w</p> <p style={{:color nil :width "1px"}}>w</p> <p title={(when (= n 8) "x")}>w</p> <p title={kw}>w</p> <p class={kw}>w</p> <p class={["a" (when on "b") nil :c]}>w</p> <p class={{"on" on "off" (not on)}}>w</p> <p class={{:on on :off false}}>w</p> <p class={[]}>w</p> <p class={["a" {:b on}]}>w</p> <p data-n={n} aria-hidden={on}>d</p> <p tabindex={0} lang="en">z</p> <p title={two}>x</p> <p title={1/2}>x</p>
<ul>{(for [x items] <li key={x} class={(str "n" x)}>{x}{(when (= x 1) <b>first</b>)}</li>)}</ul> <table><tbody>{(for [r rows] <tr key={(:id r)}><td>{(:id r)}</td><td>{(:name r)}</td><td>{(:price r)}</td></tr>)}</tbody></table> <p>{(if on <b>a</b> <i>b</i>)}</p> <p>a{nil}b{""}c{false}{true}</p> <p>&amp; &lt; &copy; “x” it's // fine</p> <><b>1</b><i>2</i></>
<select value={pick}><option value="a">A</option><option value="b">B</option></select> <textarea value={text}></textarea> <textarea>{text}</textarea> <p>{server}</p> <Tag n={n} label={text}><i>in</i></Tag> <Tag n={3} label="static" /> <Tag n={n} /> <p>{(when (> n 5) <span>{(for [x items] <b>{(+ x n)}</b>)}</span>)}</p> <svg viewBox="0 0 10 10"><circle cx={n} cy="5" r="2" /></svg> <p>{items}</p> <p>{[<b>1</b> <i>2</i>]}</p> <br /> <details open={on}><summary>s</summary>t</details> <p>{(case n 7 <b>seven</b> <i>other</i>)}</p> <p>{num}</p> <p>{two}</p> <p>{1/2}</p> <p>{kw}</p> <p>{c}</p> <p>{none}</p> <p>{(some-> none (str "x"))}</p> <p>{(for [[k v] m] <b title={(name k)}>{v}</b>)}</p> <div html={(raw-html "<b>raw</b>")}></div> <p>{(raw-html "<b>raw</b>")}</p> <p>{(if on "text" <b>node</b>)}</p> <p>{(let [x (* n 2)] <b>{x}</b>)}</p> <p>{(badge n)}</p> <p>{(let [i <i>{n}</i>] [i i " " i])}</p> <p>{(let [i <Tag n={n} />] <b>{i}{i}</b>)}</p> <Outer n={n}><b>{n}</b></Outer> <p>{(map (fn [x] <b>{x}</b>) items)}</p> <p>{(list 1 "a" nil <b>x</b>)}</p> <p>{(str kw)}</p> <p>{(interpose ", " words)}</p> <p>{#{n}}</p> <p>{(map inc items)}</p> <Tag n={n} label={nil} /> <Tag n={n} label={<b>{n}</b>} /> <p>{(cond (= n 1) <i>1</i> (= n 7) <b>7</b>)}</p> <p>{(or none <b>x</b>)}</p> <p>{(if-let [x none] <b>{x}</b> "nothing")}</p>
`;

/** Whole functions: the parameter is x; then what it is called with */
const BODIES = [
  ['(if (< x 0) nil (* x 2))', ['-1', '3']],
  ['(loop [i 0 out ""] (if (= i x) out (recur (inc i) (str out i))))', ['0', '5']],
  ['(loop [i x] (cond (> i 100) i (even? i) (recur (* i 3)) :else (recur (inc i))))', ['1', '8']],
  ['(let [a (atom [])] (doseq [i (range x) :when (odd? i)] (swap! a conj i)) (deref a))', ['0', '6']],
  ['(try (Long/parseLong x) (catch NumberFormatException e -1) (finally nil))', ['"4"', '"x"']],
  ['(if (zero? x) 1 (* x (f (dec x))))', ['0', '5', '20', '21']],
  ['(when-let [y (seq x)] (reduce + y))', ['[]', '[1 2]', 'nil']],
  ['(cond (nil? x) :nil (string? x) (count x) (vector? x) (mapv f x) :else [x])', ['nil', '"abc"', '[1 "ab" nil]']],
  ['(let [a (if (> x 1) :many) b (when (= x 1) :one)] (or a b :none))', ['0', '1', '2']],
  ['(let [t (atom 0)] (let [r (and (> x 1) (do (swap! t inc) nil) (do (swap! t + 10) 1))] [r @t]))', ['1', '2']],
  ['(case x (1 2) (let [y (* x 2)] (case y 2 :two :four)) nil :nil "a" :a :other)', ['1', '2', 'nil', '"a"', '3']],
  ['(loop [a x b 1] (if (zero? a) b (let [c (* a b)] (recur (dec a) c))))', ['0', '6']],
  ['(let [[a b :as all] x {:keys [p q] :or {q 2}} (last x)] [a b p q (count all)])', ['[1 2 {:p 1}]', '[{:q nil}]']],
  ['(letfn [(g [a b] (if (= b 0) a (recur b (mod a b))))] (g x 12))', ['18', '7']],
  ['(->> (range 1 (inc x)) (filter #(zero? (mod x %))) (map (fn [d] [d (quot x d)])) (into {}))', ['12', '30']],
  ['(try (if (= x 1) (throw (ex-info "one" {:x x})) (/ 6 x)) (catch clojure.lang.ExceptionInfo e (:x (ex-data e))) (catch ArithmeticException e (ex-message e)))', ['1', '0', '2']],
];

/** Forms that stand one after the other, as the reader cuts them */
function forms(text) {
  const out = [];
  let i = 0;
  const skip = () => { while (i < text.length && /[\s,]/.test(text[i])) i++; };
  const one = () => {
    skip();
    const c = text[i];
    if (c === '"') { i++; while (text[i] !== '"') i += text[i] === '\\' ? 2 : 1; i++; return; }
    if (c === '\\') { i += 2; while (/[a-z]/.test(text[i] || '') && /[a-z]/.test(text[i - 1])) i++; return; }
    if (c === '#' && /[{("_]/.test(text[i + 1])) { i++; one(); return; }
    if (c === '#' && text.startsWith('##', i)) { i += 2; one(); return; }
    if (c === '#') { i++; one(); one(); return; }
    if (c === "'" || c === '@') { i++; one(); return; }
    const close = { '(': ')', '[': ']', '{': '}' }[c];
    if (close) { i++; for (skip(); text[i] !== close; skip()) one(); i++; return; }
    while (i < text.length && !/[\s,()[\]{}"]/.test(text[i])) i++;
  };
  for (skip(); i < text.length; skip()) { const from = i; one(); out.push(text.slice(from, i)); }
  return out;
}
/** Elements side by side */
function elements(text) {
  const out = [];
  let i = 0, depth = 0, from = 0;
  const braces = () => { let d = 0; do { if (text[i] === '"') { i++; while (text[i] !== '"') i += text[i] === '\\' ? 2 : 1; } else if (text[i] === '{') d++; else if (text[i] === '}') d--; i++; } while (d); };
  while (i < text.length) {
    if (!depth && /\s/.test(text[i])) { i++; from = i; continue; }
    if (text[i] === '{') { braces(); continue; }
    if (text[i] !== '<') { i++; continue; }
    const close = text[i + 1] === '/';
    i++;
    while (text[i] !== '>') { if (text[i] === '{') braces(); else if (text[i] === '"') { i = text.indexOf('"', i + 1) + 1; } else i++; }
    const self = text[i - 1] === '/' && !close;
    i++;
    if (close) depth--; else if (!self) depth++;
    if (!depth) { out.push(text.slice(from, i)); from = i; }
  }
  return out;
}

const only = process.argv[2];
const OUT = new Set(['(pr-str (random-uuid-fixed))', '(iterate-first inc)']); // (there only to be left out: names that aren't Clojure's)
const texts = forms(FORMS).filter(e => !OUT.has(e) && (!only || e.includes(only)));
const marks = elements(MARKUP).filter(e => !only || e.includes(only));
const bodies = BODIES.flatMap(([body, args]) => args.map(a => `((fn f [x] ${body}) ${a})`)).filter(e => !only || e.includes(only));
const all = [...texts, ...bodies].map(e => ({ e, code: `<li>{(try (pr-str ${e}) (catch Exception e (str "! " (.getSimpleName (class e)))))}</li>` }));
const STATE = `n (state 7) neg (state -7) num (state 2.5) two (state 2.0) half (state 1/2) big (state 123456789012) huge (state 9007199254740993) none (state nil) text (state "Tea & <b>cup</b>") bare (state "") kw (state :x) c (state \\c)
        items (state [1 2 3]) words (state ["pear" "fig" "apple" "kiwi"]) rows (state [{:id 1 :name "a" :price 2.5} {:id 2 :name "b" :price 1.0}]) m (state {:a 1}) byn (state {2 "b" 1 "a"}) ks (state #{:x :y}) nested (state [[1 2] [3]]) url (state "javascript:alert(1)") dataurl (state "data:text/html,x") pick (state "b")`;
const PRE = `(def LIMIT 40)
(def server-map {:deep 5 :other "x"})
(defn ^:shared twice [x] (if (number? x) (* 2 x) (str x x)))
(defn ^:shared total [rows] (reduce + (map :price rows)))
(defn ^:shared greet ([] (greet "you")) ([who] (str "Hello " who)))
(defn ^:shared badge [n] <b class={(str "b" n)}>{n}</b>)
(defcomponent Tag [{:keys [n label children] :or {label "none"}}] <span title={(str "t" n)}>{label}:{n}{children}</span>)
(defcomponent Outer [n children] <div><Tag n={(inc n)} label="deep" />{children}</div>)
`;
const files = {}, pages = [];
const PART = 70;
const list = [...all, ...marks.map(e => ({ e, code: `<li>${e}</li>` }))];
for (let i = 0; i < list.length; i += PART) {
  const part = list.slice(i, i + PART), k = pages.length;
  pages.push(part);
  // (.getSimpleName of a class isn't the browser's: the error's kind comes from catch clauses)
  const kinds = ['ArithmeticException', 'NumberFormatException', 'IllegalArgumentException', 'NullPointerException', 'ClassCastException', 'IndexOutOfBoundsException', 'IllegalStateException', 'UnsupportedOperationException'];
  const code = part.map(p => p.code.replace('(catch Exception e (str "! " (.getSimpleName (class e))))', kinds.map(x => `(catch ${x} e "! ${x}")`).join(' '))).join('\n      ');
  files[`ui/pages/p${k}.lynclj`] = `(ns ui.pages.p${k} (:require [ui.lib :refer [LIMIT server-map twice total greet badge]] [clojure.set] [clojure.math]))
(defcomponent ^{:page "/p${k}"} Page${k} []
  (let [on (state true) there (state true) server (str "from " "server") server-map ui.lib/server-map ${STATE}]
    <main><button id="t" on-click={(set! there (not there))}>t</button>{(when there <ul>
      ${code}
    </ul>)}</main>))
`;
}
files['ui/lib.lynclj'] = `(ns ui.lib)\n${PRE}`;
// The same once more in ^:shared functions: there nothing is worked out ahead by the server, not even what is constant
const NAMES = STATE.trim().split(/\s*\(state (?:[^()\\]|\\.|\((?:[^()])*\))*\)\s*/).filter(Boolean);
const kinds = ['ArithmeticException', 'NumberFormatException', 'IllegalArgumentException', 'NullPointerException', 'ClassCastException', 'IndexOutOfBoundsException', 'IllegalStateException', 'UnsupportedOperationException'];
const both = [...texts, ...bodies].filter(e => !/server/.test(e)), SMALL = 30;
for (let i = 0; i < both.length; i += SMALL) {
  const part = both.slice(i, i + SMALL), k = pages.length;
  pages.push(part.map(e => ({ e: `^:shared ${e}` })));
  files[`ui/pages/p${k}.lynclj`] = `(ns ui.pages.p${k} (:require [ui.lib :refer [LIMIT twice total greet badge]] [clojure.set] [clojure.math]))
(defn ^:shared all-of [{:keys [on ${NAMES.join(' ')}]}]
  [${part.map(e => `(try (pr-str ${e}) ${kinds.map(x => `(catch ${x} e "! ${x}")`).join(' ')})`).join('\n   ')}])
(defcomponent ^{:page "/p${k}"} Page${k} []
  (let [on (state true) there (state true) ${STATE}]
    <main><button id="t" on-click={(set! there (not there))}>t</button>{(when there <ul>{(for [x (all-of {${['on', ...NAMES].map(x => `:${x} ${x}`).join(' ')}})] <li>{x}</li>)}</ul>)}</main>))
`;
}
const s = await serve(app('same', files), { command: 'dev' });
let n = 0;
for (const [k, part] of pages.entries()) {
  const p = await open(s, `/p${k}`);
  if (p.status !== 200) { check(false, `page ${k}`, p.document.body.textContent.replace(/\s+/g, ' ').slice(0, 600)); break; }
  // (a list in the list: only the outer one's items)
  const of = () => [...p.find('ul').children].map(li => p.bare(li));
  const server = of();
  await p.click('#t');
  check(!p.find('ul'), `the list of page ${k} goes`, p.errors);
  await p.click('#t');
  if (!p.find('ul')) { check(false, `the list of page ${k} comes back`, p.errors); p.close(); continue; }
  const browser = of();
  same(browser.length, part.length, `all of page ${k} is there`);
  if (process.env.SHOW) part.forEach((x, i) => console.log(x.e, ' ==> ', browser[i]));
  part.forEach((x, i) => { n++; same(browser[i], server[i], `${x.e}`); });
  same(p.errors, [], `no errors on page ${k}`);
  p.close();
}
console.log(`  ${n} expressions on both sides`);
await s.stop();
done('same');
