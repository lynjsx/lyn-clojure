# Getting started

You need a JDK (17 or newer). For a database you also need the `sqlite3` command. Lyn Clojure brings Clojure 1.12.8. How to
get the `lynclj` command is in the [README](../README.md#try-it).

```sh
lynclj new my-app
lynclj dev my-app
```

Open http://127.0.0.1:8080. When you save a file, the page shows the change a moment later. A mistake is shown on the
page and in the terminal, with its file, line and column.

## What is in the folder

| | |
| --- | --- |
| `ui/pages/` | A file is a page: `about.lynclj` is `/about`, `tasks/[id].lynclj` is `/tasks/7`. `layout.lynclj` is around them |
| `ui/components/` | Components that pages use |
| `app/` | Ordinary Clojure. `setup.clj` runs once when the app starts |
| `database/` | The SQLite file, and `migrations/` |
| `public/` | Files that are sent as they are |
| `lyn.json` | [Settings](cli.md#lynjson) |
| `.env` | Secrets of this computer. It isn't put into Git |

`lynclj new` also takes `--minimal` (one page), `--api` (endpoints without pages) and `--saas` (accounts and projects).

## A page

A component is a `defcomponent` with a name that begins with a capital letter, a vector of parameters, and markup.

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(defn ^:rpc ^:public order-tickets [^long quantity]
  (when-not (<= 1 quantity 20) (fail! 422 "One order is for 1 to 20 tickets."))
  (str "Ordered: " quantity))

(defcomponent ^{:page "/"} Tickets []
  (let [quantity (state 2)
        answer (state "")
        total (* quantity 25)]
    <main>
      <button on-click={(set! quantity (dec quantity))} disabled={(= quantity 1)}>-</button>
      <b>{quantity}</b>
      <button on-click={(set! quantity (inc quantity))}>+</button>
      <p>Total: {total}</p>
      <button on-click={(set! answer (order-tickets quantity))}>Order</button>
      {(when (not= answer "") <p class="answer">{answer}</p>)}
    </main>))
```

The server draws the page, so it can be read before any script runs. The browser then gets a small script for what
changes. `state` makes a value that the page follows, and `total` follows because it is computed from it.
`order-tickets` runs on the server; the handler waits for its answer.

`lynclj compile --js FILE` prints the JavaScript that a file becomes.

## The namespace

The namespace of a file is its path: `ui/pages/index.lynclj` is `ui.pages.index`, and `ui/pages/tasks/[id].lynclj` is
`ui.pages.tasks.by-id`. You may leave the `ns` form out when you need nothing from elsewhere.

In every `.lynclj` file there are already `state`, `context`, `live`, `raw-html`, `permitted?`, `fail!` and `validate`, and
the aliases `db`, `auth`, `page`, `browser`, `channel`, `cache`, `queue`, `schedule`, `mail`, `storage`, `env`, `http`, `admin`
and `str` (`clojure.string`). A name of your own goes before them. In an ordinary `.clj` file you write
`(:require [lyn.db :as db])` as usual.

Next: [Components](components.md).
