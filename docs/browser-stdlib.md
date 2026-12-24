# What works in the browser

Handlers, `^:shared` functions and markup that follows state become JavaScript. There Clojure itself works: `if`, `when`, `cond`,
`condp`, `case`, `let` with destructuring, `loop`, `doseq`, `dotimes`, `while`, `for`, `try`, `fn`, `->` and its relatives, `if-let`,
`when-let` and macros of your own. And of `clojure.core` what the list below has, with the same results as on the server:
keywords stay keywords, sets are sets, `(/ 1 3)` is a ratio, whole numbers have 64 bits and complain when they overflow, and
`2.0` prints as `2.0`. The tests run more than 1700 expressions on both sides and compare.

Everything else is a compile error at its line. Compute it on the server then.

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(defn ^:shared summary
  "^:shared: this function may run in the browser too, so everybody can read it"
  [names]
  (if (empty? names)
    "nobody"
    (str (str/join ", " names) ": " (reduce + (map count names)) " letters, longest " (apply max-key count names))))

(def ^:shared more ["Linus" "Margaret"])

(defcomponent ^{:page "/"} Names []
  (let [names (state ["Ada" "Grace"])]
    <main>
      <button on-click={(when-let [n (first (remove (set names) more))] (set! names (conj names n)))}>More</button>
      <p id="out">{(summary names)}</p>
    </main>))
```

A function of your own that a handler or such markup calls needs `^:shared`, or `^:rpc` when it shall run on the server. The
same goes for a `def` that isn't a plain number or text.

## The list

`tests/docs.mjs --write` takes it from the compiler.

<!-- list -->
| From | |
| --- | --- |
| `clojure.core` | `+`, `-`, `*`, `/`, `inc`, `dec`, `quot`, `rem`, `mod`, `max`, `min`, `abs`, `=`, `==`, `not=`, `<`, `>`, `<=`, `>=`, `compare`, `zero?`, `pos?`, `neg?`, `even?`, `odd?`, `identical?`, `not`, `true?`, `false?`, `nil?`, `some?`, `boolean`, `number?`, `integer?`, `int?`, `float?`, `double?`, `ratio?`, `rational?`, `pos-int?`, `neg-int?`, `nat-int?`, `string?`, `char?`, `keyword?`, `symbol?`, `map?`, `vector?`, `set?`, `list?`, `seq?`, `coll?`, `sequential?`, `associative?`, `counted?`, `fn?`, `ifn?`, `empty?`, `any?`, `boolean?`, `map-entry?`, `reversible?`, `indexed?`, `seqable?`, `ident?`, `simple-keyword?`, `qualified-keyword?`, `NaN?`, `infinite?`, `str`, `pr-str`, `print-str`, `name`, `namespace`, `keyword`, `symbol`, `subs`, `format`, `char`, `int`, `long`, `double`, `rand`, `rand-int`, `rand-nth`, `random-uuid`, `parse-long`, `parse-double`, `parse-boolean`, `parse-uuid`, `bit-and`, `bit-or`, `bit-xor`, `bit-not`, `bit-shift-left`, `bit-shift-right`, `bit-test`, `first`, `second`, `last`, `rest`, `next`, `ffirst`, `fnext`, `nfirst`, `nnext`, `nth`, `nthrest`, `nthnext`, `cons`, `conj`, `seq`, `empty`, `into`, `count`, `get`, `get-in`, `assoc`, `assoc-in`, `update`, `update-in`, `dissoc`, `disj`, `contains?`, `find`, `select-keys`, `keys`, `vals`, `key`, `val`, `merge`, `merge-with`, `zipmap`, `hash-map`, `array-map`, `sorted-map`, `sorted-set`, `sorted?`, `hash-set`, `set`, `vec`, `vector`, `list`, `list*`, `peek`, `pop`, `subvec`, `reverse`, `rseq`, `map`, `mapv`, `map-indexed`, `mapcat`, `filter`, `filterv`, `remove`, `keep`, `keep-indexed`, `reduce`, `reduce-kv`, `reductions`, `take`, `take-while`, `take-last`, `take-nth`, `drop`, `drop-while`, `drop-last`, `butlast`, `split-at`, `split-with`, `partition`, `partition-all`, `partition-by`, `group-by`, `frequencies`, `distinct`, `dedupe`, `interleave`, `interpose`, `concat`, `flatten`, `sort`, `sort-by`, `range`, `repeat`, `repeatedly`, `iterate`, `cycle`, `some`, `every?`, `not-every?`, `not-any?`, `apply`, `partial`, `comp`, `complement`, `constantly`, `identity`, `juxt`, `fnil`, `every-pred`, `some-fn`, `max-key`, `min-key`, `run!`, `doall`, `dorun`, `tree-seq`, `distinct?`, `replace`, `update-keys`, `update-vals`, `ex-info`, `ex-message`, `ex-data`, `ex-cause`, `atom`, `deref`, `swap!`, `reset!`, `memoize`, `shuffle`, `not-empty`, `reduced`, `re-find`, `re-matches`, `re-seq`, `re-pattern` |
| `clojure.string` | `blank?`, `capitalize`, `ends-with?`, `escape`, `includes?`, `index-of`, `join`, `last-index-of`, `lower-case`, `replace`, `replace-first`, `reverse`, `split`, `split-lines`, `starts-with?`, `trim`, `trim-newline`, `triml`, `trimr`, `upper-case` |
| `lyn.http` | `encode` |
| `clojure.set` | `union`, `intersection`, `difference`, `subset?`, `superset?`, `select`, `index`, `rename-keys`, `map-invert` |
| `clojure.math` | `floor`, `ceil`, `round`, `sqrt`, `signum`, `pow` |
| Java | `Math/abs`, `Math/max`, `Math/min`, `Math/floor`, `Math/ceil`, `Math/round`, `Math/sqrt`, `Math/signum`, `Math/pow`, `Long/parseLong`, `Integer/parseInt`, `Double/parseDouble`, `Character/isDigit`, `Character/isLetter`, `Character/isUpperCase`, `Character/isLowerCase`, `Long/MAX_VALUE`, `Long/MIN_VALUE`, `.toUpperCase`, `.toLowerCase`, `.trim`, `.length`, `.isEmpty`, `.startsWith`, `.endsWith`, `.contains`, `.indexOf`, `.charAt`, `.substring`, `.getMessage` |
| `browser`, in handlers | `navigate`, `reload`, `log`, `alert`, `confirm`, `focus`, `copy-text`, `storage-get`, `storage-put`, `storage-remove`, `after`, `prevent-default`, `stop-propagation`, `drag-data`, `set-drag-data`, `back`, `scroll-to` |
<!-- /list -->

A regular expression works when JavaScript understands it the same way; one that it doesn't is a compile error. `atom` makes
an ordinary atom that lives as long as the handler runs: the page doesn't follow it.
