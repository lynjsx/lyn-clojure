// What the server ruled out stays on the server: a condition that reads no state is decided there, and what only the
// other side needs is nowhere in the page. Each case is drawn for a guest and for an admin, and the whole answer is
// searched. In jsdom each case then goes through the states and must show what the server shows for them.
//   node tests/secrets.mjs [case ...]
import { app, ask, check, done, open, same, serve } from './lib.mjs';

const NEXT = '<button on-click={(set! n (if (= n 2) 0 (inc n)))}>next</button>';
const OUT = `<div>{n}<b>{v}</b>${NEXT}</div>`, NO = `<p>no${NEXT}</p>`, YES = `<p>{secret}${NEXT}</p>`;
const M = 'm (state "")';
/** [names of the let, body]. Each must show the secret to an admin for some n */
const CASES = {
  branch: ['', `(if-not admin <p>denied</p> <div>{(if (> n 0) ${YES} ${NO})}</div>)`],
  branchState: ['', `(if (and (> n 0) admin) ${YES} <div>no${NEXT}</div>)`],
  branchBoth: ['', `(cond (= n 0) ${NO} (not admin) ${NO} :else <div>{secret}${NEXT}</div>)`],
  value: [`v (if admin secret "no")`, OUT],
  valueNot: [`v (if (not (not admin)) secret "no")`, OUT],
  valueState: [`v (if (and admin (> n 0)) secret "no")`, OUT],
  valueStateBack: [`v (if (and (> n 0) admin) secret "no")`, OUT],
  valueElse: [`v (if (or (not admin) (= n 0)) "no" secret)`, OUT],
  valueWhen: [`v (or (when (and (pos? n) admin) secret) "no")`, OUT],
  and: ['', `<div>{(if (and admin (> n 0)) ${YES} ${NO})}</div>`],
  andBack: ['', `<div>{(if (and (> n 0) admin) ${YES} ${NO})}</div>`],
  or: ['', `<div>{(if (or (not admin) (= n 0)) ${NO} ${YES})}</div>`],
  orBack: ['', `<div>{(if (or (= n 0) (not admin)) ${NO} ${YES})}</div>`],
  not: ['', `<div>{(if (not (or (not admin) (= n 0))) ${YES} ${NO})}</div>`],
  whenNot: ['', `<div>{(when-not (or (not admin) (= n 0)) <p>{secret}</p>)}${NEXT}</div>`],
  nested: ['', `<div>{(when admin (when (> n 0) <b>{secret}</b>))}${NEXT}</div>`],
  nestedBack: ['', `<div>{(when (> n 0) (when admin <b>{secret}</b>))}${NEXT}</div>`],
  cond: ['', `<div>{(cond (not admin) "no" (> n 0) secret :else "no")}${NEXT}</div>`],
  condBack: ['', `<div>{(cond (= n 0) "no" admin secret :else "no")}${NEXT}</div>`],
  case: ['', `<div>{(case role "admin" (if (> n 0) secret "no") "no")}${NEXT}</div>`],
  caseBack: ['', `<div>{(if (> n 0) (case role "admin" secret "no") "no")}${NEXT}</div>`],
  condp: ['', `<div>{(if (> n 0) (condp = role "admin" secret "no") "no")}${NEXT}</div>`],
  inText: ['', `<div>{(str n " " (if (and admin (> n 0)) secret "no"))}${NEXT}</div>`],
  threaded: ['', `<div>{(-> (if (and admin (> n 0)) secret "no") (str n))}${NEXT}</div>`],
  server: ['', `<div>{(if (> n 0) (or (secret-for admin) "no") "no")}${NEXT}</div>`],
  attribute: ['', `<div><b title={(if (and admin (> n 0)) secret "no")}>x</b>${NEXT}</div>`],
  attributeBack: ['', `<div>{(when (and (> n 0) admin) <b title={secret}>x</b>)}${NEXT}</div>`],
  classes: ['', `<div><b class={["a" (when (and (> n 0) admin) secret)]}>x</b>${NEXT}</div>`],
  always: ['', `<div>{(when admin <b>{secret}{n}</b>)}${NEXT}</div>`],
  handler: [M, `<div>{n}{m}{(when admin <u on-click={(set! m secret)}>s</u>)}${NEXT}</div>`],
  handlerIf: [M, `<div>{n}{m}<u on-click={(when admin (set! m secret))}>s</u>${NEXT}</div>`],
  handlerElse: [M, `<div>{n}{m}<u on-click={(if (or (not admin) (= n 0)) (set! m "no") (set! m secret))}>s</u>${NEXT}</div>`],
  handlerCond: [M, `<div>{n}{m}<u on-click={(cond (not admin) nil (= n 0) (set! m "no") :else (set! m secret))}>s</u>${NEXT}</div>`],
  handlerCase: [M, `<div>{n}{m}<u on-click={(case role "admin" (set! m secret) (set! m "no"))}>s</u>${NEXT}</div>`],
  handlerRow: [M, `<div>{n}{m}{(when (and (>= n 0) admin) <p>{(for [x [1 2]] <u key={x} on-click={(set! m (str secret x))}>t</u>)}</p>)}${NEXT}</div>`],
  handlerFn: [`${M} show (fn [] (when admin (set! m secret)))`, `<div>{n}{m}<u on-click={(show)}>s</u>${NEXT}</div>`],
  handlerLet: [M, `<div>{n}{m}<u on-click={(let [t (if admin secret "no")] (set! m t))}>s</u>${NEXT}</div>`],
  local: [`show (and admin (> n 0))`, `<div>{(if show ${YES} ${NO})}</div>`],
  localNot: [`hide (or (not admin) (= n 0))`, `<div>{(if (not hide) ${YES} ${NO})}</div>`],
  localOfLocal: [`a (and admin (> n 0)) b (not a) c (not b) v (if c secret "no")`, OUT],
  innerLet: ['', `<div>{(let [show (and admin (> n 0)) v (if show secret "no")] <b>{v}</b>)}${NEXT}</div>`],
  chosen: ['', `<div>{(if (if admin (> n 0) false) ${YES} ${NO})}</div>`],
  isTrue: [`show (and admin (> n 0)) v (if (= true show) secret "no")`, OUT],
  role: ['', `<div>{(if (and (= role "admin") (> n 0)) secret "no")}${NEXT}</div>`],
  user: ['', `<div>{(if-let [u user] (str n " " (:name u)) (str n " no"))}${NEXT}</div>`],
  userIf: ['', `<div>{(if (some? user) <p>{n}{(:name user)}</p> <p>{n}no</p>)}${NEXT}</div>`],
  whenLet: ['', `<div>{(when (pos? n) (when-let [{:keys [name]} user] <p>{name}</p>))}${NEXT}</div>`],
  row: ['', `<div>{n}{(when (> n 0) <b>{(:name person)}</b>)}{(if admin secret "no")}${NEXT}</div>`],
  destructured: [`{:keys [name]} person`, `<div>{n}{(when (> n 0) <b>{name}</b>)}{(if admin secret "no")}${NEXT}</div>`],
  list: ['', `<div>{(when (> n 0) (for [x people] <b>{(:name x)}</b>))}{(if admin secret "no")}${NEXT}</div>`],
  child: ['', `<div>{(when (> n 0) <Show text={(if admin secret "no")} />)}${NEXT}</div>`],
  childIf: ['', `<div>{(when (and (> n 0) admin) <Show text={secret} />)}${NEXT}</div>`],
  childState: ['', `<div>{n}{(when admin <Show text={secret} n={n} />)}${NEXT}</div>`],
  childChildren: ['', `<div>{n}<Hold>{(when (and (> n 0) admin) <b>{secret}</b>)}</Hold>${NEXT}</div>`],
  permission: ['', `<div><b permission="see">{secret}{n}</b>${NEXT}</div>`],
  permissionChild: ['', `<div><Show permission="see" text={secret} />${NEXT}</div>`],
  permissionValue: [`see (permitted? "see")`, `<div>{(if (and see (> n 0)) ${YES} ${NO})}</div>`],
  childServer: ['', `<div>{(when (> n 0) <Mine admin={admin} />)}${NEXT}</div>`],
};
const SHOWS_ALWAYS = new Set(['row', 'list', 'destructured']);
const PAGE = (name, [vars, markup]) => `
(defcomponent ^{:page "/${name}"} Case${name[0].toUpperCase() + name.slice(1)} []
  (let [role (page/query "role") admin (= role "admin") secret (str "hush-" "joined")
        user (when admin (auth/login {:id 1 :role "admin"}) {:name "hush-joined" :note "x"}) person {:name "ok" :note "hush-never"} people [person]
        n (state (parse-long (or (page/query "n") "0")))
        ${vars}]
    ${markup}))
`;
const only = process.argv.slice(2);
const names = Object.keys(CASES).filter(n => !only.length || only.includes(n));
const s = await serve(app('secrets', {
  'app/setup.clj': '(ns app.setup (:require [lyn.auth :as auth]))\n(defn configure [_] (auth/permissions-of! (fn [user] (when (= "admin" (:role user)) ["see"]))))\n',
  'ui/pages/cases.lynclj': `
(defn secret-for [admin] (when admin "hush-joined"))
(defcomponent Show [text n] <i>{text}{n}</i>)
(defcomponent Hold [children] <i>{children}</i>)
(defcomponent Mine [admin] (let [s (secret-for admin)] <i>{(or s "no")}</i>))
${names.map(n => PAGE(n, CASES[n])).join('')}`,
}, { bootstrap: 'app/setup.clj' }));
const shown = p => p.bare(p.find('[data-pe-id]'));
await Promise.all(names.map(async name => {
  const guest = [];
  for (const n of [0, 1, 2]) {
    const g = await ask(s, `/${name}?n=${n}`);
    check(g.status === 200 && !g.text.includes('hush'), `${name}: nothing for a guest (n = ${n})`, g.status + ' ' + (g.text.match(/.{0,120}hush.{0,60}/s)?.[0] || g.text.slice(0, 200)));
    guest.push(g);
  }
  for (const role of ['', 'admin']) {
    const p = await open(s, `/${name}?role=${role}&n=0`);
    let seen = false;
    for (const n of [0, 1, 2, 0]) {
      const want = await open(s, `/${name}?role=${role}&n=${n}`);
      const u = p.find('u'); // (what its handler did before is still there)
      if (!u) same(shown(p), shown(want), `${name}: ${role || 'guest'}, n = ${n}`);
      if (u) { await p.click(u); if (/hush-joined/.test(p.find('body > *').textContent)) seen = true; if (want.find('u')) await want.click('u'); same(shown(p), shown(want), `${name}: ${role || 'guest'}, handler, n = ${n}`); }
      if (/hush-joined/.test(shown(p))) seen = true;
      want.close();
      if (p.find('button')) await p.click('button');
    }
    same(p.errors, [], `${name}: no errors for ${role || 'a guest'}`);
    check(!p.html.includes('hush-never'), `${name}: a property that nothing shows isn't in the page`);
    check(seen === (role === 'admin'), `${name}: ${role ? 'an admin sees it' : 'a guest never sees it'}`);
    p.close();
  }
}));
await s.stop();
done(`secrets (${names.length} cases)`);
