# Components

## Markup

Markup is a form like others: it can stand wherever a value can. `{ }` in it holds one Clojure form. Text is escaped,
always.

```clojure
;; ui/components/Greeting.lynclj
(defcomponent Greeting [{:keys [person children] :or {children nil}}]
  <section class={["greeting" (if (:admin person) "admin" "guest")]}>
    <h2>Hello, {(or (:name person) "World")}!</h2>
    {(when person <p>Welcome back.</p>)}
    {children}
  </section>)
```

- An attribute is text in quotes, or a form in braces: `<a href={address}>`. An attribute that is `false` or `nil` is left
  out.
- `class` takes text, a vector (`nil` in it is left out) or a map of names and conditions: `class={{:open open}}`.
- `style` takes a map: `style={{:color color}}`, or CSS as text.
- `nil` and `false` draw nothing. A sequence draws each of its items. `<>...</>` puts several elements where one value is asked for.
- `{" "}` is a space between two elements on different lines. `{#_(not now)}` is a comment.
- `{& more}` in a tag gives it all entries of a map.

A component's parameters are its props. `[title count]` names them one by one, and all of them are needed. With
`[{:keys [title count] :or {count 1}}]` a prop can have a default. What stands between its tags is the parameter
`children`.

Components are known by their name in the whole app: they need no `:require`, and two can't have the same name.

## State and handlers

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(def notes [{:id 1 :text "Water the plants" :urgent true} {:id 2 :text "Read a book" :urgent false}])

(defn ^:rpc ^:public check-note [text]
  (when (str/blank? text) (fail! 422 "A note needs a text."))
  (str/trim text))

(defcomponent Counter [{:keys [start step] :or {step 1}}]
  (let [n (state start)
        times (* n step)]
    <p class="counter"><button on-click={(set! n (inc n))}>+</button> <output>{n} x {step} = {times}</output></p>))

(defcomponent ^{:page "/"} Home []
  (let [only-urgent (state false)
        draft (state "")
        added (state [])
        problem (state "")
        shown (filter #(or (not only-urgent) (:urgent %)) notes)
        add (fn []
              (try
                (set! added (conj added (check-note draft)))
                (set! draft "")
                (set! problem "")
                (catch Exception e (set! problem (ex-message e)))))]
    <main>
      <Greeting person={{:name "Ada" :admin true}}><em>This is a sample.</em></Greeting>
      <Greeting person={nil} />
      <Counter start={1} step={5} />
      <Counter start={10} />

      <label><input type="checkbox" checked={only-urgent} on-change={(set! only-urgent (:checked event))} /> Only urgent ones</label>
      <ul>{(for [{:keys [id text urgent]} shown] <li key={id} class={(when urgent "urgent")}>{text}</li>)}</ul>

      <form on-submit={(add)}>
        <input value={draft} on-input={(set! draft (:value event))} aria-label="Note" />
        <button>Add</button>
      </form>
      {(when (not= problem "") <p class="problem">{problem}</p>)}
      <ol>{(for [a added] <li>{a}</li>)}</ol>
    </main>))
```

- Only `state`, `context` and `live` make something that the page follows. A value of the `let` that is computed from them
  follows too. An atom doesn't: it belongs to the server.
- `state` stands in the `let` at the top of a component. It reads as a plain value: there is no `@` and no `deref`.
- State changes in handlers only: with `set!` in `on-click={...}`, or in a function of the `let` that a handler calls.
  Anything else is a compile error.
- After `(set! n 5)` the name `n` is 5, also later in the same handler.
- A handler is code that runs then. In it `event` is a map: `:value`, `:checked`, `:key`, `:code`, `:shift`, `:ctrl`, `:alt`,
  `:meta`, `:x`, `:y`, `:name`, `:id`, `:data`, `:form`, `:file`, `:files`, `:type` and `:scroll-top`. `on-click={(fn [e] ...)}`
  works too.
- `on-click` and `onClick` are the same.
- A list's elements need a `key` when they can move, be added or be removed: a field keeps its text and its focus then.
- A form is not sent by the browser when it has an `on-submit`.

A handler can call a function with `^:rpc` as if it were local. What the function refuses arrives as an exception:
`(ex-message e)` is what `fail!` said, and `(:errors (ex-data e))` has what `validate` said, one text for each field: `{:email "..."}`.

The answer comes later, so a server function can't be called inside a function that is handed on, as in
`(map #(ask %) xs)`. Use `doseq`, `loop` or `let`.

## An address whose answer is state

`(call "/address")` asks an address when the page is there. Its value is a map that the page follows:
`:status` (`:idle`, `:loading`, `:success` or `:error`), `:loading`, `:data`, `:error`, `:errors`, `:code` and `:progress`.

```clojure
;; ui/pages/weather.lynclj
(ns ui.pages.weather)

(defn ^:public ^{:get "/api/weather/{city}"} weather [^String city] {:city city :degrees 21})
(defn ^:public ^{:post "/api/notes"} add-note [request] (http/json {:saved (:text (http/body request))} 201))

(defcomponent ^{:page "/weather"} Weather []
  (let [city (state "Manila")
        now (call (str "/api/weather/" (http/encode city)))
        saved (call "/api/notes" {:method :post :lazy true})]
    <main>
      <input value={city} on-input={(set! city (:value event))} />
      <button on-click={(call! now)}>Ask again</button>
      <p>{(case (:status now) :success (str (:degrees (:data now)) " degrees") :error (:error now) "...")}</p>
      <button on-click={(call! saved {:text city})}>{(if (= 201 (:code saved)) "Saved" "Save")}</button>
    </main>))
```

- `http/encode` makes a value a piece of an address: without it `?` or `/` in the text would change the address.
- `(call! now)` in a handler asks again, with the state of that moment, and gives the data. A change of state alone doesn't ask.
- The options are `:method`, `:body`, `:headers`, `:credentials` and `:lazy`. With `{:lazy true}` only `call!` asks.
- `(call! saved {...})` sends a map as JSON. If it holds a file, as in `{:paper (:file event)}`, it is sent as a form.
- An older answer that arrives late is thrown away.
- The page asks, so the server draws the first page with `:idle`. What the page needs at once belongs in the `let`.

## Handlers as props

```clojure
;; ui/components/Stars.lynclj
(defcomponent Stars [value on-rate]
  <span class="stars">{(for [n (range 1 6)] <button key={n} on-click={(on-rate n)}>{(if (<= n value) "★" "☆")}</button>)}</span>)
```

```clojure
;; ui/pages/rate.lynclj
(defcomponent ^{:page "/rate"} Rate []
  (let [stars (state 3)]
    <main><Stars value={stars} on-rate={(fn [n] (set! stars n))} /><p>{stars} of 5</p></main>))
```

The name of such a prop begins with `on-`.

## Context

`(context :cart [])` is state that all components of the page with this name share, also after moving to another page.

```clojure
;; ui/pages/shop.lynclj
(defcomponent CartCount []
  (let [cart (context :cart [])] <b class="cart">{(count cart)} in the cart</b>))

(defcomponent AddToCart [item]
  (let [cart (context :cart [])] <button class="add" on-click={(set! cart (conj cart item))}>{item}</button>))

(defcomponent ^{:page "/shop"} Shop []
  <main><CartCount /><AddToCart item="Tea" /><AddToCart item="Mug" /></main>)
```

## HTML of your own

`(raw-html text)` puts text into the page as it is. Never give it what a visitor wrote.
