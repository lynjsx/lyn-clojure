// The lynclj command: new apps of every kind, check, dev with changes and errors, build, migrations, the queue and the schedule.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { plain, app, serve, open, rpc, ask, run, check, same, done, sleep, TMP, ROOT, LYNCLJ } from './lib.mjs';

const text = f => fs.readFileSync(f, 'utf8');
const until = async (f, ms = 60000) => { for (const t = Date.now(); Date.now() - t < ms;) { if (await f()) return true; await sleep(60); } return false; };
const sqlite = (db, sql) => run([db, sql], { bin: 'sqlite3' });
const page = (name, body, notes = '', before = '') => `(ns ui.pages.${name.toLowerCase()})\n${before}\n(defcomponent ${notes} ${name} []\n${body})\n`;
/** As a browser asks for a page */
const asks = (s, u, cookie = '') => ask(s, u, { cookie, headers: { Accept: 'text/html' } });
const key = 'k3y-'.repeat(4) + 'fjw93hf8wh3fg8ow4hf8w';

// ---- Options ----
for (const [args, says] of [[['nonsense'], /nonsense/], [['serve', '--prot=1'], /--prot/], [['serve', '--port=99999', TMP], /port/i], [['serve', '--port=x', TMP], /port/i], [['new'], /needs a name/], [['check', path.join(TMP, 'nowhere')], /nowhere/],
  [['make:thing', 'x'], /make:page/], [['new', path.join(TMP, 'x'), '--ext=java'], /lynclj or lclj/], [['new', path.join(TMP, 'x'), '--preset=big'], /minimal/], [['check', TMP, 'more'], /more/]]) {
  const r = await run(args);
  check(r.code !== 0 && says.test(r.out), `lynclj ${args.join(' ')}`.replaceAll(TMP, '...'), r.out.slice(0, 300));
}
check(/^lyn-clojure 0\.1\.0 \(Clojure 1\.12\.8/.test((await run(['version'])).out), 'lynclj version');
check(/new <dir>/.test((await run([])).out), 'without a command: help');

// ---- However lynclj is started, it finds the framework: by its name through PATH, and through links to it ----
const outside = fs.mkdtempSync(path.join(os.tmpdir(), 'lynclj path-'));
fs.symlinkSync(LYNCLJ, path.join(outside, 'whole'));
fs.symlinkSync('whole', path.join(outside, 'lynclj'));
for (const [how, bin, PATH] of [['its name', 'lynclj', path.dirname(LYNCLJ)], ['its name, where PATH has a link', 'lynclj', outside], ['a link to a link', path.join(outside, 'lynclj'), '']]) {
  const r = await run(['version'], { bin, cwd: outside, env: { PATH: `${PATH}:${process.env.PATH}` } });
  check(r.code === 0 && /lyn-clojure/.test(r.out), `lynclj started by ${how}`, r.out);
}
fs.rmSync(outside, { recursive: true, force: true });

// ---- lynclj new ----
const fresh = name => { const d = path.join(TMP, name); fs.rmSync(d, { recursive: true, force: true }); return d; };
const keys = new Set();
const presets = ['default', 'minimal', 'api', 'saas'];
await Promise.all([presets.slice(0, 2), presets.slice(2)].map(async some => {
  for (const preset of some) {
    const dir = fresh(`new-${preset}`);
    const made = await run(['new', dir, ...(preset === 'default' ? [] : [`--${preset}`]), ...(preset === 'saas' ? ['--ext=lclj'] : [])]);
    check(made.code === 0, `lynclj new --${preset}`, made.out);
    keys.add(/APP_KEY=(\w{64})/.exec(text(path.join(dir, '.env')))?.[1]);
    same(fs.statSync(path.join(dir, '.env')).mode & 0o777, 0o600, `H-30: only its owner reads .env (${preset})`);
    check(/^\/?\.env$/m.test(text(path.join(dir, '.gitignore'))), `H-34: git leaves .env out (${preset})`);
    const c = await run(['check', dir]);
    check(c.code === 0 && /compiled cleanly/.test(c.out), `lynclj check (${preset})`, c.out);
  }
}));
check(keys.size === 4 && !keys.has(undefined), 'every new app has a key of its own');
check(fs.readdirSync(path.join(TMP, 'new-saas/ui/pages')).every(f => f.endsWith('.lclj')), '--ext=lclj is for every file');
const again = await run(['new', path.join(TMP, 'new-default')]);
check(again.code !== 0 && /empty/.test(again.out), 'a folder with files in it is left alone', again.out);

// ---- A new app: sign up, sign out, sign in ----
for (const preset of ['default', 'saas']) {
  const s = await serve(path.join(TMP, `new-${preset}`));
  const p = await open(s, '/');
  check(p.status === 200 && p.errors.length === 0, `the first page (${preset})`, p.errors);
  const n = p.all('button').find(b => /Clicked/.test(b.textContent));
  await p.click(n); await p.click(n);
  check(/Clicked 2 times/.test(n.textContent), 'its counter counts', n.textContent);
  await p.type('form input', 'Ada');
  await p.submit('form');
  check(/Hello from the server, Ada!/.test(p.text('main')), 'its server function answers', p.text('main'));
  p.close();
  same((await asks(s, '/dashboard')).headers.location, '/login?next=%2Fdashboard', 'the dashboard asks for a sign-in');
  same((await ask(s, '/nothing')).status, 404, 'a page that is not there');
  const bad = await rpc(s, 'sign-up', ['Ada', 'ada@example.com', 'short']);
  same(bad.status, 422, 'a password that is too short');
  const up = await rpc(s, 'sign-up', ['Ada <b>', 'Ada@example.com', 'long enough']);
  same([up.status, up.json?.ok], [200, true], 'an account');
  const home = await ask(s, '/dashboard', { cookie: up.cookie });
  check(home.status === 200 && home.text.includes('Ada &lt;b&gt;') && home.text.includes('ada@example.com'), 'its dashboard', home.text.slice(0, 300));
  check(!/pbkdf2|\$argon/i.test(home.text), 'which has no password hash in it');
  check(/no-cache/.test(home.headers['cache-control']) && /private/.test(home.headers['cache-control']), 'H-39: which no cache keeps');
  same((await rpc(s, 'sign-up', ['Eve', 'ada@example.com', 'long enough'])).status, 422, 'an address only once');
  same((await rpc(s, 'sign-in', ['ada@example.com', 'wrong'])).status, 401, 'a wrong password');
  same((await rpc(s, 'sign-in', ['nobody@example.com', 'wrong'])).json?.error, (await rpc(s, 'sign-in', ['ada@example.com', 'wrong'])).json?.error, 'H-15: the answer doesn\'t tell who has an account');
  // The sign-in page itself, in a browser
  const login = await open(s, '/login');
  await login.type('input[type=email]', 'ada@example.com');
  await login.type('input[type=password]', 'wrong');
  await login.submit('form');
  check(/Invalid email/.test(login.text('main')), 'the sign-in page says what is wrong', login.text('main'));
  await login.type('input[type=password]', 'long enough');
  await login.submit('form');
  check(login.errors.length === 0, 'without an error of its own', login.errors);
  const inside = await open(s, '/dashboard', { jar: login.jar }); // (jsdom loads no other page)
  check(/Hello, Ada <b>/.test(inside.text('main')) && /Dashboard/.test(inside.text('nav')), 'the dashboard after signing in, and the layout knows', inside.text('main'));
  await inside.click(inside.all('button').find(b => /Sign out/.test(b.textContent)));
  same([inside.errors, (await asks(s, '/dashboard', Object.entries(inside.jar).map(x => x.join('=')).join('; '))).status], [[], 302], 'signing out');
  inside.close();
  login.close();
  if (preset === 'default') {
    await rpc(s, 'sign-out', [], { cookie: up.cookie });
    same((await asks(s, '/dashboard', up.cookie)).status, 302, 'H-11: the old cookie is worth nothing after signing out');
  } else {
    const eve = await rpc(s, 'sign-up', ['Eve', 'eve@example.com', 'long enough']);
    same(plain((await rpc(s, 'add-project', ['Secret', 'pro'], { cookie: up.cookie })).json?.result), [{ id: 1, name: 'Secret', plan: 'pro' }], 'a project');
    same(plain((await rpc(s, 'add-project', ['Mine', 'gold'], { cookie: eve.cookie })).json?.result), [{ id: 2, name: 'Mine', plan: 'free' }], 'the projects of others stay theirs');
    same((await rpc(s, 'add-project', ['x', 'pro'])).status, 401, 'and a guest has none');
    same((await rpc(s, 'fetch-projects', [], { cookie: up.cookie })).status, 404, 'what only the server calls has no address');
    const [k, v] = up.cookie.split('=');
    const q = await open(s, '/projects', { jar: { [k]: v } });
    await q.type('main input', 'Second');
    await q.submit('main form');
    same(q.all('.projects li').map(x => x.textContent), ['Second pro', 'Secret pro'], 'the projects page');
    await q.type('main input', '  ');
    await q.submit('main form');
    check(/needs a name/.test(q.text('.problem')) && q.errors.length === 0, 'and what it refuses', q.errors);
    q.close();
  }
  await s.stop();
}
{
  const s = await serve(path.join(TMP, 'new-api'));
  const post = (body, headers = { 'Content-Type': 'application/json' }) => ask(s, '/api/items', { method: 'POST', body, headers });
  same((await ask(s, '/api/health')).json, { ok: true, service: 'lyn-clojure-api' }, 'the API app');
  const { status, json } = await post('{"title":"Tea"}');
  same([status, json?.ok], [201, true], 'something new');
  same((await post('{"title":')).status, 400, 'JSON that isn\'t');
  same((await post('{"title":"x"}')).status, 422, 'a title that is too short');
  same((await ask(s, '/api/items')).json?.items, [{ id: 1, title: 'Tea', status: 'open' }], 'it is in the list');
  same((await ask(s, `/api/items/${json.id}`, { method: 'DELETE' })).json, { ok: true, deleted: 1 }, 'and gone');
  check([400, 404].includes((await ask(s, '/api/items/x', { method: 'DELETE' })).status), 'a route takes only the type it says');
  same((await ask(s, '/api/items', { method: 'PUT' })).status, 405, 'and only its method');
  await s.stop();
}

// ---- lynclj dev: a change, an error, an end to it ----
{
  const view = t => page('Index', `  <h1>${t}</h1>`, '^{:page "/"}');
  const dir = app('dev', { 'ui/pages/index.lynclj': view('First') });
  const file = path.join(dir, 'ui/pages/index.lynclj');
  const s = await serve(dir, { command: 'dev' });
  const get = async () => { try { return await ask(s, '/'); } catch { return { status: 0, text: '' }; } };
  check((await get()).text.includes('First'), 'lynclj dev', (await get()).text.slice(0, 200));
  let since = Date.now();
  fs.writeFileSync(file, view('Second'));
  check(await until(async () => (await get()).text.includes('Second')), 'a change is there without a restart', s.log.slice(-600));
  check(Date.now() - since < 10000, 'soon', `${Date.now() - since} ms`);
  console.log(`  (a change was on the page after ${Date.now() - since} ms)`);
  fs.writeFileSync(file, view('{nobody}'));
  check(await until(async () => /index\.lynclj/.test((await get()).text) && /nobody/.test((await get()).text)), 'an error is on the page, with its place', (await get()).text.slice(0, 400) + s.log.slice(-400));
  fs.writeFileSync(file, view('Third'));
  check(await until(async () => (await get()).text.includes('Third')), 'and gone once it is put right', s.log.slice(-600));
  fs.writeFileSync(path.join(dir, 'ui/pages/other.lclj'), page('Other', '  <h1>Other</h1>'));
  check(await until(async () => { try { return (await ask(s, '/other')).text.includes('Other'); } catch { return false; } }), 'a new page is found', s.log.slice(-600));
  fs.writeFileSync(path.join(dir, 'ui/pages/other.lynclj'), page('Other', '  <h1>Other</h1>'));
  check(await until(async () => /only in their extension/.test((await ask(s, '/other')).text)), 'other.lynclj beside other.lclj is an error that says so', (await ask(s, '/other')).text.slice(0, 300));
  await s.stop();
}

// ---- lynclj build: the folder works by itself, somewhere else, in production ----
const site = app('build', {
  'app/setup.clj': `(ns app.setup
  (:require [lyn.db :as db]
            [lyn.queue :as queue]
            [lyn.schedule :as schedule]))

(defn configure [app]
  (queue/job! :greet (fn [{:keys [who]}] (db/insert! :notes {:text (str "job " who)})))
  (schedule/every-minute! :minutely (fn [] (db/insert! :notes {:text "scheduled"}))))
`,
  'database/migrations/M001_notes.clj': `(ns database.migrations.M001-notes
  (:require [lyn.db :as db]))

(defn up [] (db/create-table! :notes [[:id :id] [:text :string]]))
(defn down [] (db/drop-table! :notes))
`,
  'public/hello.txt': 'hello',
  'public/.hidden': 'hidden',
  'ui/pages/index.lynclj': page('Index', '  (let [n (state 0)]\n    <main><b>{n}</b><button on-click={(set! n (inc n))}>+</button><i>{(secret-of-the-source)}</i></main>)', '^{:page "/"}', `
;; a remark nobody should read
(defn- secret-of-the-source [] (* 6 7))
(defn ^:rpc ^:public ask-for [^String who] (queue/dispatch! :greet {:who who}))
(defn ^:rpc ^:public never [] "x")
(defcomponent Asks []
  (let [x (state "")]
    <p on-click={(set! x (ask-for "Ada"))}>{x}</p>))`),
}, { bootstrap: 'app/setup.clj', database: 'database/app.sqlite', migrations: 'database/migrations', sources: ['ui'], pages: 'ui/pages' });
const db = path.join(site, 'database/app.sqlite');
{
  let r = await run(['migrate:status', site]);
  check(/pending +M001_notes/.test(r.out) && r.code === 0, 'lynclj migrate:status', r.out);
  r = await run(['migrate', site]);
  check(r.code === 0 && /Migrated M001/.test(r.out), 'lynclj migrate', r.out);
  check(/notes/.test((await sqlite(db, '.tables')).out), 'the table is there');
  r = await run(['migrate:rollback', site]);
  check(r.code === 0 && !/notes/.test((await sqlite(db, '.tables')).out), 'lynclj migrate:rollback', r.out);
  await run(['migrate', site]);
  const s = await serve(site, { args: ['--no-worker'] });
  same((await rpc(s, 'ask-for', ['Ada'])).json?.ok, true, 'a job for later');
  same((await rpc(s, 'never')).status, 404, 'what no page calls has no address');
  await s.stop();
  r = await run(['queue:work', site, '--once']);
  check(/job Ada/.test((await sqlite(db, 'select text from notes')).out), 'lynclj queue:work --once', r.out);
  r = await run(['schedule:run', site]);
  check(/scheduled/.test((await sqlite(db, 'select text from notes')).out), 'lynclj schedule:run', r.out);
  // who may use what
  const who = app('who', {
    'ui/who.lynclj': `(ns ui.who)
(defn ^:rpc ^:public open-one [] 1)
(defn ^:rpc ^:auth inside [] 1)
(defn ^:rpc ^{:auth "staff"} staff [] 1)
(defn ^:rpc ^{:permission "items.add"} add [] 1)
(defn ^:rpc ^:auth ^{:permission "items.add"} both [] 1)
(defn ^{:admin {:title "Numbers" :type :stats}} numbers [] {"n" 1})
(defn ^{:get "/feed"} ^:auth feed [] 1)
(defn ^{:post "/all"} ^:public all-of-it [] 1)
(defcomponent Calls []
  (let [n (state 0)]
    <p on-click={(set! n (+ (open-one) (inside) (staff) (add) (both)))}>{n}</p>))`,
    'ui/pages/index.lynclj': page('Index', '  <Calls />', '^{:page "/"}'),
    'ui/pages/secret.lynclj': page('Secret', '  <h1>Hello</h1>', '^{:page "/secret"} ^{:permission "items.see"}'),
  });
  r = await run(['list', who]);
  const list = JSON.parse((await run(['list', who, '--json'])).out);
  for (const [name, may] of [['Index', 'everybody'], ['Secret', 'permission items.see'], ['open-one', 'everybody'], ['inside', 'signed in'], ['staff', 'ability staff'], ['add', 'permission items.add'], ['both', 'signed in, permission items.add'],
    ['numbers', 'Lyn Admin'], ['feed', 'signed in'], ['all-of-it', 'everybody']]) {
    check(new RegExp(` ${name} .* ${may} +\\S+$`, 'm').test(r.out), `lynclj list: ${name} is for ${may}`, r.out);
    same(list.find(x => x.name === name)?.access, may, `and with --json (${name})`);
  }
}
{
  const r = await run(['build', site]);
  check(r.code === 0, 'lynclj build', r.out);
  const twice = fs.readFileSync(path.join(site, 'dist/app.jar'));
  check((await run(['build', site])).code === 0 && twice.equals(fs.readFileSync(path.join(site, 'dist/app.jar'))), 'the same app is the same jar');
  const out = fs.mkdtempSync(path.join(TMP, 'moved '));
  fs.cpSync(path.join(site, 'dist'), out, { recursive: true });
  same(fs.readdirSync(out, { recursive: true }).map(String).sort(), ['app.jar', 'lyn.json', 'public', 'public/hello.txt'], 'the folder has the app and its files, no source, no database, no .env');
  const open2 = fs.mkdtempSync(path.join(TMP, 'open-'));
  await run(['-q', path.join(out, 'app.jar'), '-d', open2], { bin: 'unzip' });
  const inside = fs.readdirSync(open2, { recursive: true }).map(String);
  check(!inside.some(n => /\.(lynclj|lclj|clj|cljc|java)$|^lyn\/compiler/.test(n)), 'nor in the jar, nor a compiler', inside.filter(n => /\.(lynclj|lclj|clj|cljc|java)$|^lyn\/compiler/.test(n)).slice(0, 5));
  const all = inside.filter(n => /^(ui|app|database|META-INF)/.test(n) && fs.statSync(path.join(open2, n)).isFile()).map(n => fs.readFileSync(path.join(open2, n), 'latin1')).join('\n');
  check(!all.includes(ROOT) && !all.includes(os.homedir()) && !all.includes('nobody should read'), 'it names no folder of this computer and has no remark of the source');
  const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin/java') : 'java';
  const jar = (args, env, more = {}) => run(['-jar', path.join(out, 'app.jar'), ...args], { bin: java, cwd: '/', env, ...more });
  const none = await jar(['--port', '1'], { APP_KEY: '' });
  check(none.code !== 0 && /APP_KEY/.test(none.out), 'H-03: production doesn\'t start without APP_KEY', none.out);
  const weak = await jar(['--port', '1'], { APP_KEY: 'secret' });
  check(weak.code !== 0 && /APP_KEY/.test(weak.out), 'H-03: nor with a weak one', weak.out);
  check((await run(['serve', site, '--prod', '--port', '1'], { env: { APP_KEY: '' } })).code !== 0, 'nor does lynclj serve --prod');
  const no = await jar(['nonsense'], { APP_KEY: key });
  check(no.code !== 0 && /Not a command: nonsense/.test(no.out), 'a command that isn\'t one', no.out);
  const m = await jar(['migrate'], { APP_KEY: key });
  check(m.code === 0 && /Migrated M001/.test(m.out), 'the built program does its migrations', m.out);
  const start = path.join(TMP, 'start.sh');
  fs.writeFileSync(start, `#!/bin/sh\nexec "${java}" -jar "${path.join(out, 'app.jar')}" "$@"\n`, { mode: 0o755 });
  const s = await serve(out, { bin: start, cwd: '/', env: { APP_KEY: key } });
  const p = await open(s, '/');
  await p.click('button');
  same([p.status, p.text('b'), p.text('i'), p.errors], [200, '1', '42', []], 'and serves its page, from any folder');
  check(!/hmr/.test(p.html), 'without the tools of development');
  p.close();
  same((await rpc(s, 'ask-for', ['Bo'])).json?.ok, true, 'its functions too');
  check(await until(async () => /job Bo/.test((await sqlite(path.join(out, 'database/app.sqlite'), 'select text from notes')).out), 10000), 'and its queue');
  same((await ask(s, '/hello.txt')).text, 'hello', 'and its files');
  for (const u of ['/.hidden', '/lyn.json', '/app.jar', '/database/app.sqlite', '/../lyn.json', '/%2e%2e/lyn.json', '/_lyn/studio', '/_lyn/studio/api/overview', '/_lyn/hmr']) {
    const { status } = await ask(s, u);
    check([400, 403, 404].includes(status), `H-10: ${u} isn't there in production`, String(status));
  }
  await s.stop();
  const own = await run(['build', site, '--out', site]);
  check(own.code !== 0 && fs.existsSync(path.join(site, 'lyn.json')), 'lynclj build doesn\'t write over the app itself', own.out);
  check((await run(['build', site, '--out', path.join(TMP, 'new-api')])).code !== 0, 'nor over something else');
}

// ---- make:* ----
{
  const dir = app('make', { 'ui/pages/index.lynclj': page('Index', '  <p>x</p>', '^{:page "/"}') }, { migrations: 'database/migrations', database: 'database/app.sqlite' });
  for (const [kind, name] of [['migration', 'create_notes'], ['migration', 'add_done_to_notes'], ['page', 'users/[id]'], ['page', 'about'], ['component', 'Card'], ['endpoint', 'reports'], ['job', 'SendReport'], ['middleware', 'Audit']]) {
    const r = await run([`make:${kind}`, name, dir]);
    check(r.code === 0, `lynclj make:${kind} ${name}`, r.out);
    if (kind === 'migration') await sleep(1100);
  }
  const c = await run(['check', dir]);
  check(c.code === 0, 'which all compile', c.out);
  const m = await run(['migrate', dir]);
  check(m.code === 0 && /create_notes[^]*add_done/.test(m.out), 'and migrate', m.out);
  check((await run(['make:component', 'Card', dir])).code !== 0, 'and aren\'t written twice');
  for (const [kind, name] of [['component', '../Card'], ['page', '../x'], ['page', 'a//b'], ['migration', 'a/b'], ['job', 'x y']]) check((await run([`make:${kind}`, name, dir])).code !== 0, `a name is a name: ${kind} ${name}`);
}

// ---- A component as one file, and back; the cache folder; a library; services ----
{
  const one = app('one', { 'ui/pages/index.lynclj': page('Index', '  <p>x</p>', '^{:page "/"}') });
  const two = app('two', { 'ui/pages/index.lynclj': page('Index', '  <p>x</p>', '^{:page "/"}') });
  let r = await run(['ui:add', 'DataTable', one]);
  check(r.code === 0, 'lynclj ui:add', r.out);
  const file = path.join(TMP, 'table.lyn-ui.json');
  r = await run(['ui:export', path.join(one, 'ui/components/DataTable.lynclj'), '--out', file]);
  check(r.code === 0 && JSON.parse(text(file)), 'lynclj ui:export', r.out);
  r = await run(['ui:install', file, two]);
  check(r.code === 0 && text(path.join(two, 'ui/components/DataTable.lynclj')) === text(path.join(one, 'ui/components/DataTable.lynclj')), 'lynclj ui:install writes the same component', r.out);
  check((await run(['ui:install', file, two])).code !== 0, 'and doesn\'t write over it');
  r = await run(['check', two]);
  check(r.code === 0, 'which compiles there', r.out);
  const cache = path.join(two, '.lyn-cache');
  await (await serve(two)).stop();
  check(fs.existsSync(cache) && fs.readdirSync(cache).length > 0, 'a server fills the cache folder', cache);
  r = await run(['clear', two]);
  check(r.code === 0 && (!fs.existsSync(cache) || fs.readdirSync(cache).length === 0), 'lynclj clear empties it', r.out);
  check((await run(['check', two])).code === 0, 'and the app compiles again');
  const wide = app('wide', { 'ui/pages/index.lynclj': page('Index', '  <p>x</p>', '^{:page "/"}') }, { cache: '.' });
  r = await run(['clear', wide]);
  check(r.code !== 0 && /nothing was deleted/.test(r.out) && fs.existsSync(path.join(wide, 'ui/pages/index.lynclj')), 'and never the app itself');
}
{
  const bin = n => process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', n) : n;
  const lib = fresh('library');
  fs.mkdirSync(path.join(lib, 'greet'), { recursive: true });
  fs.writeFileSync(path.join(lib, 'greet/Greeting.java'), 'package greet; public class Greeting { public static String of(String name) { return "Good day, " + name; } }');
  await run([path.join(lib, 'greet/Greeting.java')], { bin: bin('javac') });
  const jar = path.join(TMP, 'greet.jar');
  await run(['--create', '--file', jar, '-C', lib, 'greet/Greeting.class'], { bin: bin('jar') });
  const dir = app('uses', { 'ui/pages/index.lynclj': page('Index', '  <p>{(Greeting/of "Ada")}</p>', '^{:page "/"}', '(import (greet Greeting))') });
  check((await run(['check', dir])).code !== 0, 'a library that isn\'t given is an error');
  const s = await serve(dir, { env: { LYNCLJ_CLASSPATH: jar } });
  check((await ask(s, '/')).text.includes('Good day, Ada'), 'LYNCLJ_CLASSPATH: a page uses a library');
  await s.stop();
  check((await run(['build', dir], { env: { LYNCLJ_CLASSPATH: jar } })).code === 0, 'and the app is built with it');
  const start = path.join(TMP, 'with-library.sh');
  fs.writeFileSync(start, `#!/bin/sh\ncd "${dir}/dist" && exec "${bin('java')}" -cp "app.jar:${jar}" dev.lyn.clojure.App "$@"\n`, { mode: 0o755 });
  const b = await serve(dir, { bin: start, env: { APP_KEY: key } });
  check((await ask(b, '/')).text.includes('Good day, Ada'), 'and started as the guide says');
  await b.stop();
}
{
  const dir = app('services', {
    'ui/lib/billing.lynclj': `(ns ui.lib.billing)
(defn- pid [] (.pid (java.lang.ProcessHandle/current)))
(defn ^:rpc ^:public ^{:service "billing"} charge [^long cents]
  (when (< cents 1) (fail! 422 "Nothing to pay"))
  (str cents " in " (pid)))
(defn ^:rpc ^:public here [] (str (pid)))
`,
    'ui/pages/index.lynclj': page('Index', '  (let [a (state "")]\n    <p on-click={(set! a (str (charge 5) (here)))}>{a}</p>)', '^{:page "/"}', '(require (quote [ui.lib.billing :refer [charge here]]))'),
  });
  const plan = await run(['split:plan', dir]);
  check(plan.code === 0 && /billing:\s+charge\(\)/.test(plan.out), 'lynclj split:plan', plan.out);
  check((await run(['serve', dir, '--port', '1', '--split=nothing'])).code !== 0, 'a service that isn\'t there');
  const s = await serve(dir, { args: ['--split'], env: { APP_KEY: key } });
  const here = JSON.parse((await rpc(s, 'here')).text).result;
  let paid;
  await until(async () => { paid = await rpc(s, 'charge', [5]); return paid.status === 200; }, 60000);
  const other = /^5 in (\d+)$/.exec(paid.json?.result)?.[1];
  check(other && other !== String(here), '--split: the service answers in a process of its own', `${paid.text} ${here}`);
  same((await rpc(s, 'charge', [0])).status, 422, 'and its errors arrive');
  await s.stop();
  check(await until(() => { try { process.kill(+other, 0); return false; } catch { return true; } }, 10000), 'which ends with the app');
}
done('cli');
