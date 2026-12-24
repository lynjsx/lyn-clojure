# Limits

What is missing or different in 0.1.0.

## In the browser part

- Only what [the list](browser-stdlib.md) has works in handlers and in markup that follows state. Anything else is a
  compile error. Compute it on the server: in a value of the `let` that isn't built from state, or in an `^:rpc` function.
- Transducers, protocols, records, multimethods, dates, agents, refs and `core.async` aren't there. `BigInt` and `BigDecimal`
  can't be sent there; a date is made text first.
- A server function can't be called inside a function that is handed on, and only in handlers.
- `permission="..."` and `permitted?` are for what the server draws. Where the markup follows state, ask `permitted?` in the
  `let` at the top.
- `{& map}` can't follow state: name the attributes.
- An address can't be asked with state for its answer (`call` in other languages of Lyn). Use an `^:rpc` function.
- There are no source maps: the browser's tools show JavaScript. `lynclj compile --js` shows it too.

## Time

A request may take 60 seconds. Then it ends with an error, and its thread serves others again. `LYN_REQUEST_SECONDS`
sets the limit; 0 takes it away.

Java can't stop a thread from outside, so this works where code looks at the clock or waits: in every `loop`, `recur`,
`while`, `doseq`, `dotimes` and `for` of a `.lynclj` file, and in what sleeps or waits for a lock. An endless loop in an ordinary
`.clj` file or in a library, as `(reduce + (range))`, goes on until the server is stopped.

A list of more than a million values can't be drawn or sent: that is an error too, so that `(range)` doesn't fill the memory.

## Elsewhere

- The names of components are unique in a project.
- A mistake in a migration is told when it runs, not by `lynclj check`.
- There is no VS Code extension, no formatter, no REPL into a running app, and `deps.edn` isn't read: see
  [Libraries](cli.md#libraries).
- Studio shows no demos of components from the network, and a server function with a type hint gets a value of that type
  only from the browser: a call of your own server code isn't checked.
- Windows hasn't been tried.
- Clojure 1.12.8 is built in. Another version can't be chosen.
