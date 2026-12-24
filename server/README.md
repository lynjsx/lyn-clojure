# The server part

`java/` and `resources/` are the server of [Lyn Java](https://github.com/lynjsx/lyn-java), tag **v0.8.0**: HTTP, routing,
sessions, database, queue, schedule, cache, mail, live updates, Studio and Lyn Admin. Lyn Clojure has its own compiler,
command and public API in `../src`, and uses these files with as few changes as possible.

To take over a newer version: `./update.sh PATH-TO-A-CHECKOUT-OF-LYN-JAVA v0.8.0 v0.8.1`. The script changes the names
in `names.sed` (file extensions, the framework's name), merges what is new into each file and says where the two
disagree. Then run `make test`, and write the new tag here.

## Left out

`compiler/Bdd`, `Flow`, `JavaEmitter`, `JavaToJs` and `JsxParser` (the compiler of `.lynj`), `lsp/` (the language server),
`integration/` (servlets and Spring).

## Added

| File | What for |
| --- | --- |
| `compiler/HostCompiler.java` | The compiler, found with `ServiceLoader`; a built app has none |
| `runtime/HostValues.java` | How values of the app's language become JSON and arguments, how its functions are found and called, its migrations and its setup |

## Changed

| File | What |
| --- | --- |
| `compiler/Analyzer`, `JsEmitter`, `FileCompiler`, `JsxAst` | Only the descriptions of a compiled file are left, serializable for a built app |
| `LynProject` | Compiles with `HostCompiler`; functions are found by namespace and name and called through one method; migrations are files; two pages or endpoints at one address are an error; can be written into a built app and read from it; `.lynclj`, `.lclj`, `.clj` |
| `runtime/Page` | The title of a page wins over the one of its layout; `Page.Leaving` ends the drawing of a page that redirects |
| `runtime/ServerRegistry` | Arguments and answers go through `HostValues`, and so do the types of parameters |
| `runtime/BrowserRuntime` | The runtime comes from `runtime/dist`, with `clojure.js` |
| `runtime/LynNode`, `LynBase`, `SelectOptions`, `LynSourceMap`, `json/LynJson` | Open for the Clojure side; Clojure's own kinds of values; keywords as keys |
| `http/LynApp` | A request has a limit of time (`HostValues.request()`); `app/setup.clj` is the bootstrap and runs once the database is there; jobs of an app are kept in `.lyn-queue`; `Page.header()` in server functions and endpoints; 405 with `Allow`; arguments from the browser are read by `HostValues` |
| `cli/LynCli` | Why a command failed is said in Clojure's words, and all of it with `LYNCLJ_TRACE`; without `new`, `make:*`, `compile`, `lsp`, `help` and `version`, which `../src` has; `--prod` refuses to start without an `APP_KEY` |
| `ui/CrudScaffold`, `ui/UiKit`, `ui/RemoteRegistry`, `resources/.../ui` | Pages, components and migrations in Clojure |
| `studio/PortInfo`, `resources/.../admin-docs.json` | Names, texts and samples of Lyn Clojure |
| `admin/AdminPanel` | Types of parameters through `HostValues`; names with hyphens |
| `studio/RemoteDemo`, `studio/DemoRules` | Left out: compiling Clojure code of somebody else runs parts of it, so Studio shows no demos of components from the network |
| `studio/Attributes`, `StudioActivity`, `LynStudio`, `ComponentGraph`, `AdminRegistry` | Signatures and guards as Clojure writes them; the class that starts a scheduled task; no `jobId` beside the `id` of a failed job; `AdminMeta` can be written into a built app |
| `LynConfig` | The version |

`resources/dev/lyn/studio/ui` holds the pages that all ports of Lyn share. They are never edited here.
