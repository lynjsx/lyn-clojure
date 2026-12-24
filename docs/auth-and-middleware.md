# Signing in and permissions

```clojure
;; app/setup.clj
(ns app.setup
  (:require [lyn.auth :as auth]
            [lyn.db :as db]
            [lyn.http :as http]))

(defn configure [app]
  ;; Reads the cookie that auth/sign-in! sets. APP_KEY in .env signs it
  (auth/sessions! app)

  (when-not (db/has-table? :users)
    (db/execute! "CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, email TEXT UNIQUE, password TEXT, role TEXT)")
    (doseq [[name email role] [["Ada" "ada@example.com" "admin"] ["Bo" "bo@example.com" "member"]]]
      (db/insert! :users {:name name :email email :password (auth/hash-password (str name "'s password")) :role role})))

  ;; Who has an ability: for ^{:auth "staff"} and (auth/can? :staff)
  (auth/gate! :staff (fn [user] (contains? #{"admin" "editor"} (:role user))))

  ;; Which permissions a user has: for ^{:permission "..."}, permission="..." and permitted?
  (auth/permission! :posts.delete "Delete posts" "Posts")
  (auth/permissions-of! (fn [user] (when (= "admin" (:role user)) ["posts.*"])))

  (http/middleware! app :office-hours
    (fn [request next] (if (http/header request "x-closed") (http/text-response "We are closed" 503) (next)))))
```

```clojure
;; ui/pages/login.lynclj
(ns ui.pages.login)

(defn ^:rpc ^:public ^{:rate-limit [10]} sign-in [email password]
  ;; It takes as long for an address that has no account
  (let [user (or (auth/attempt email password) (fail! 401 "Wrong address or password."))]
    (auth/sign-in! user)))

(defn ^:rpc ^:public sign-out [] (auth/sign-out!))

(defcomponent ^{:page "/login"} Login []
  (let [email (state "")
        password (state "")
        problem (state "")
        next-page (page/query :next "/account")
        enter (fn []
                (try
                  (sign-in email password)
                  (browser/navigate next-page)
                  (catch Exception e (set! problem (ex-message e)))))]
    <form on-submit={(enter)}>
      <input type="email" value={email} on-input={(set! email (:value event))} aria-label="Email" />
      <input type="password" value={password} on-input={(set! password (:value event))} aria-label="Password" />
      <button>Sign in</button>
      <p class="problem">{problem}</p>
    </form>))
```

```clojure
;; ui/pages/account.lynclj
(ns ui.pages.account)

(defn ^:rpc ^{:permission "posts.delete"} delete-post [^long id] (str "Post " id " is gone."))

(defn ^:rpc ^{:auth "staff"} publish [^long id] (str "Post " id " is out."))

(defcomponent ^{:page "/account" :auth true :middleware :office-hours} Account []
  (let [said (state "")]
    <main>
      <h1>{(:name (auth/user))}</h1>
      <div permission="posts.delete"><button on-click={(set! said (delete-post 1))}>Delete post 1</button></div>
      <button on-click={(set! said (publish 1))}>Publish post 1</button>
      <p>{said}</p>
    </main>))
```

## Guards

| | Who gets through |
| --- | --- |
| `^:public` | Everybody |
| `^:auth` | Who is signed in |
| `^{:auth "staff"}` | Who has the ability |
| `^{:permission "posts.delete"}` | Who has the permission; also `"posts.edit\|posts.manage"` |
| `^{:rate-limit [10 60]}` | At most 10 requests of one address in 60 seconds |
| `^{:middleware :office-hours}` | What the middleware lets through |

They work on pages, layouts (for every page inside), endpoints and server functions. Without a sign-in the answer is 401.
With `"login_path": "/login"` in `lyn.json`, a page sends the visitor there instead, and `?next=` says where they
wanted to go. Who is signed in and lacks the right gets a 403.

A word that Lyn doesn't know, as `^:pubilc`, is an error when it looks like one that it does.

**A button that isn't shown protects nothing.** Everybody can call a server function by its address. The guard on the
function is what counts; `permission="..."` and `permitted?` only tidy the page.

Guards are asked when a request comes from outside. A function that your own server code calls runs without them.

## Sessions

`(auth/sign-in! user)` sets a cookie that is signed with `APP_KEY`, for 7 days. `(auth/sign-out!)` clears it and makes it
worthless. `(auth/user)` is the row of `users` without its password, read when the session was made. `auth/hash-password`
is for passwords that people choose.
