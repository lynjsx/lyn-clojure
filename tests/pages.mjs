// Pages of more than one component: state in rows, handlers as props, context, live values, forms, layouts, navigation,
// and what must never reach the page.
import { app, serve, open, ask, rpc, check, same, sleep, done } from './lib.mjs';

const files = {
  'app/shop.clj': `(ns shop)
(def stock (atom {:tea 3 :cup 5}))
(defn sizes [] ["S" "M" "L"])
`,
  'app/setup.clj': `(ns setup (:require [lyn.live :as live] [lyn.auth :as auth]))
(defn configure [app]
  (live/allow! "stock")
  (auth/gate! :boss (fn [user] (= "boss" (:role user)))))
`,
  'ui/lib/bits.lynclj': `(ns ui.lib.bits)
(defn ^:shared price [cents] (str "$" (format "%.2f" (/ cents 100.0))))
(defcomponent Badge [text] <b class="badge">{text}</b>)
(defcomponent Row [{:keys [item on-pick picked] :or {picked nil}}]
  (let [open (state false) n (state (:n item))]
    <li class={(when (= picked (:id item)) "picked")}>
      <button class="open" on-click={(set! open (not open))}>{(:name item)}</button>
      <button class="add" on-click={(set! n (inc n))}>{n}</button>
      <button class="pick" on-click={(on-pick (:id item))}>pick</button>
      {(when open <i>{(:name item)} costs {(price (* n 150))}</i>)}
    </li>))
(defcomponent Panel [{:keys [title children]}] <section><h2>{title}</h2>{children}</section>)
(defcomponent CartCount [] (let [cart (context :cart [])] <span class="count">{(count cart)}</span>))
(defcomponent CartAdd [name] (let [cart (context :cart [])] <button class="cart" on-click={(set! cart (conj cart name))}>add {name}</button>))
`,
  'ui/pages/layout.lynclj': `(ns ui.pages.layout (:require [ui.lib.bits]))
(defcomponent Layout [children]
  <html lang="en"><head><title>Shop</title></head><body><nav><a href="/">home</a> <a href="/two">two</a> <CartCount /></nav><div id="page">{children}</div></body></html>)
`,
  'ui/pages/not_found.lynclj': `(ns ui.pages.not-found)
(defcomponent NotFound [] <main id="missing">Nothing at {(page/path)}</main>)
`,
  'ui/pages/index.lynclj': `(ns ui.pages.index (:require [shop :refer [sizes]] [ui.lib.bits :refer [price]] [clojure.string :as string]))
(def LIMIT 4)
(defcomponent ^{:page "/"} Home []
  (let [picked (state nil)
        order (state [2 1])
        items (state [{:id 1 :name "Tea" :n 1} {:id 2 :name "Cup" :n 2}])
        by-id (into {} (map (juxt :id identity) items))
        pick (fn [id] (set! picked id))
        shown (map by-id order)
        wide (> (count items) 2)]
    <main>
      <p id="picked">{(if picked <span>picked {(:name (by-id picked))}</span> "nothing picked")}</p>
      <ul>{(for [item shown] <Row key={(:id item)} item={item} on-pick={pick} picked={picked} />)}</ul>
      <button id="turn" on-click={(set! order (vec (reverse order)))}>turn</button>
      <button id="more" on-click={(set! items (conj items {:id 3 :name "Pot" :n 0})) (set! order (conj order 3))}>more</button>
      <Panel title={(str "Panel " (count items))}><em>{(count items)} of {LIMIT}</em><Badge text={(str picked)} /></Panel>
      <p id="sizes">{(for [s (sizes)] <button key={s} on-click={(set! picked (if (= s "S") 1 2))}>{s}</button>)}</p>
      <CartAdd name="Tea" /><CartAdd name="Cup" />
      {(when wide <strong>wide</strong>)}
      <p id="cents">{(price (* 100 (count items)))}</p>
    </main>))
`,
  'ui/pages/two.lynclj': `(ns ui.pages.two)
(defonce orders (atom ["first"]))
(defn ^:rpc ^:public list-orders [] @orders)
(defn ^:rpc ^:public add-order [^String title]
  (when (str/blank? title) (fail! 422 "A title, please"))
  (swap! orders conj title) (channel/notify! "stock") title)
(defn ^:rpc ^{:permission "boss"} fire [^long id] id)
(defn plain-server-function [] "x")
(defcomponent ^{:page "/two"} Two [request]
  (page/title! "Second")
  (let [title (state "") error (state nil) busy (state false)
        all (live "stock" (list-orders))
        n (state 0)
        double (fn [x] (* 2 x))
        label (str "n is " (double n))
        save (fn []
               (set! busy true)
               (try
                 (add-order title)
                 (set! title "") (set! error nil)
                 (catch Exception e (set! error (ex-message e)))
                 (finally (set! busy false))))]
    <main>
      <form on-submit={(save)}><input name="title" value={title} on-input={(set! title (:value event))} /><button disabled={busy}>Save</button></form>
      {(when error <p id="error">{error}</p>)}
      <ol>{(for [o all] <li key={o}>{o}</li>)}</ol>
      <button id="n" on-click={(dotimes [i 3] (set! n (+ n i)))}>{label}</button>
      <input id="key" on-key-down={(fn [{:keys [key shift]}] (when (= key "Enter") (set! n (if shift -1 100))))} />
      <input id="box" type="checkbox" checked={(= n 100)} on-change={(set! n (if (:checked event) 100 0))} />
      <select id="sel" value={(str n)} on-change={(set! n (parse-long (:value event)))}><option>0</option><option>1</option><option>100</option></select>
      <button id="log" on-click={(doseq [x (range 3)] (set! error (str error x)))}>log</button>
      <p id="twice">{(let [mark <i class={(str "m" n)}>{n}</i>] (if (even? n) <span>{mark}{mark}</span> [mark mark mark]))}</p>
      <button id="throw" on-click={(set! n (/ 1 0))}>throw</button>
    </main>))
`,
  'ui/pages/orders/[id].lynclj': `(ns ui.pages.orders.by-id)
(defcomponent OrderPage [id] <main>Order <b>{id}</b> {(page/query :tab "none")}</main>)
`,
  'ui/pages/secrets.lynclj': `(ns ui.pages.secrets)
(def TOKEN "tok-top-secret")
(defn account [admin] {:id 1 :name "Ada" :salary 98765 :note "for-the-boss" :phone "555-0100" :password_hash "h4sh"})
(defcomponent ^{:page "/secrets"} Secrets []
  (let [admin (= "1" (page/query :admin))
        user (account admin)
        open (state false)
        note (str "The note is " (:note user))]
    <main>
      <button id="t" on-click={(set! open (not open))}>{(if open "close" "open")}</button>
      <p>{(:name user)}</p>
      {(when (and admin open) <p id="salary">{(:salary user)}</p>)}
      {(when open (when admin <p id="note">{note}</p>))}
      {(if admin (when open <p id="phone">{(:phone user)}</p>) <p>no phone</p>)}
      {(cond (not admin) nil open <p id="tok">{TOKEN}</p>)}
      <button id="set" on-click={(when admin (set! open (boolean (:phone user))))} >set</button>
    </main>))
`,
  'ui/lib/tree.lynclj': `(ns ui.lib.tree)
(defcomponent Node [{:keys [node depth on-pick] :or {depth 0}}]
  (let [open (state (< depth 1))]
    <li data-depth={depth}>
      <button class="t" on-click={(set! open (not open))}>{(if open "-" "+")}</button>
      <button class="n" on-click={(on-pick (:name node))}>{(:name node)}</button>
      {(when (and open (seq (:children node)))
         <ul>{(for [c (:children node)] <Node key={(:name c)} node={c} depth={(inc depth)} on-pick={on-pick} />)}</ul>)}
    </li>))
`,
  'ui/pages/tree.lynclj': `(ns ui.pages.tree (:require [ui.lib.tree :refer [Node]]))
(def data {:name "root" :children [{:name "a" :children [{:name "a1"} {:name "a2"}]} {:name "b"}]})
(defcomponent ^{:page "/tree"} Tree []
  (let [picked (state [])] <main><ul><Node node={data} on-pick={(fn [n] (set! picked (conj picked n)))} /></ul><p id="picked">{(str/join " " picked)}</p></main>))
`,
  'ui/pages/sorted.lynclj': `(ns ui.pages.sorted)
(defn ^:rpc ^:public kind [x] (str (sorted? x) (vec x)))
(defcomponent ^{:page "/sorted"} Sorted []
  (let [s (state (sorted-set "tea" "cup" "pot"))
        m (state (into (sorted-map) (zipmap (range 20 0 -2) (range))))
        said (state "")
        nothing (call "/api/check" {:method :post :lazy true})]
    <main>
      <textarea id="area" on-input={(set! s (conj s (:value event)))}>{(count s)} words: {(first s)}</textarea>
      <p id="s">{(str/join " " s)}</p><p id="m">{(str/join " " (keys m))}</p>
      <button id="go" on-click={(set! m (assoc m 5 0)) (set! s (disj (conj s "box") "tea")) (set! said (kind s)) (call! nothing {:n 0})}>go</button>
      <p id="said">{said}</p><p id="problems">{(:n (:errors nothing))}</p>
    </main>))
`,
  'ui/pages/address.lynclj': `(ns ui.pages.address)
(defcomponent ^{:page "/address"} Address []
  (let [id (state 7)
        order (call (str "/api/orders/" id "?tab=" (page/query :tab "a")))
        saved (call "/api/orders" {:method :post :lazy true :body {:id id :to-send [1 2]}})
        lost (call "/api/orders/none" {:lazy true})
        sum (count (:kind (:data order)))
        file (call "/api/file" {:method :post :lazy true})
        answer (state nil)]
    <main>
      <input id="file" type="file" on-change={(call! file {:text "a note" :paper (:file event)})} />
      <p id="got">{(pr-str (or (:data file) (:error file)))} {(:progress file)}</p>
      <p id="order">{(name (:status order))}: {(when-let [o (:data order)] (str (:id o) (:tab o) (:kind o) sum))}</p>
      <button id="again" on-click={(set! id 8) (call! order)}>again</button>
      <p id="saved">{(name (:status saved))} {(:code saved)} {(pr-str (:data saved))}</p>
      <button id="save" on-click={(call! saved)}>save</button>
      <button id="other" on-click={(set! answer (get-in (call! saved {:name "Tea" :kind :green :list #{1}}) [:got :name]))}>other</button>
      <p id="answer">{answer}</p>
      <button id="lose" on-click={(call! lost)}>lose</button>
      <p id="lost">{(name (:status lost))} {(:code lost)} {(if (:error lost) "error" "no error")} {(str (:loading lost))}</p>
    </main>))
`,
  'ui/api/orders.lynclj': `(ns ui.api.orders)
(defn ^{:get "/api/orders/{id}"} ^:public show-order [^long id request] {:id id :tab (http/query request :tab) :kind :order})
(defn ^{:post "/api/orders"} ^:public create-order [request] (http/json {:got (http/body request)} 201))
(defn ^{:post "/api/file"} ^:public take-file [^String text ^UploadedFile paper] {:text text :size (alength (.bytes paper)) :first (first (.bytes paper))})
(defn ^{:post "/api/check"} ^:public checked [^long n] (validate {:n n} {:n "min:1"}) n)
(defn ^{:get "/api/boss"} ^{:permission "boss"} boss-only [] {:ok true})
`,
};
const s = await serve(app('pages', files), { command: 'dev' });
{
  const p = await open(s, '/');
  same(p.status, 200, 'the page is there'); if (p.status !== 200) { console.log(p.text('body')); }
  same(p.all('li .open').map(e => e.textContent), ['Cup', 'Tea'], 'rows in their order');
  await p.click(p.all('li .add')[0]); await p.click(p.all('li .open')[0]);
  same(p.text('li i'), 'Cup costs $4.50', 'state of a row, and a shared function');
  await p.click('#turn');
  same(p.all('li .open').map(e => e.textContent), ['Tea', 'Cup'], 'the rows change places');
  same(p.all('li')[1].querySelector('i')?.textContent, 'Cup costs $4.50', 'and keep their state');
  await p.click(p.all('li .pick')[0]);
  same(p.text('#picked'), 'picked Tea', 'a handler that is handed on');
  same(p.all('li')[0].className, 'picked', 'the row knows it');
  same(p.text('.badge'), '1', 'a component in markup that moves');
  await p.click('#more');
  same(p.all('li').length, 3, 'two states in one handler');
  same(p.text('section h2'), 'Panel 3', 'a prop that moves'); same(p.text('section em'), '3 of 4', 'children that move');
  same(p.text('strong'), 'wide', 'what follows from state'); same(p.text('#cents'), '$3.00', 'a shared function in markup');
  await p.click(p.all('#sizes button')[1]);
  same(p.text('#picked'), 'picked Cup', 'a handler in a row that the server draws');
  await p.click('.cart'); await p.click(p.all('.cart')[1]);
  same(p.text('.count'), '2', 'context reaches the layout');
  await p.click(p.all('nav a')[1]); await p.until(() => p.find('ol'), 'the second page');
  same([p.document.title, p.text('.count')], ['Second', '2'], 'navigation keeps the context');
  same(p.errors, [], 'no errors in the browser');
  p.close();
}
{
  const p = await open(s, '/two');
  same(p.document.title, 'Second', 'page/title!');
  same(p.text('ol'), 'first', 'live has its first answer from the server');
  await p.submit('form');
  same(p.text('#error'), 'A title, please', 'an error of a server function');
  await p.type('form input', 'second'); await p.submit('form');
  same([p.find('form input').value, p.find('#error'), p.find('form button').disabled], ['', null, false], 'saved');
  await p.click('#n'); await p.click('#n');
  same(p.text('#n'), 'n is 12', 'a loop in a handler sees the state it has set');
  p.find('#key').dispatchEvent(new p.window.KeyboardEvent('keydown', { key: 'Enter', bubbles: true })); await p.idle();
  same([p.text('#n'), p.find('#box').checked, p.find('#sel').value], ['n is 200', true, '100'], 'keys, checkbox and select follow');
  p.find('#box').click(); await p.idle(); same(p.text('#n'), 'n is 0', 'a checkbox');
  await p.type('#sel', '1'); same(p.text('#n'), 'n is 2', 'a select');
  same(p.text('#twice'), '111', 'markup with a name stands in several places');
  await p.type('#sel', '100'); same([p.text('#twice'), p.all('#twice .m100').length], ['100100', 2], 'and changes in all of them');
  await p.type('#sel', '1'); same(p.text('#twice'), '111', 'and back');
  await p.click('#log'); same(p.text('#error'), '012', 'doseq in a handler');
  await p.click('#throw');
  same(p.text('#n'), 'n is 2', 'an exception in a handler leaves the page as it was');
  check(p.errors.some(e => /Divide by zero/.test(e)), 'and is told in the console', p.errors);
  p.close();
}
for (const [admin, there] of [['0', false], ['1', true]]) {
  const p = await open(s, '/secrets?admin=' + admin);
  const has = x => p.html.includes(x);
  if (p.status !== 200) check(false, 'secrets', p.text('body'));
  same([has('98765'), has('for-the-boss'), has('555-0100'), has('tok-top-secret'), has('h4sh')], [there, there, there, there, false], `what admin=${admin} finds in the page`);
  await p.click('#t');
  same(['#salary', '#note', '#phone', '#tok'].map(q => p.find(q)?.textContent ?? null), there ? ['98765', 'The note is for-the-boss', '555-0100', 'tok-top-secret'] : [null, null, null, null], `what admin=${admin} sees`);
  same(p.errors, [], `no errors for admin=${admin}`);
  p.close();
}
{
  same((await ask(s, '/orders/12?tab=x')).text.match(/<main.*<\/main>/)[0].replace(/<!--.*?-->/g, ''), '<main>Order <b>12</b> x</main>', 'a page with a parameter');
  const r = await ask(s, '/nowhere/%3Cb%3E');
  same(r.status, 404, 'a page that is missing'); check(r.text.includes('id="missing"') && r.text.includes('Nothing at /nowhere/&lt;b&gt;'), 'draws not_found', r.text.slice(0, 900));
  same((await ask(s, '/api/orders/5?tab=q')).json, { id: 5, tab: 'q', kind: 'order' }, 'an endpoint');
  same((await ask(s, '/api/orders/x')).status, 400, 'a parameter of another kind');
  const c = await ask(s, '/api/orders', { method: 'POST', body: '{"a":[1,2]}', headers: { 'Content-Type': 'application/json', Origin: s.base } });
  same([c.status, c.json], [201, { got: { a: [1, 2] } }], 'a POST');
  same((await ask(s, '/api/boss')).status === 200, false, 'an endpoint for somebody else');
  same((await rpc(s, 'fire', [1])).status === 200, false, 'a server function for somebody else');
  same((await rpc(s, 'plain-server-function', [])).status, 404, 'a function without ^:rpc is not there');
}
{
  const drawn = (await ask(s, '/address?tab=q')).text;
  check(drawn.includes('idle') && !drawn.includes('order7'), 'the server draws a call that hasn\'t been asked', drawn.slice(0, 600));
  const p = await open(s, '/address?tab=q'); await sleep(300);
  same(p.text('#order'), 'success: 7qorder5', 'the page asks the address, and what is computed from the answer follows');
  same([p.text('#saved'), p.text('#lost')], ['idle 0 nil', 'idle 0 no error false'], 'a lazy one waits');
  await p.click('#again'); await sleep(200); same(p.text('#order'), 'success: 8qorder5', 'call! asks again, with the state of now');
  await p.click('#save'); await sleep(200); same(p.text('#saved'), 'success 201 {:got {:id 8, :to-send [1 2]}}', 'a body of its own, and JSON back as data');
  await p.click('#other'); await sleep(200); same([p.text('#saved'), p.text('#answer')], ['success 201 {:got {:name "Tea", :kind "green", :list [1]}}', 'Tea'], 'call! sends another body and gives the answer');
  await p.click('#lose'); await sleep(200); same(p.text('#lost'), 'error 400 error false', 'what the address refuses is state too');
  const input = p.find('#file');
  Object.defineProperty(input, 'files', { value: [new p.window.File(['hello'], 'a.txt', { type: 'text/plain' })] });
  input.dispatchEvent(new p.window.Event('change', { bubbles: true })); await sleep(300);
  same(p.text('#got'), '{:text "a note", :size 5, :first 104} 100', 'a file that somebody chose is sent as a file');
  same(p.errors.filter(e => !/expected a valid long/.test(e)), [], 'without an error on the way');
}
{
  const p = await open(s, '/sorted');
  same([p.text('#s'), p.text('#m'), p.find('#area').value], ['cup pot tea', '2 4 6 8 10 12 14 16 18 20', '3 words: cup'], 'sorted collections, and text with state in a textarea');
  await p.click('#go'); await sleep(200);
  same([p.text('#s'), p.text('#m'), p.find('#area').value], ['box cup pot', '2 4 5 6 8 10 12 14 16 18 20', '3 words: box'], 'they stay sorted when the page changes them');
  same(p.text('#said'), 'true["box" "cup" "pot"]', 'and when they go to the server');
  check(/1/.test(p.text('#problems')) && !p.text('#problems').startsWith('['), 'the problems of a field are one text', p.text('#problems'));
}
{
  const p = await open(s, '/tree');
  await p.click(p.all('.t')[1]);
  same(p.all('li').map(e => e.dataset.depth), ['0', '1', '2', '2', '1'], 'a component that draws itself');
  await p.click(p.all('.n')[3]); await p.click(p.all('.n')[0]);
  same(p.text('#picked'), 'a2 root', 'a handler that is handed on by its name');
}
await s.stop();
done('pages');
