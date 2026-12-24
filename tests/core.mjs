// The first page end to end: drawn by the server, alive in the browser (jsdom), with a server function.
import { app, serve, open, ask, rpc, check, same, done } from './lib.mjs';

export const TICKETS = `(ns ui.pages.index)

(def items [{:id 1 :name "Concert"} {:id 2 :name "Play"}])

(defn ^:rpc ^:public order-tickets
  "Takes the order."
  [^long quantity]
  (str "Thank you: " quantity (if (= quantity 1) " ticket" " tickets") " are yours."))

(defcomponent ^{:page "/"} Tickets []
  (let [quantity (state 2)
        answer (state "")
        label (if (> quantity 1) "tickets" "ticket")]
    <main>
      <b>{quantity}</b> {label}
      <button id="more" on-click={(set! quantity (inc quantity))}>more</button>
      <button id="less" on-click={(set! quantity (dec quantity))}>less</button>
      <input value={answer} on-input={(set! answer (:value event))} />
      <button id="order" on-click={(set! answer (order-tickets quantity))}>Order</button>
      {(when (not= answer "") <p>{answer}</p>)}
      <ul>{(for [{:keys [id name]} items] <li key={id}>{name}</li>)}</ul>
    </main>))
`;

const s = await serve(app('tickets', { 'ui/pages/index.lynclj': TICKETS }), { command: 'dev' });
{
  const p = await open(s, '/');
  same(p.status, 200, 'the page is there');
  check(p.html.includes('<li>Concert</li>'), 'the server draws the list', p.html);
  same(p.text('main b'), '2', 'the state on the page');
  check(p.text('main').includes('2 tickets'), 'and what follows from it', p.text('main'));
  await p.click('#more');
  same(p.text('main b'), '3', 'a click changes the state');
  await p.click('#less'); await p.click('#less');
  check(p.text('main').includes('1 ticket') && !p.text('main').includes('tickets'), 'the derived value follows', p.text('main'));
  await p.click('#order');
  same(p.text('main p'), 'Thank you: 1 ticket are yours.', 'a server function answers a handler');
  same(p.find('input').value, 'Thank you: 1 ticket are yours.', 'the field shows it too');
  await p.type('input', '~:x <b>');
  same(p.text('main p'), '~:x <b>', 'what is typed is text, whatever it looks like');
  await p.type('input', '');
  same(p.find('main p'), null, 'the paragraph goes with the text');
  same(p.errors, [], 'no errors in the browser');
  p.close();
}
{
  const r = await rpc(s, 'order-tickets', [5]);
  same(r.json, { ok: true, result: 'Thank you: 5 tickets are yours.' }, 'the function by itself');
  same((await rpc(s, 'order-tickets', ['x'])).status, 400, 'an argument of another type is refused');
  same((await rpc(s, 'order-tickets', [])).status, 400, 'a missing argument is refused');
  same((await rpc(s, 'nothing', [])).status, 404, 'no such function');
  same((await ask(s, '/nowhere')).status, 404, 'no such page');
}
await s.stop();
done('core');
