// Lyn Studio and Lyn Admin: the shared pages, the shape of every answer (tests/studio-api.shapes, from lyn-php's
// docs/studio-api.md), who may ask, what stays hidden, and the generators, whose components are used here.
import { createHash } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { ROOT, app, ask, check, done, open, rpc, run, same, serve } from './lib.mjs';
import { SHAPES, problems } from './shapes.mjs';

// The files that every Lyn port serves: copied from lyn-php, never edited here
const SHARED = {
  'studio.html': '1af507295f019ce5d2013dccbcea52c4df0565350ab44c1b7bfd67b395355c7c',
  'studio-graph.js': '7fa92d536a4584e9d39c6a51505d993c2cf44e47338fc7f1133c532c4e035125',
  'admin.html': 'f9b534977f4673dbffa9e72bfd425f4fba7b3fb0e84acf7d586c30bf368269ec',
  'admin-login.html': '5220f7b6c6574481085bf999c6433bf12d7172de22af5c00d9eecd8f4c4ddc14',
  'admin-forbidden.html': '0bed1b8ecdfe8ff33415ce8d042afc007ca486075eadeed1a5bd02b8ab32e16a',
};
for (const [file, want] of Object.entries(SHARED))
  same(createHash('sha256').update(fs.readFileSync(path.join(ROOT, 'server/resources/dev/lyn/studio/ui', file))).digest('hex'), want, `${file} is the shared file, byte for byte`);

