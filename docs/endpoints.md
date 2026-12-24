# Endpoints

A function with `^{:get "/address"}` answers at an address; `:post`, `:put`, `:patch` and `:delete` are the other methods. What
it returns becomes JSON: maps, vectors, sets, numbers, texts. A keyword becomes its name.

```clojure
;; ui/api/items.lynclj
(ns ui.api.items)

(def items (atom {1 {:id 1 :name "Tea" :price 4.5}}))

(defn ^:public list-items
  {:get "/api/items"}
  ([] (list-items ""))
  ([search] (sort-by :id (filter #(str/includes? (:name %) search) (vals @items)))))

(defn ^:public ^{:get "/api/items/{id}"} show-item [^long id]
  (or (@items id) (fail! 404 (str "There is no item " id "."))))

(defn ^:public ^{:post "/api/items" :rate-limit [60]} add-item [request]
  (let [data (validate (http/body request) {:name "required|string|min:2|max:80" :price "required|numeric|min:0"})
        id (inc (count @items))
        item (assoc data :id id)]
    (swap! items assoc id item)
    (http/json item 201)))

(defn ^:public ^{:get "/api/items.csv"} items-as-csv []
  (http/response (str/join "\n" (for [i (sort-by :id (vals @items))] (str (:id i) "," (:price i)))) {:type "text/csv; charset=utf-8"}))
```

- Every endpoint and every `^:rpc` function says who may use it: `^:public`, `^:auth` or `^{:permission "..."}`. Without one it
  is a compile error.
- The metadata may stand in front of the name or in a map behind it, as Clojure has it.
- Parameters come from the address, the query, a form or a JSON body, by their names. With `^long`, `^double` or `^boolean` a
  value of another kind is a 400 that names the parameter. A parameter that a shorter list of parameters leaves out may be missing.
- A parameter with the name `request` is the request: `(http/header request "accept")`, `(http/query request :page)`,
  `(http/body request)`.
- A method that an address doesn't have is a 405.

`(fail! status message)` refuses. Any other exception is a 500: its message goes to the log, and to the page only while
you develop on your own computer. A request that takes longer than 60 seconds is [ended](limits.md#time).

## Checking input

`(validate data rules)` returns only what has a rule. A rule is a text with `|` between:
`required`, `nullable`, `string`, `int`, `integer`, `numeric`, `email`, `url`, `min:N`, `max:N`, `in:a,b,c`. `min` and
`max` are lengths for texts and values for numbers.

Its refusal is a 422 with the problems by field: `{"errors": {"name": ["..."]}}`. In a handler `(:errors (ex-data e))` has the first of each field as text: `{:name "..."}`.
