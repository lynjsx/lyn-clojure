# Files, mail, cache

```clojure
;; app/setup.clj
(ns app.setup
  (:require [lyn.mail :as mail]
            [lyn.storage :as storage]))

(defn configure [_]
  (storage/local! :pictures "storage/pictures" "/pictures")
  ;; Writes mails to the terminal. For real ones:
  ;; (mail/smtp! {:host "smtp.example.com" :port 587 :user "shop" :password (env/get "SMTP_PASSWORD") :from "shop@example.com"})
  (mail/log!))
```

```clojure
;; ui/api/pictures.lynclj
(ns ui.api.pictures)

(defn ^:public ^{:post "/api/pictures" :rate-limit [20]} upload [^UploadedFile picture]
  (let [file (storage/accept! picture {:max 2000000 :types ["image/png" "image/jpeg"]})
        name (storage/safe-name file)]
    (storage/put! :pictures name (.bytes file))
    (mail/send! {:to "owner@example.com" :subject "A new picture" :html <p>{name}</p> :text name})
    (http/json {:name name :link (storage/signed-url :pictures name 900)} 201)))

(defn ^:public ^{:get "/api/answer"} answer [] {:value (cache/remember :answer 60 (str (System/nanoTime)))})

(defn ^:public ^{:delete "/api/answer"} forget-answer [] (cache/forget! :answer) {:ok true})
```

- `storage/accept!` looks at what the file really is, not at its name. `storage/safe-name` is a random name with the
  right ending. Never use the name that the visitor's computer gave.
- `storage/signed-url` is a link that works for so many seconds, for everybody who has it.
- Mail is sent while the request waits. `mail/queue!` hands it to the [queue](queue-and-schedule.md).
- `(cache/remember key seconds ...)` runs its forms only when nothing is kept. The cache is this process's memory.

S3, R2 and MinIO, and Redis for the cache, are in the server part that comes from Lyn Java. They have no Clojure functions yet
and have not been tried.