const dir = app('studio', {
  '.env': 'APP_KEY=0123456789abcdef0123456789abcdef\nPAYMENT_SECRET=sk_live_abcdefghijklmnop\nSHORT_TOKEN=abc\nAPP_COLOUR=blue\nDB_URL=postgres://ann:geheim@db/x\n',
  'app/setup.clj': `(ns app.setup
  (:require [lyn.auth :as auth]
            [lyn.db :as db]
            [lyn.queue :as queue]
            [lyn.schedule :as schedule])
  (:import (dev.lyn.service LynService)))

(defn configure [app]
  (auth/sessions! app)
  (db/execute! "CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, name TEXT, email TEXT, role TEXT, password TEXT)")
  (db/execute! "CREATE TABLE IF NOT EXISTS teas (id INTEGER PRIMARY KEY, name TEXT NOT NULL, price REAL, stock INTEGER NOT NULL)")
  (when (zero? (db/count :users))
    (db/execute! "INSERT INTO users VALUES (1, 'Ada', 'ada@example.com', 'admin', 'hash-of-ada'), (2, 'Ben', 'ben@example.com', 'member', 'hash-of-ben')")
    (db/execute! "INSERT INTO teas VALUES (1, 'Assam', 3.9, 10), (2, 'Sencha', 4.5, 8)"))
  (auth/gate! :admin (fn [user] (= "admin" (:role user))))
  (auth/permission! :teas.view "See teas")
  (LynService/register "billing" "https://billing.example.com" "secret-of-billing")
  (queue/job! :letter (fn [{:keys [to]}] (queue/progress! 40 "Writing") (str "sent to " to)))
  (queue/job! :broken {:tries 1} (fn [_] (throw (ex-info "No ink in the printer" {}))))
  (schedule/cron! :clean-up "*/5 * * * *" (fn [] (db/execute! "UPDATE teas SET stock = stock + 1")))
  (schedule/cron! :never "every now and then" (fn []))
  (schedule/cron! :breaks "0 3 * * *" (fn [] (throw (ex-info "no broom" {})))))
`,
  'ui/pages/layout.lynclj': '(ns ui.pages.layout)\n(defcomponent Layout [children] <main>{children}</main>)\n',
  'ui/pages/index.lynclj': `(ns ui.pages.index)

(defn ^:rpc ^:public ^{:rate-limit [100]} order-tickets
  ([quantity] (order-tickets quantity ""))
  ([^long quantity ^String note] (str "Ordered: " quantity)))

(defcomponent Price [amount] <b>{amount}</b>)

(defcomponent ^{:page "/"} Index []
  (let [n (state 1)
        answer (state "")
        basket (context :basket [])]
    <section><Price amount={3} /><button on-click={(set! answer (order-tickets n "x"))}>{answer} {(count basket)}</button></section>))
`,
  'ui/pages/staff.lynclj': '(ns ui.pages.staff)\n(defcomponent ^{:page "/staff"} ^{:auth :admin} Staff [] <p>staff</p>)\n',
  'ui/api/teas.lynclj': `(ns ui.api.teas)

(defn ^{:get "/api/teas/{id}"} ^{:permission "teas.view"} tea [^long id] (db/find :teas id))

(defn ^{:post "/api/keep"} ^:public keep-it [request]
  (cache/put! :report "a slow result" 600)
  (queue/dispatch! :letter {:to "Ben"})
  (queue/dispatch! :broken {})
  (channel/notify! "orders" {:id 7})
  (mail/send! {:to "ben@example.com" :subject "Your tea" :html <p>It is on its way: open-sesame</p> :text "It is on its way: open-sesame"})
  {:ok true})

(defn ^{:post "/api/fail"} ^:public failing []
  (db/query "SELECT name FROM users WHERE password = ?" "hush-hush")
  (throw (ex-info "It broke" {})))

(defn ^{:get "/api/admin/teas"} ^{:auth :admin} ^{:admin {:group "Shop" :type :table :title "Teas"}} admin-teas
  ([] (admin-teas ""))
  ([^String search] {:items (db/query "SELECT * FROM teas WHERE name LIKE ?" (str "%" search "%"))}))

(defn ^{:auth :admin} ^{:admin {:group "Shop" :type :form :title "Restock" :fields {:tea {:options ["1=Assam" "2=Sencha"]}}}} restock
  ([tea] (restock tea 5))
  ([^long tea ^long pieces]
   (when-not (db/find :teas tea) (fail! 404 "There is no such tea."))
   (db/execute! "UPDATE teas SET stock = stock + ? WHERE id = ?" pieces tea)
   {:added pieces}))
`,
  'database/migrations/M20260101000000_add_origin.clj': `(ns database.migrations.M20260101000000-add-origin
  (:require [lyn.db :as db]))

(defn up [] (db/change-table! :teas [[:origin :string :null]]))
(defn down [] (db/execute! "ALTER TABLE teas DROP COLUMN origin"))
`,
}, { bootstrap: 'app/setup.clj', database: 'database/app.sqlite', migrations: 'database/migrations' });
const s = await serve(dir, { env: { LYN_STUDIO_HOSTS: 'studio.test' } });
const API = '/_lyn/studio/api/', X = { 'X-Lyn-Studio': '1', 'Content-Type': 'application/json' };
const fits = (action, r) => { if (r.status === 200) same(problems(r.json, SHAPES[action.split('?')[0]] || [{ word: 'nothing' }]).slice(0, 6), [], `the shape of ${action}`); return r; };
const get = async (action, headers = {}, cookie = '') => fits(action, await ask(s, API + action, { headers: { ...X, ...headers }, cookie }));
const post = async (action, body = {}, cookie = '') => fits(action, await ask(s, API + action, { method: 'POST', headers: X, cookie, body: JSON.stringify(body) }));

// ---- The page, and who may ask
const ui = name => fs.readFileSync(path.join(ROOT, 'server/resources/dev/lyn/studio/ui', name), 'utf8');
const page = await ask(s, '/_lyn/studio');
check(page.text === ui('studio.html').replace('__STUDIO_GRAPH_JS__', () => ui('studio-graph.js')), 'the page is the shared file with the graph script in its place');
same((await ask(s, '/_lyn/studio', { headers: { Host: 'studio.test:99' } })).status, 200, 'a host that LYN_STUDIO_HOSTS names');
for (const [what, headers] of Object.entries({ 'another host': { Host: 'evil.test' }, 'another site': { 'Sec-Fetch-Site': 'cross-site' }, 'the Origin of another site': { Origin: 'https://evil.test' }, 'a proxy': { 'X-Forwarded-For': '9.9.9.9' } }))
  same([(await ask(s, API + 'overview', { headers })).status, (await ask(s, '/_lyn/studio', { headers })).status], [403, 403], `${what} may not read`);
