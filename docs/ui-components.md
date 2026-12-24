# Ready-made components

```sh
lynclj ui:list
lynclj ui:add DataTable      # copies ui/components/DataTable.lynclj into the app; --all for all of them
```

The copy is yours: change it as you like. Lyn doesn't touch it again.

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(defcomponent ^{:page "/"} Teas []
  (let [teas (vec (for [i (range 1 101)] {:id i :name (str "Tea " i) :price (+ 3 (mod i 9))}))
        headings [[:name "Name"] [:price "Price"]]]
    <main>
      <DataTable rows={teas} columns={headings} per-page={10} title="Teas" />
      <VirtualList rows={teas} columns={headings} height={300} />
      <CrudPanel title="Draft" columns={headings} required={[:name]} />
      <Pagination page={3} last-page={12} total={117} per-page={10} base-url="/?page=" />
    </main>))
```

| | |
| --- | --- |
| `DataTable` | A table with a search, sorting, rows to pick and pages |
| `VirtualList` | A list of thousands of rows of which only the visible ones are in the page |
| `CrudPanel` | Adds, changes and deletes records in the browser. For prototypes: nothing is kept |
| `Pagination` | A bar of pages. Links only, no script |

## A page for a table

```sh
lynclj ui:crud Book --fields=title:string,price:float,notes:text:nullable --auth
```

This writes `ui/pages/books.lynclj`, which lists, searches, sorts, adds, changes and deletes the rows of the table `books`,
and a migration when there is no such table yet. The types are `string`, `text`, `email`, `int`, `float` and `bool`. For a
table that exists, leave `--fields` out. Columns that look like secrets or rights (`password`, `role`, `is_admin`) are
left out then, and a remark says so.

With `--auth` only signed-in visitors get in. Without it everybody can change the rows.

`lynclj ui:export FILE` makes one `.lyn-ui.json` file of a component, and `lynclj ui:install FILE` puts it into another app.
Read what others made before you install it: it is code that runs on your server.
