# Lyn for Clojure

Web pages with state, written in [Clojure](https://clojure.org): markup in a Clojure form, handlers beside it, and functions of the server that the page calls like any other.

**Incubating: this is an early version. It has no release and no security review, and everything in it may change.** It is a port of [Lyn](https://lynjsx.com).

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(def items [{:id 1 :name "Concert"} {:id 2 :name "Play"}])

(defn ^:rpc ^:public order-tickets [^long quantity]
  (str "Thank you: " quantity (if (= quantity 1) " ticket" " tickets") " are yours."))

(defcomponent ^{:page "/"} Tickets []
  (let [quantity (state 2)
        answer (state "")
        label (if (> quantity 1) "tickets" "ticket")]
    <main>
      <b>{quantity}</b> {label}
      <button on-click={(set! quantity (inc quantity))}>more</button>
      <input value={answer} on-input={(set! answer (:value event))} />
      <button on-click={(set! answer (order-tickets quantity))}>Order</button>
      {(when (not= answer "") <p>{answer}</p>)}
      <ul>{(for [{:keys [id name]} items] <li key={id}>{name}</li>)}</ul>
    </main>))
```

This is a whole page: `ui/pages/index.lynclj`. The ending `.lclj` means the same.

- The server draws the page. The browser gets JavaScript only for the parts that change. There is no ClojureScript and no build tool for it.
- `(state 2)` makes a value that the page follows, and nothing else does. It reads as a plain value, and a handler changes it with `set!`. A value in `let` that is computed from it follows it.
- Handlers and the parts of the page that follow the state are Clojure too. Keywords, sets, ratios, 64-bit integers and `2.0` keep their meaning in the browser. What can't run there is an error that says so.
- `^:rpc` lets the page call a function. Beside it stands who may do that: `^:public`, `^:auth` or `^{:permission "..."}`. Without one of them the file doesn't compile.
- A mistake is told with file, line and column.

## Try it

You need a JDK (17 or newer), `make` and `curl`. `make` fetches Clojure 1.12.8 (three jars from Maven Central, checked by their SHA-256) into `build/jars`.

```bash
make
export PATH="$PWD/bin:$PATH"
lynclj new my-app
lynclj dev my-app             # http://127.0.0.1:8080, a saved change is on the page at once
```

`examples/` has bigger apps: `board`, `site`, `kanban`, `coop`, `roster` and `forum`. `lynclj dev examples/board` starts one.

The [guides](docs/README.md) begin with [Getting started](docs/getting-started.md).

## What works, and what doesn't yet

| | |
| --- | --- |
| Works | Pages, components, state, context, live values, handlers, server functions, endpoints, layouts, sign-in and permissions, SQLite and migrations, queue, schedule, mail, storage, cache, the commands with `new`, `check` and `build`, ready-made components, Studio, Lyn Admin, a language server |
| Missing | A VS Code extension, source maps, reading `deps.edn`, `call` (an address whose answer is state), transducers in the browser. [All limits](docs/limits.md) |
| Not tried | Windows, databases other than SQLite, Redis, S3 |

The server part (routes, sessions, database, queue, Studio ...) is [Lyn Java](https://github.com/lynjsx/lyn-java)'s.

## Tests

```bash
npm ci --ignore-scripts       # Node.js 22 or newer: jsdom, for the browser's side
make test
```

Security: [SECURITY.md](SECURITY.md). How the server part is taken over from Lyn Java: [server/README.md](server/README.md). MIT license.