for (const a of ['impersonation/start', 'env/reveal', 'db/query', 'migrations/run', 'queue/work', 'cache/flush', 'profiler/clear', 'ui/add', 'ui/crud', 'ui/install', 'live/send', 'schedules/run', 'mail/clear']) {
  same((await ask(s, API + a, { headers: X })).status, 405, `${a} takes only a POST`);
  same((await ask(s, API + a, { method: 'POST', body: '{}', headers: { 'Content-Type': 'application/json' } })).status, 403, `${a} without X-Lyn-Studio`);
}

// ---- Overview, routes, graph
const o = (await get('overview')).json;
same([o.framework.name, o.framework.id, o.framework.lang, o.framework.fileExt, o.framework.runtime, o.dbDriver, o.dbConnected], ['Lyn Clojure', 'lyn-clojure', 'clojure', '.lynclj', 'Clojure', 'sqlite', true], 'the framework and the app');
check(/^\d+\.\d+\.\d+, Java \d+/.test(o.framework.runtimeVersion), 'the versions', o.framework.runtimeVersion);
same([o.pagesCount, o.endpointsCount, o.serverFunctionsCount, o.componentsCount], [2, 4, 1, 4], 'what the app has');
check(!/public LynNode|\(\) ->|-&gt; \.\.\.\)|php/i.test(JSON.stringify(o.text)), 'no text of another language', JSON.stringify(o.text));
const wanted = [...new Set([...ui('studio.html').matchAll(/\bT\('(\w+)'/g)].map(m => m[1]))];
check(wanted.length > 5 && wanted.every(k => o.text[k] || /^(workflows|traces)/.test(k)), 'every text the page asks for', wanted.filter(k => !o.text[k]));
const env = Object.fromEntries(o.env.map(e => [e.key, e]));
same([env.PAYMENT_SECRET.masked, env.SHORT_TOKEN.masked, env.APP_COLOUR.value, JSON.stringify(o.env).includes('geheim')], [true, true, 'blue', false], 'secrets are hidden');
same((await post('env/reveal', { key: 'PAYMENT_SECRET' })).json, { key: 'PAYMENT_SECRET', value: 'sk_live_abcdefghijklmnop' }, 'and shown on demand');
const routes = (await get('routes')).json;
same(routes.pages.map(p => [p.path, p.component, p.layouts, p.attributes]).sort(), [['/', 'Index', ['Layout'], []], ['/staff', 'Staff', ['Layout'], ['^{:auth "admin"}']]], 'the pages and who guards them');
same(routes.serverFunctions.map(f => [f.function, f.line, f.callers, f.signature, f.params]), [['order-tickets', 3, ['ui/pages/index.lynclj'], '(order-tickets ^long quantity ^String note)',
  [{ name: 'quantity', type: 'long', optional: false }, { name: 'note', type: 'String', optional: true }]]], 'the function that browser code calls');
const graph = (await get('graph')).json;
check(graph.components.find(c => c.name === 'Index')?.renders.some(r => r.component === 'Price' && r.props.includes('amount')), 'the graph: who renders what', graph.components);
same(graph.contexts.map(c => [c.key, c.kind, c.readers]), [['basket', 'client', ['Index']]], 'and what they share');
same((await get('middlewares')).json.routes.find(r => r.target === '/staff')?.protected, true, 'who is protected');
same((await get('services')).json.services.map(x => [x.name, x.url]), [['billing', 'https://billing.example.com/_lyn/rpc']], 'services');
check(!(await get('services')).text.includes('secret-of'), 'without their secret');

// ---- Accounts, database, migrations
const im = await get('impersonation');
check(im.json.accounts.length === 2 && !im.text.includes('hash-of'), 'accounts, without their passwords', im.text);
const ben = await post('impersonation/start', { id: 2 });
same((await ask(s, '/staff', { cookie: ben.cookie })).status, 403, 'as a member');
const ada = await post('impersonation/start', { id: 1 });
same((await ask(s, '/staff', { cookie: ada.cookie })).status, 200, 'as an admin');
same((await post('impersonation/stop', {}, ada.cookie)).json.isImpersonating, false, 'and back');
await get('db/connections');
same((await get('db/tables')).json.tables.find(t => t.name === 'teas')?.rows, 2, 'the tables');
same((await get('db/rows?table=teas&perPage=1&page=2')).json.items.map(t => t.name), ['Sencha'], 'a page of rows');
same((await post('db/query', { sql: 'SELECT name FROM teas ORDER BY id' })).json.rows, [{ name: 'Assam' }, { name: 'Sencha' }], 'a SELECT');
same((await post('db/query', { sql: 'DELETE FROM teas' })).status, 403, 'nothing is written unless allowed');
if ((await get('migrations')).json.migrations[0].status === 'ran') await post('migrations/rollback');
same((await post('migrations/run')).json.migrations.map(m => m.status), ['ran'], 'a migration in Clojure');
same((await post('migrations/rollback')).json.migrations.map(m => m.status), ['pending'], 'and back');

// ---- Queue, cache, live, schedules, mail, profiler
await ask(s, '/api/keep', { method: 'POST', body: '{}', headers: { 'Content-Type': 'application/json' } });
await post('queue/work', { maxJobs: 5 });
const q = (await get('queue')).json;
same([q.failed.length, q.failed[0]?.name], [1, 'broken'], 'a job that failed');
same((await post('queue/forget', { all: true })).json?.stats?.failed, 0, 'and is forgotten');
check(!(await get('cache')).text.includes('a slow result'), 'the names in the cache, never the values');
same((await post('cache/flush')).json, { ok: true }, 'the cache is emptied');
check((await get('live')).json.events.some(e => e.channel === 'orders'), 'live events');
same((await post('live/send', { channel: 'orders', payload: '{"id": 8}' })).json?.ok, true, 'one from Studio');
const tasks = (await get('schedules')).json.tasks;
same(tasks.map(t => [t.name, !!t.problem]), [['clean-up', false], ['never', true], ['breaks', false]], 'what runs when, and what never does');
same((await post('schedules/run', { id: tasks[0].id })).json?.status, 'ran', 'Run now');
const broke = (await post('schedules/run', { id: tasks[2].id })).json;
same([broke?.status, broke?.error], ['failed', 'no broom'], 'one that fails says why');
const mails = (await get('mail')).json.messages;
same(mails.map(m => m.subject), ['Your tea'], 'the mail');
check((await get(`mail/message?id=${mails[0]?.id}`)).text.includes('open-sesame'), 'its text');
same((await post('mail/clear')).json, { ok: true }, 'and it is cleared');
await ask(s, '/api/fail', { method: 'POST', body: '{"password":"hush-hush"}', headers: { 'Content-Type': 'application/json' } });
const prof = await get('profiler');
check(prof.json.entries[0]?.status === 500 && prof.json.entries[0].queryCount === 1 && !prof.text.includes('hush-hush'), 'the profiler: what went wrong, without secrets', prof.text.slice(0, 900));
await get('diagnostics');

// ---- Admin
const A = '/_lyn/admin/api/', H = { 'X-Lyn-Admin': '1', 'Content-Type': 'application/json' };
const admin = (what, body, cookie = '') => ask(s, A + what, body === undefined ? { headers: H, cookie } : { method: 'POST', headers: H, body: JSON.stringify(body), cookie });
const boss = (await admin('dev-login', { id: 1 })).cookie;
const schema = (await admin('schema', undefined, boss)).json;
const panels = Object.fromEntries((schema.items || []).map(i => [i.title, i]));
same([panels.Teas?.type, panels.Restock?.type, panels.Restock?.params.map(p => [p.name, p.required])], ['table', 'form', [['tea', true], ['pieces', false]]], 'Admin: the panels');
same((await admin('invoke', { id: panels.Teas.id, args: { search: 'sen' } }, boss)).json?.result?.items?.map?.(t => t.name), ['Sencha'], 'Admin: a table with a search');
same((await admin('invoke', { id: panels.Restock.id, args: { tea: '2' } }, boss)).json?.result, { added: 5 }, 'Admin: a form');
same((await admin('invoke', { id: panels.Restock.id, args: { tea: '9' } }, boss)).status, 404, 'Admin: a refusal keeps its status');
same((await admin('invoke', { id: panels.Teas.id, args: {} }, ben.cookie)).status, 401, 'Admin: not for a member');
same((await rpc(s, 'restock', [1, 5])).status, 404, 'Admin: a panel without ^:rpc has no address for browsers');
const docs = (await admin('docs', undefined, boss)).json;
check(docs?.sections?.length > 5 && !/public Map|new ArrayList|\.lynj\b|\.lynk\b|@Admin|@Auth|\bfun |mapOf/.test(JSON.stringify(docs)), 'Admin: its documentation', JSON.stringify(docs).slice(0, 200));
await s.stop();

// In production nobody gets Studio, and Admin only when the app opens it
const prod = await serve(dir, { env: { APP_ENV: 'production', APP_KEY: 'a-key-that-only-this-test-knows-' } });
for (const u of ['/_lyn/studio', '/_lyn/studio/api/overview', '/_lyn/admin', '/_lyn/admin/api/schema']) same((await ask(prod, u, { headers: { ...X, ...H } })).status, 404, `production: no ${u}`);
await prod.stop();

// ---- Components to copy, and pages for tables
const kit = app('kit', {
  'app/setup.clj': `(ns app.setup (:require [lyn.db :as db]))
(defn configure [app] (db/execute! "CREATE TABLE IF NOT EXISTS staff (id INTEGER PRIMARY KEY, name TEXT NOT NULL, is_admin INTEGER, password_hash TEXT)"))
`,
  'ui/pages/kit.lynclj': `(ns ui.pages.kit)

(def teas (vec (for [n (range 1 41)] {:id n :name (str "Tea " n) :price (rem (* n 7) 40)})))
(def headings [[:name "Name"] [:price "Price"]])

(defcomponent Kit []
  <main>
    <div id="table"><DataTable rows={teas} columns={headings} per-page={10} title="Teas" /></div>
    <div id="bar"><Pagination page={5} last-page={9} total={173} /></div>
    <div id="long"><VirtualList rows={teas} columns={headings} height={200} /></div>
    <div id="panel"><CrudPanel title="Teas" columns={headings} required={#{:name}} initial={(take 3 teas)} /></div>
  </main>)
`,
}, { bootstrap: 'app/setup.clj', database: 'database/app.sqlite', migrations: 'database/migrations' });
fs.renameSync(path.join(kit, 'ui/pages/kit.lynclj'), path.join(kit, 'kit.txt'));
const said = async (...args) => { const r = await run(args); same(r.code, 0, args.filter(a => a !== kit).join(' ')) || console.log(r.out); return r.out; };
check(/DataTable[\s\S]*CrudPanel/.test(await said('ui:list')), 'ui:list');
await said('ui:add', '--all', kit);
same((await run(['ui:add', 'DataTable', kit])).code, 1, 'a component is not written over');
fs.renameSync(path.join(kit, 'kit.txt'), path.join(kit, 'ui/pages/kit.lynclj'));
await said('ui:crud', 'Book', kit, '--fields=title:string,price:float,pages:int:nullable,notes:text:nullable,sold:bool');
await said('ui:crud', 'Letter', kit, '--virtual', '--fields=subject:string');
await said('migrate', kit);
const staff = await said('ui:crud', 'staff', kit, '--auth');
const source = fs.readFileSync(path.join(kit, 'ui/pages/staff.lynclj'), 'utf8');
check(!/:password_hash|:is_admin/.test(source) && /Left out[^\n]*password_hash/.test(source) && /\^:rpc \^:auth/.test(source), 'a page for a table leaves out secrets and rights', staff);
await said('check', kit);
const k = await serve(kit);
const p = await open(k, '/kit');
const first = () => p.all('#table tbody tr').map(r => r.cells[1]?.textContent);
same([p.status, first().length, p.text('#bar')], [200, 10, 'Showing 81–100 of 173Prev1…34567…9Next'], 'the components on a page');
await p.click(p.all('#table th')[2]);
same(first()[0], 'Tea 40', 'sorted by a number');
await p.click(p.all('#table th')[2]);
same(first()[0], 'Tea 17', 'and the other way round');
await p.type('#table input[type=search]', 'tea 1');
same(first().length, 10, 'a search'); // Tea 1 and 10 to 19: 11 rows on two pages
await p.click(p.all('#table button')[1]);
same(first().length, 1, 'the second page');
await p.click('#table tbody input');
same(p.text('#table .picked'), '1 selected', 'a row is picked');
same(p.all('.virtual-row').length, 18, 'a long list has only the rows that are seen');
const box = p.find('.virtual-rows');
Object.defineProperty(box, 'scrollTop', { value: 800, configurable: true });
box.dispatchEvent(new p.window.Event('scroll'));
await p.idle(30);
same(p.all('.virtual-row')[0].textContent, 'Tea 1525', 'and others when it scrolls');
await p.click('#panel .new');
await p.submit('#panel form');
same(p.text('#panel [role=alert]'), 'Name is required.', 'a form says what is missing');
await p.type('#panel form input', 'Tea 41');
await p.submit('#panel form');
same([p.all('#panel tbody tr').length, p.find('#panel form')], [4, null], 'and adds a record');
same(p.errors, [], 'no error in the kit');
p.close();

const b = await open(k, '/books');
const books = () => b.all('tbody tr').map(r => [...r.cells].slice(0, 6).map(c => c.textContent));
await b.click('.new');
await b.type('form input', 'Emma');
await b.submit('form');
await b.until(() => b.find('form small'), 'what the server says about a field').catch(e => { console.log(b.html ? b.text('main') : '', b.errors); throw e; });
await b.type(b.all('form input')[1], '7.5');
await b.type(b.all('form input')[2], 'x');
await b.submit('form');
await b.until(() => b.all('form small').length === 1 && /integer|number/i.test(b.text('form small')), 'and about another');
await b.type(b.all('form input')[2], '320');
await b.click('form input[type=checkbox]');
await b.submit('form');
await b.until(() => !b.find('form'), 'saved');
same(books(), [['1', 'Emma', '7.5', '320', '', 'yes']], 'a page for a table: a row');
await b.click('.edit');
same(b.all('form input').map(i => i.type === 'checkbox' ? i.checked : i.value), ['Emma', '7.5', '320', true], 'to change it');
await b.type('form textarea', '<i>read</i>');
await b.type(b.all('form input')[2], '');
await b.submit('form');
await b.until(() => !b.find('form'), 'saved again');
same(books(), [['1', 'Emma', '7.5', '', '<i>read</i>', 'yes']], 'changed');
b.window.confirm = () => true;
await b.click('.delete');
await b.until(() => /No rows/.test(b.text('tbody')), 'and gone');
same(b.errors.filter(e => !/422/.test(e)), [], 'no error on the page for a table');
b.close();
const v = await open(k, '/letters');
same([v.status, v.errors], [200, []], 'the page with one long list');
v.close();
same((await rpc(k, 'list-staff', [])).status, 401, '--auth: nobody reads it without a sign-in');
await k.stop();
done('studio');
