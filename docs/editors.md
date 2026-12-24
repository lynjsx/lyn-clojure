# Editors

`lynclj lsp` is a language server. It speaks the Language Server Protocol over its input and output, and works with every
editor that does. It has

- errors while you type, the ones of `lynclj check`, in the files that aren't open too,
- completion: names, namespaces, tags, props, attributes, metadata, and the keywords that the app uses,
- on hover: what a function takes and who may call it, what a name of a `let` is and whether it follows state,
- going to a definition, also in `app/`,
- the outline of a file.

It checks the whole project each time, which takes a fraction of a second. While a form isn't finished, what names mean comes
from the last state of the file that could be read. A change in an ordinary `.clj` file counts when it is saved.

**It runs parts of the project**, as `lynclj check` does: macros, and the files in `app/`. Start it only in projects that you trust.

For Neovim 0.11 or newer:

```lua
vim.filetype.add({ extension = { lynclj = 'lynclj', lclj = 'lynclj' } })
vim.lsp.config('lynclj', { cmd = { 'lynclj', 'lsp' }, filetypes = { 'lynclj' }, root_markers = { 'lyn.json' } })
vim.lsp.enable('lynclj')
```

There is no VS Code extension for `.lynclj` files yet, no formatter, and no way to connect a REPL to a running app.
