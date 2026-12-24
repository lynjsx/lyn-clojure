# Commands and settings

`lynclj help` lists all commands. A folder can stand behind each; without one it is the current folder.

| | |
| --- | --- |
| `lynclj new my-app` | A new app: also `--minimal`, `--api`, `--saas`, and `--ext=lclj` for files that end in `.lclj` |
| `lynclj dev` | Serves the app with Studio, compiles what you change and shows it. `--port=8080` |
| `lynclj serve` | Serves it. With `--prod` as in production: no Studio, no details in errors |
| `lynclj check` | Compiles everything and says what is wrong. `--format=json` or `github` for other programs |
| `lynclj build` | Makes `dist/`, which runs with `java` alone |
| `lynclj list` | Pages, endpoints and server functions, and who may use each. `--json` |
| `lynclj compile FILE` | The Clojure that a file becomes, with `--js` the JavaScript |
| `lynclj make:page about` | A file to start from: also `make:component`, `make:endpoint`, `make:migration`, `make:job`, `make:middleware` |
| `lynclj migrate` | Runs new migrations; `lynclj migrate:rollback`, `lynclj migrate:status` |
| `lynclj queue:work` | Works the jobs in a process of its own |
| `lynclj schedule:work` | Runs what is due, every minute; `lynclj schedule:run` does it once |
| `lynclj ui:add DataTable` | See [Ready-made components](ui-components.md) |
| `lynclj clear` | Empties the cache folder |
| `lynclj lsp` | See [Editors](editors.md) |

`.lynclj` and `.lclj` are the same language, and one project may have both. A mistake is shown as
`ui/pages/index.lynclj:12:9`, with what is wrong and often with what to write instead.

`bin/lynclj` takes `JAVA_HOME`, `LYNCLJ_JAVA_OPTS` (its own default is `-Xmx768m`), `LYNCLJ_CLASSPATH` (see below) and
`LYNCLJ_TRACE=1`, which prints all of an error.

`lynclj check` compiles and doesn't start the app. Macros run while they are compiled, and an ordinary `.clj` file is loaded, so
check only code that you would run.

## Libraries

Clojure and Java libraries go into the class path. Two ways:

- Jars in the app's `lib/` folder.
- `LYNCLJ_CLASSPATH`, with `:` between. With Clojure's own command and a `deps.edn`:
  `LYNCLJ_CLASSPATH="$(clojure -Spath)" lynclj dev`.

Lyn doesn't read `deps.edn` itself and downloads nothing. Leave Clojure itself out of the list: Lyn brings 1.12.8.
`lynclj build` copies the libraries to `dist/lib/`.

A library works on the server: in `app/`, in server functions, and in what a page computes before it is drawn.

## lyn.json

| Key | What it is |
| --- | --- |
| `name` | The app's name |
| `navigation` | `spa` or `mpa`: see [Pages](pages.md#moving-between-pages) |
| `database` | The SQLite file |
| `login_path` | Where a page sends visitors who must sign in |
| `port` | 8080 |
| `host` | `127.0.0.1`. With `0.0.0.0` other computers can reach the app |
| `max_body_bytes` | The largest upload |
| `max_json_bytes` | The largest call of a server function |
| `queue_worker` | `false`: the web server doesn't work the jobs |
| `studio` | `false`: no Studio, also while developing |
| `hsts` | `true` behind a proxy with HTTPS: browsers use only HTTPS then |
| `trusted_proxies` | Addresses of proxies whose `X-Forwarded-For` counts |
| `redirect_hosts` | Other sites that `page/redirect!` may go to |
| `pages`, `components`, `public`, `cache`, `bootstrap`, `migrations` | Folders and files, when they have other names |

## .env

Lines with `NAME=value`, for this computer only. `(env/get "NAME")` reads them, and what the system sets wins. Lyn itself
reads `APP_ENV` (`local` or `production`) and `APP_KEY`, the secret that signs sessions and links. `LYN_REQUEST_SECONDS`, the
[time that a request may take](limits.md#time), has to be set by the system.

## On a server

```sh
lynclj check my-app
lynclj build my-app --out=dist
APP_ENV=production APP_KEY=... java -jar dist/app.jar --port=8080
```

`dist/` has the app, `lyn.json` and the public files. Lyn's compiler and your sources aren't in it, and it needs only a
Java 17 runtime. Clojure's own compiler is part of `clojure.core`, so that is there. `java -jar dist/app.jar migrate` runs the
migrations there, and `queue:work` and `schedule:run` work the same way.

On Linux, a server without a UTF-8 locale needs `LC_ALL=C.UTF-8` before `java -jar` when files of `public/` have names such as
`grüße.txt`: Java can't open them otherwise. (The command `lynclj` sets it itself.)

Put a proxy in front that does HTTPS, such as Caddy or nginx.
