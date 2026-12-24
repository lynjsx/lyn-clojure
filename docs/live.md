# Live pages

`(live channel (server-function ...))` is state that is loaded anew when the server says that the channel has news.

```clojure
;; ui/pages/index.lynclj
(ns ui.pages.index)

(def said (atom []))

(defn ^:rpc ^:public last-words [^long n] (vec (take-last n @said)))

(defn ^:rpc ^:public ^{:rate-limit [30]} say [text]
  (let [clean (str/trim text)]
    (when (= clean "") (fail! 422 "Say something."))
    (swap! said conj (subs clean 0 (min 200 (count clean))))
    (channel/notify! :chat)
    nil))

(defcomponent ^{:page "/"} Chat []
  (let [words (live :chat (last-words 20))
        draft (state "")]
    <main>
      <ul>{(for [w words] <li>{w}</li>)}</ul>
      <form on-submit={(do (say draft) (set! draft ""))}>
        <input value={draft} on-input={(set! draft (:value event))} aria-label="Text" />
        <button>Say</button>
      </form>
    </main>))
```

The second argument is a call of an `^:rpc` function: the server runs it for the first drawing, and the browser asks for it
again after `(channel/notify! :chat)`. Its guards go for both.

The browser asks for news every 1.5 seconds while there are any and up to every 10 seconds when it is quiet. One request
is for all channels of a page.

Everybody may follow every channel until `app/setup.clj` names the open ones:
`(channel/allow! "chat" "orders-*")`. What `(channel/notify! channel payload)` sends along can be read by who follows
the channel, so don't put secrets there: the page gets its data from the function, which has guards.
