# Security

Lyn Clojure is new and nobody has reviewed it for security. Its server part comes from Lyn Java, which went through
several rounds of hardening. How to report a problem is in [SECURITY.md](../SECURITY.md).

## What Lyn does

- Text in markup and attributes is escaped. Addresses such as `javascript:` in `href` and `src` are taken out. HTML
  comes in through `raw-html` and `page/head!` only.
- Every endpoint and every `^:rpc` function has to say who may use it. A function without `^:rpc` or an address can't be called
  from outside, and one with `^:rpc` that no browser code uses has no address.
- Values reach the page only when browser code reads them. What a condition of the server ruled out doesn't, also in
  `(if (and admin open) ...)`. Of a map only the entries that are read by name are sent.
- What the browser sends is read as data: no code, no classes, no symbols that are looked up.
- Calls from other sites are refused.
- Sessions are signed. In production the app doesn't start without an `APP_KEY` of at least 32 characters.
- Details of errors go to the log, and to pages only on your own computer.
- Studio exists only while developing and answers this computer only.
- The limits for bodies, headers, connections and the time of a request are set, and files in `public/` can't be left by
  `..` or links.

## What an app has to do itself

- **Check every id.** `^:auth` says that somebody is signed in, not that the task with this id is theirs. Look it up:
  `WHERE id = ? AND user_id = ?`.
- Check again on the server what the page allows: a disabled button or a hidden form stops nobody.
- Put values behind SQL, never into it.
- `^:shared` functions and everything that a handler reads can be read by everybody. Put no secret there.
- The state of a page is in the page. A total or a role that comes back from the browser may be anything.
- Never give `read-string`, `eval` or `resolve` what a visitor sent. `clojure.edn/read-string` reads data only.
- Limit what costs something: `^{:rate-limit [10 60]}` on signing in, mails and uploads.
- Never pass on what a visitor wrote to `raw-html` or `page/head!`.
- Run it behind a proxy that does HTTPS, and set `"hsts": true` in `lyn.json` then.
- Make an `APP_KEY` for each place where the app runs, and keep it out of Git.
