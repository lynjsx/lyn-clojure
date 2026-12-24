(ns lyn.db
  "The app's database: what lyn.json's \"database\" names, or what app/setup.clj connects. Rows are maps with keywords.
  Values go in the places of the question marks and are never part of the SQL. In .lynclj files it is there as `db`."
  (:refer-clojure :exclude [find count update])
  (:require [clojure.string :as str])
  (:import (dev.lyn.clojure Host Wire)
           (dev.lyn.db LynDb LynDb$Conn LynDb$Query LynDb$Schema LynDb$Schema$Table LynDb$Schema$Column)
           (java.util LinkedHashMap Map)))

(set! *warn-on-reflection* true)

(defn connection "The connection that the other functions use." ^LynDb$Conn []
  (or (.get Host/CONNECTION)
      (try (LynDb/connection)
           (catch IllegalStateException e
             (throw (if (str/starts-with? (str (ex-message e)) "No LynDb") (IllegalStateException. "The app has no database. Name one in lyn.json: \"database\": \"database/app.sqlite\"") e))))))

(defn- in-value [v]
  (cond (or (keyword? v) (symbol? v)) (str (symbol v)) (ratio? v) (double v) (instance? clojure.lang.BigInt v) (biginteger v)
        (or (coll? v) (map? v)) (throw (IllegalArgumentException. (str "A database column can't hold " (pr-str v)))) :else v))
(defn- values-list [vs] (java.util.ArrayList. ^java.util.Collection (mapv in-value vs)))
(defn- table-name [t] (str (symbol t)))
(defn- row-in ^Map [m] (reduce-kv (fn [^Map o k v] (.put o (str (symbol k)) (in-value v)) o) (LinkedHashMap.) m))

(defn query
  "The rows that a SELECT finds: (db/query \"SELECT * FROM orders WHERE total > ?\" 10)."
  [sql & values] (Wire/own (.query (connection) ^String sql ^java.util.List (values-list values))))

(defn one "The first row that a SELECT finds, or nil." [sql & values] (first (apply query sql values)))
(defn value "The first column of the first row: (db/value \"SELECT COUNT(*) FROM orders\")." [sql & values] (when-let [r (apply one sql values)] (val (first r))))
(defn execute! "Runs a statement that isn't a SELECT." [sql & values] (.execute (connection) ^String sql ^java.util.List (values-list values)) nil)

