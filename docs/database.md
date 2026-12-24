# Database

`"database": "database/app.sqlite"` in `lyn.json` is all that SQLite needs, besides the `sqlite3` command. The file is
made with the first query.

```clojure
;; database/migrations/M20260101000000_create_accounts.clj
(ns database.migrations.M20260101000000-create-accounts
  (:require [lyn.db :as db]))

(defn up []
  (db/create-table! :accounts
    [[:id :id]
     [:name :string]
     [:cents :integer]
     :timestamps]))

(defn down [] (db/drop-table! :accounts))
```

A column is a name, a kind (`:id`, `:string`, `:text`, `:integer`, `:long`, `:number`, `:decimal`, `:boolean`, `:timestamp`,
`:foreign-id`) and what else goes for it: `:null`, `:unique`, `:default 0`. `:timestamps` adds `created_at` and `updated_at`.
`db/change-table!` adds columns later.

`lynclj make:migration create_accounts` writes such a file, and `lynclj migrate` runs the ones that haven't run.
`lynclj migrate:rollback` undoes the last ones, `lynclj migrate:status` lists them.

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(defn accounts [] (db/query "SELECT id, name, cents FROM accounts ORDER BY id"))

(defn ^:rpc ^:public open-account [name ^long cents]
  (db/insert! :accounts {:name name :cents cents})
  (accounts))

(defn ^:rpc ^:public send-money [^long from ^long to ^long cents]
  (when (<= cents 0) (fail! 422 "An amount is more than nothing."))
  (db/transaction
    ;; The condition is in the statement: two requests at the same time can't both take the last money
    (db/execute! "UPDATE accounts SET cents = cents - ? WHERE id = ? AND cents >= ?" cents from cents)
    (when (zero? (db/value "SELECT changes()")) (fail! 422 "There isn't enough on the account."))
    (when-not (db/find :accounts to) (fail! 404 "There is no such account."))
    (db/execute! "UPDATE accounts SET cents = cents + ? WHERE id = ?" cents to))
  (accounts))

(defcomponent ^{:page "/"} Accounts []
  (let [all (state (accounts))]
    <main>
      <button class="open" on-click={(set! all (open-account "Ada" 5000))}>Open</button>
      <button class="send" disabled={(< (count all) 2)} on-click={(set! all (send-money (:id (first all)) (:id (second all)) 1500))}>Send</button>
      <ul>{(for [a all] <li key={(:id a)}>{(:name a)}: {(:cents a)}</li>)}</ul>
    </main>))
```

| | |
| --- | --- |
| `(db/query sql value ...)` | The rows |
| `(db/one sql value ...)`, `(db/value sql value ...)` | The first row, or nil; the first column of it |
| `(db/execute! sql value ...)` | Runs a statement |
| `(db/select :accounts {:name "Ada"} {:order [:id :desc] :limit 10})` | Rows by conditions |
| `(db/find :accounts 12)`, `(db/count :accounts {:name "Ada"})` | One row by its id; how many |
| `(db/insert! :accounts {:name "Ada" :cents 0})` | The new row's id |
| `(db/update! :accounts {:id 12} {:cents 5})`, `(db/delete! :accounts {:id 12})` | How many rows were changed |
| `(db/transaction ...)` | All of it, or with an exception nothing |

A row is a map whose keys are the columns as they are named: `:first_name` stays `:first_name`. SQLite has no booleans: such
a column gives 1 or 0.

**Values go behind the statement, never into its text.** `(db/query "... WHERE name = ?" name)` is safe;
`(db/query (str "... WHERE name = '" name "'"))` lets a visitor write SQL.

PostgreSQL, MySQL and others need their JDBC driver on the [class path](cli.md#libraries) and `db/connect!` in
`app/setup.clj`. That part comes from Lyn Java and has not been tried with Lyn Clojure.
