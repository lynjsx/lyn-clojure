# Pages

A file in `ui/pages` is a page. Its place is its address:

| File | Address |
| --- | --- |
| `index.lynclj` | `/` |
| `about.lynclj` | `/about` |
| `products/index.lynclj` | `/products` |
| `products/[sku].lynclj` | `/products/mug`: the parameter `sku` |
| `docs/[...path].lynclj` | `/docs/a/b/c`: the parameter `path` is `a/b/c` |
| `layout.lynclj` | None: it is around the pages of its folder and the folders below |
| `not_found.lynclj` | None: it is shown for addresses that don't exist |

A component with `^{:page "/some/{id}"}` says its address itself, wherever its file is.

```clojure
;; ui/pages/layout.lynclj
(defcomponent Layout [children]
  (page/title! "Tea shop")
  (page/head! <link rel="stylesheet" href="/site.css" />)
  <div>
    <nav><a href="/">Home</a> <a href="/products">Products</a></nav>
    <main>{children}</main>
  </div>)
```

```clojure
;; ui/pages/index.lynclj
(defcomponent Home [] <h1>Welcome</h1>)
```

```clojure
;; app/products.clj
(ns app.products)

(def products [{:sku "green-tea" :name "Green tea"} {:sku "mug" :name "Mug"}])
```

```clojure
;; ui/pages/products/index.lynclj
(ns ui.pages.products.index
  (:require [app.products :refer [products]]))

(defcomponent Products []
  (let [q (str/trim (page/query :q ""))
        found (filter #(str/includes? (str/lower-case (:name %)) (str/lower-case q)) products)]
    (page/title! "Products")
    <section>
      <form><input name="q" value={q} aria-label="Search" /></form>
      <ul>{(for [p found] <li><a href={(str "/products/" (:sku p))}>{(:name p)}</a></li>)}</ul>
    </section>))
```

```clojure
;; ui/pages/products/[sku].lynclj
(ns ui.pages.products.by-sku
  (:require [app.products :refer [products]]))

(defcomponent ProductPage [sku]
  (when (= sku "tea") (page/redirect! "/products/green-tea"))
  (let [product (or (first (filter #(= sku (:sku %)) products)) (fail! 404 (str "There is no product " sku ".")))]
    (page/title! (:name product))
    <article><h1>{(:name product)}</h1></article>))
```

```clojure
;; ui/pages/not_found.lynclj
(defcomponent NotFound [] <p>Nothing here. <a href="/">Home</a></p>)
```

A parameter with a type gets a value of it: with `[^long id]` the address `/tasks/7` gives the number 7, and `/tasks/x`
is refused.

## The page itself

`page` has what belongs to the whole answer: `title!`, `head!`, `meta!`, `status!`, `header!`, `redirect!`,
`redirect-external!`, `query`, `query-long`, `path` and `request`. The page's title wins over the layout's.

`(page/redirect! "/path")` ends the drawing of the page, and goes to this site only. `redirect-external!` says that another
site is meant.

A `title!` that is computed from state follows it in the browser.

## Moving between pages

With `"navigation": "spa"` in `lyn.json` a click on a link loads only the page inside the layout; the layout keeps its
state. With `"mpa"` every page is loaded as a whole. `data-reload="true"` on a link asks for a whole page, as for a
download. In a handler it is `(browser/navigate "/products")`.