(defn- symbol-like? [x] (or (keyword? x) (symbol? x) (and (string? x) (contains? #{"=" "<>" "!=" "<" ">" "<=" ">=" "like"} x))))
(def ^:private operators #{"=" "<>" "!=" "<" ">" "<=" ">=" "like"})

(defn- where ^LynDb$Query [^LynDb$Query q conditions]
  (reduce-kv (fn [^LynDb$Query q k v]
               (let [c (str (symbol k))]
                 (cond
                   (nil? v) (.whereNull q c)
                   (and (vector? v) (= 2 (clojure.core/count v)) (symbol-like? (first v)))
                   (let [op (str/lower-case (str (symbol (first v))))]
                     (cond (and (#{"<>" "!=" "not="} op) (nil? (second v))) (.whereNotNull q c)
                           (= "not=" op) (.where q c "<>" (in-value (second v)))
                           (operators op) (.where q c (str/upper-case op) (in-value (second v)))
                           :else (throw (IllegalArgumentException. (str "There is no comparison " (first v) ": " (str/join " " (sort operators)))))))
                   (or (set? v) (sequential? v)) (.whereIn q c (values-list v))
                   :else (.where q c (in-value v)))))
             q conditions))

(defn- table ^LynDb$Query [t conditions] (where (.table (connection) (table-name t)) conditions))

(defn select
  "Rows of a table: (db/select :orders {:status \"open\"} {:order [:id :desc] :limit 20}). A condition's value is a value,
  nil, a collection of values, or a comparison as in {:total [:> 10]}."
  ([t] (select t nil nil))
  ([t conditions] (select t conditions nil))
  ([t conditions {:keys [order limit offset columns]}]
   (let [q (table t conditions)
         q (if columns (.select q ^"[Ljava.lang.String;" (into-array String (map table-name columns))) q)
         q (reduce (fn [^LynDb$Query q [c dir]] (.orderBy q (table-name c) (if (= :desc dir) "desc" "asc")))
                   q (cond (nil? order) nil (keyword? order) [[order :asc]] (keyword? (first order)) (if (#{:asc :desc} (second order)) [order] (map #(vector % :asc) order)) :else order))
         q (if limit (.limit ^LynDb$Query q (int limit)) q)
         ^LynDb$Query q (if offset (.offset ^LynDb$Query q (int offset)) q)]
     (Wire/own (.get q)))))

(defn find "The row with this id, or nil: (db/find :orders 12)." [t id] (first (select t {:id id} {:limit 1})))
(defn count "How many rows: (db/count :orders {:status \"open\"})." ([t] (count t nil)) ([t conditions] (long (.count (table t conditions)))))
(defn insert! "Adds a row and gives its id: (db/insert! :orders {:title \"Tea\"})." [t row] (some-> (.insert (.table (connection) (table-name t)) (row-in row)) long))
(defn- named [what conditions] (when (empty? conditions) (throw (IllegalArgumentException. (str what " needs conditions: without them it would be every row. (db/execute! ...) says that plainly")))) conditions)
(defn update! "Changes the rows that the conditions name, and says how many: (db/update! :orders {:id 12} {:status \"paid\"})." [t conditions row] (long (.updateCount (table t (named "update!" conditions)) (row-in row))))
(defn delete! "Deletes the rows that the conditions name, and says how many." [t conditions] (long (.deleteCount (table t (named "delete!" conditions)))))

(defn transact "Calls f; an exception in it takes back everything it has written." [f] (.transaction (connection) (reify java.util.function.Supplier (get [_] (f)))))
(defmacro transaction "All of it or nothing: an exception takes back what the forms have written." [& body] `(transact (fn [] ~@body)))
(defn after-commit "Calls f when the transaction has worked out, or now when there is none." [f] (.afterCommit (connection) ^Runnable f) nil)

(defn quoted "A name as this database wants it inside SQL, also when it is a word of SQL: (db/quoted :order)." [n] (.quoteIdent (connection) (table-name n)))
(defn has-table? [t] (.hasTable (connection) (table-name t)))

(defn- column! [^LynDb$Schema$Table t [c type & more]]
  (let [n (table-name c)
        [size more] (if (integer? (first more)) [(first more) (rest more)] [nil more])
        [digits more] (if (integer? (first more)) [(first more) (rest more)] [nil more])
        opts (set (filter keyword? more))
        default (second (drop-while #(not= :default %) more))
        ^LynDb$Schema$Column x
        (case type
          :id (do (.id t n) nil)
          :string (if size (.string t n (int size)) (.string t n))
          :text (.text t n) :integer (.integer t n) :long (.bigInteger t n) :number (.number t n) :boolean (.bool t n)
          :decimal (.decimal t n (int (or size 12)) (int (or digits 2))) :timestamp (.timestamp t n) :foreign-id (.foreignId t n)
          (throw (IllegalArgumentException. (str "There is no kind of column " type ": :id :string :text :integer :long :number :boolean :decimal :timestamp :foreign-id"))))]
    (when x
      (when (opts :null) (.nullable x))
      (when (opts :unique) (.unique x))
      (when (some #{:default} more) (.defaultTo x (in-value default))))))

(defn create-table!
  "(db/create-table! :orders [[:id :id] [:title :string] [:total :integer :default 0] [:note :text :null] :timestamps])"
  [t columns]
  (LynDb$Schema/create (connection) (table-name t)
                       (reify java.util.function.Consumer
                         (accept [_ x] (doseq [c columns] (case c :timestamps (.timestamps ^LynDb$Schema$Table x) :soft-deletes (.softDeletes ^LynDb$Schema$Table x) (column! x c)))))))

(defn change-table! "Adds columns to a table." [t columns]
  (LynDb$Schema/table (connection) (table-name t) (reify java.util.function.Consumer (accept [_ x] (doseq [c columns] (column! x c))))))
(defn drop-table! [t] (LynDb$Schema/drop (connection) (table-name t)))

(defn connect!
  "Uses a SQLite file, or a JDBC connection that f opens: (db/connect! \"database/app.sqlite\")."
  [file-or-f]
  (if (fn? file-or-f)
    (LynDb/register (reify java.util.function.Supplier (get [_] (LynDb/connectJdbc ^java.sql.Connection (file-or-f) "default"))))
    (LynDb/connect (str (dev.lyn.clojure.Host/inApp (str file-or-f)))))
  nil)
