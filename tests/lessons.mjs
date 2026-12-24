// What went wrong in other ports of Lyn before, and what an app's own mistakes do to the server: the numbers are those of
// their list of lessons.
import fs from 'node:fs';
import path from 'node:path';
import { app, serve, open, rpc, ask, run, check, same, done, sleep, stopAll, plain } from './lib.mjs';

const said = async (name, code, more = {}) => { const r = await run(['check', app(name, { 'ui/pages/index.lynclj': code, ...more })]); return { ok: r.code === 0, out: r.out }; };

const PAGE = `(ns ui.pages.index)

(def rows (atom [{:id 9007199254740992 :name "even"} {:id 9007199254740993 :name "odd"} {:id -5 :name "minus"}]))
(defn ^:rpc ^:public drop-row [^long id]
  (when-not (some #(= id (:id %)) @rows) (fail! 404 "gone"))
  (swap! rows (fn [all] (vec (remove #(= id (:id %)) all)))))

(defn ^:rpc ^:public boom [n]
  (let [parts [1 2 3]]
    (nth parts
         (+ n 7))))
(defn ^:rpc ^:public deep [n] (+ 1 (deep (inc n))))
(defn ^:rpc ^:public asserted [n] (assert (string? n) "a text is needed") n)
(defn ^:rpc ^:public lazy [n] (map #(/ n %) [2 1 0]))
(defn ^:rpc ^:public endless-list [] (range))
(defn ^:rpc ^:public kinds [x] [x (/ 1 3) #{:a} 'sym \\c 1.0 nil])
(defn ^:rpc ^:public a-class [] (class 1))
(defn ^:rpc ^:public a-date [] (java.time.LocalDate/of 2026 1 2))
(defn ^:rpc ^:public echo [x] x)
(defn ^:rpc ^:public of-text [] "a \\u2028 </script> \\ud83d\\ude00")

(defcomponent Home []
  (let [all (state @rows)
        n (state 1)
        text (state "")
        found (state ["start"])
        got (state nil)
        marks "a\\u0001{5}\\u0002b"]
    <main>
      <ul>{(for [r all] <li key={(:id r)}><u on-click={(set! all (drop-row (:id r)))}>{(:id r)} {(:name r)}</u></li>)}</ul>
      <p id="note">{n #_(the number)}{" "}{text ; what was typed
        }</p>
      <p id="mixed">{n} of {(count all)} <input value={text} on-input={(set! text (:value event))} /></p>
      <button on-click={(do (set! n (inc n)) (set! found (conj found (str marks n))))}>more</button>
      <p id="marks">{(str/join "|" found)}</p>
      <b id="far">{(count (apply str (repeat n "ab")))}</b>
      <i title={(str "\\"\\u0301<x>\\" " n)}>q</i>
      <s id="boom" on-click={(set! n (boom n))}>boom</s>
      <a id="echo" on-click={(set! got (echo {:k :v "s" #{1 2} 3 [nil true 1.5]}))}>{(pr-str got)}</a>
      <em on-click={(do (deep 1) (asserted 1) (lazy 1) (endless-list) (kinds 1) (a-class) (a-date) (of-text))}>all</em>
    </main>))
`;

async function browser() {
  const s = await serve(app('page', { 'ui/pages/index.lynclj': PAGE, 'ui/pages/endless.lynclj': '(defcomponent Endless [] <p>{(for [n (range)] <b>{n}</b>)}</p>)\n' }));
  const p = await open(s, '/');
  same(p.all('li u').map(e => e.textContent), ['9007199254740992 even', '9007199254740993 odd', '-5 minus'], '353: whole numbers beyond 2^53 are drawn as they are');
  await p.click(p.all('li u')[1]);
  same(p.all('li u').map(e => e.textContent), ['9007199254740992 even', '-5 minus'], '331: the row that was clicked is the one that goes');
  await p.click(p.all('li u')[1]);
  same(p.all('li u').length, 1, '362: a negative id is a row like others');
  p.find('#mixed input').value = 'typed';
  p.find('#mixed input').dispatchEvent(new p.window.Event('input', { bubbles: true }));
  await p.idle();
  const field = p.find('#mixed input');
  await p.click('button');
  same([p.text('#note'), p.text('#far'), p.find('#mixed input') === field, field.value], ['2 typed', '4', true, 'typed'], '337, 125: a comment at the end of { }, a field after mixed text');
  same(p.text('#marks'), 'start|a\u0001{5}\u0002b2', '335: signs that the compiler uses itself');
  const other = await open(s, '/');
  same(other.find('i').getAttribute('title'), '"\u0301<x>" 1', '291: a quote with a mark on it');
  same(p.find('i').getAttribute('title'), '"\u0301<x>" 2', '291: and in the browser');
  await p.click('#echo');
  same(p.text('#echo'), '{:k :v, "s" #{1 2}, 3 [nil true 1.5]}', 'keywords, sets and keys of any kind come back as they went');
  same(p.errors, [], 'no errors on the page');
  other.close();
  p.close();

  // Mistakes of the app end their request, and only that
  const fails = async (fn, args, re, what) => { const r = await rpc(s, fn, args); check(r.status === 500 && re.test(r.text), what, r.status + ' ' + r.text.slice(0, 300)); };
  await fails('boom', [1], /ui\/pages\/index\.lynclj:1[01]/, '157: an error names the line of the file');
  check(await s.logged(/ui\/pages\/index\.lynclj:1[01]/), '157: in the log too', s.log);
  await fails('asserted', [1], /a text is needed/, 'an assertion that fails');
  await fails('lazy', [1], /Divide by zero/, 'an error that comes only when a lazy answer is written');
  await fails('deep', [1], /StackOverflow|nested too deeply|too deep/i, 'a function that calls itself for ever');
  const kinds = plain((await rpc(s, 'kinds', [5])).json);
  check(JSON.stringify(kinds).includes('sym'), 'values of every kind have an answer', kinds);
  await fails('a-class', [], /java\.lang\.Class has no counterpart in the browser/, 'and a value that means nothing there is an error');
  await fails('a-date', [], /a date \(LocalDate\)[^]*make it text/, 'a date too: it says what to do');
  const t = await rpc(s, 'of-text');
  check(t.status === 200 && t.json !== undefined, 'text with signs that end lines in JavaScript', t.text);
  const [endless, still] = await Promise.all([rpc(s, 'endless-list'), ask(s, '/')]);
  check(endless.status === 500 && /too (long|large|many|big)/i.test(endless.text), 'an endless list as an answer is an error', endless.status + ' ' + endless.text.slice(0, 300));
  same(still.status, 200, 'and others are served meanwhile');
  const drawn = await ask(s, '/endless');
  check(drawn.status === 500 && /more than a million/.test(drawn.text), 'an endless list on a page is an error', drawn.status + ' ' + drawn.text.slice(0, 300));
  same((await ask(s, '/')).status, 200, 'the server goes on');
  await s.stop();
}

/** 157, 203: every form that throws names its own line, before, in and behind markup of several lines */
async function lines() {
  const body = `(ns ui.pages.index)
;; each place throws for itself
(defcomponent Part [text]
  (let [p (if (= (page/query "at") "4") (throw (ex-info "stop" {})) text)] <u>{p}</u>))
(defcomponent Home []
  (let [at (parse-long (or (page/query "at") "0"))
        ;; the page
        a (when (= at 9)
            (throw (ex-info "stop" {})))]
    <main
        class={(str "x " (when (= at 11) (throw (ex-info "stop" {}))))}
        title={
          (when (= at 13) (throw (ex-info "stop" {})))}>
      {(for [x [1]]
         (let [y (when (= at 15) (throw (ex-info "stop" {})))]
           <b key={x}>
             text {
               (when (= at 18) (throw (ex-info "stop" {})))}
             <Part text={(when (= at 19) (throw (ex-info "stop" {})))} />
           </b>))}
      {(if (pos? at)
         <i>{(when (= at 22) (throw (ex-info "stop" {})))}</i>
         nil)}
    </main>))
`;
  const s = await serve(app('lines', { 'ui/pages/index.lynclj': body }));
  same((await ask(s, '/')).status, 200, 'the page');
  for (const n of [4, 9, 11, 13, 15, 18, 19, 22]) {
    const r = await ask(s, `/?at=${n}`);
    // (a call is at the line where it begins)
    check(r.status === 500 && new RegExp(`index\\.lynclj:${n === 9 ? '[89]' : n}\\b`).test(r.text), `203: line ${n}`, r.status + ' ' + [...new Set(r.text.match(/index\.lynclj:\d+/g) || [])].join(' '));
  }
  await s.stop();
}

/** A handler may have names of its own that are those of the state */
async function ownNames() {
  const s = await serve(app('own-names', { 'ui/pages/index.lynclj': `(defcomponent Home []
  (let [n (state 1)
        text (state "a")
        open (state nil)
        add (fn [n] (set! text (str text n)))]
    <main>
      <p>{n} {text}</p>
      <button on-click={(let [n 5] (set! text (str "own " n)))}>1</button>
      <button on-click={(let [[n more] [7 8] n (inc n)] (set! text (str "pair " n " " more)))}>2</button>
      <button on-click={(do (doseq [n [3 4]] (set! text (str text n))) (set! n (* n 2)))}>3</button>
      <button on-click={(do (add 9) (loop [n 0] (when (< n 2) (add n) (recur (inc n)))) (set! n (inc n)))}>4</button>
      <b on-click={(set! open {:id 1 :text "one"})}>open</b>
      {(when-let [{:keys [id text]} open] <u on-click={(set! open (when (< id 3) (assoc open :id (inc id) :text (str text "!"))))}>{id} {text}</u>)}
    </main>))
` }));
  const p = await open(s, '/');
  const press = async i => { await p.click(p.all('button')[i]); return p.text('p'); };
  same([await press(0), await press(1), await press(2), await press(3)], ['1 own 5', '1 pair 8 8', '2 pair 8 834', '3 pair 8 834901'], 'names of a handler\'s own that are those of the state');
  await p.click('b');
  const seen = [];
  for (let i = 0; i < 3; i++) { seen.push(p.text('u')); await p.click('u'); }
  same([seen, p.find('u')], [['1 one', '2 one!', '3 one!!'], null], 'a value taken apart in when-let, and gone at the end');
  same(p.errors, [], 'without errors');
  p.close();
  await s.stop();
}

/** 346: without a locale files and settings are UTF-8 all the same */
async function locale() {
  const env = { LC_ALL: 'C', LANG: 'C' };
  const s = await serve(app('locale', { 'ui/pages/index.lynclj': '(defcomponent Home [] (let [größe (state 1)] <p>Grüße ☆ {größe}{(env/get "WORD")}<b on-click={(set! größe (inc größe))}>ä</b></p>))\n', '.env': 'WORD=café\n', 'public/grüße.txt': 'hallo' }), { env });
  const r = await ask(s, '/');
  check(r.text.includes('Grüße ☆') && r.text.includes('café'), '346: text without a locale', r.text.slice(0, 600));
  same((await ask(s, encodeURI('/grüße.txt'))).status, 200, '346: a file\'s name');
  const p = await open(s, '/');
  await p.click('b');
  same(p.text('p'), 'Grüße ☆ 2caféä', 'names with letters of other languages');
  p.close();
  await s.stop();
}

/** 336: a long file takes time by its length, not by its square, and what is too large for Java is said */
async function long() {
  const text = `(defcomponent Home []
  (let [n (state 1)]
    <main>
${Array.from({ length: 300 }, (_, i) => `      <p class="c${i}">{(+ n ${i})} <i>text</i></p>`).join('\n')}
      <b on-click={(set! n (inc n))}>more</b>
    </main>))
${Array.from({ length: 1500 }, (_, i) => `(defn part${i} [x]\n  (let [y (+ x ${i})]\n    ;; a line\n    (* y 2)))`).join('\n')}
`;
  const since = Date.now(), r = await said('long', text), ms = Date.now() - since;
  check(r.ok && ms < 60000, `336: ${text.split('\n').length} lines in ${ms} ms`, r.out.slice(0, 500));
  const huge = await serve(app('huge', { 'ui/pages/index.lynclj': `(defcomponent Home []\n  (let [n (state 1)]\n    <main>\n${'      <p class="c" title="a">{(inc n)} <i>text</i></p>\n'.repeat(3000)}<b on-click={(set! n 5)}>b</b></main>))\n` }));
  const p = await open(huge, '/');
  await p.click('b');
  same([p.all('p').length, p.all('p')[2999].textContent], [3000, '6 text'], 'a component with 3000 places');
  p.close();
  await huge.stop();
}

/** An endless loop ends with an error after its time, and the thread serves others again */
async function endless() {
  const s = await serve(app('endless', { 'ui/pages/index.lynclj': `(defn ^:rpc ^:public spin [how]
  (case how
    "loop" (loop [n 0] (recur (inc n)))
    "while" (while true (inc 1))
    "swallowed" (loop [n 0] (recur (try (inc n) (catch Exception e 0))))
    "each" (doseq [x (repeat 1)] (inc x))
    "for" (count (for [x (repeat 1)] (inc x)))
    "self" ((fn [n] (if (neg? n) n (recur 1))) 1)
    "sleep" (Thread/sleep 100000)
    "fine" (reduce + (for [x (range 1000)] (loop [n x] (if (pos? n) (recur (dec n)) 1))))))
(defcomponent Home [] (let [n (state 1)] <p on-click={(set! n (spin "loop"))}>{n}</p>))
` }), { env: { LYN_REQUEST_SECONDS: '1' } });
  const since = Date.now();
  const kinds = ['loop', 'while', 'swallowed', 'each', 'for', 'self', 'sleep'];
  for (const [i, r] of (await Promise.all(kinds.map(k => rpc(s, 'spin', [k])))).entries()) check(r.status === 500 && (/longer than 1 seconds/.test(r.text) || (kinds[i] === 'sleep' && /interrupted/.test(r.text))), `endless: ${kinds[i]}`, r.status + ' ' + r.text.slice(0, 300));
  check(Date.now() - since < 8000, 'and they end soon', String(Date.now() - since));
  same((await rpc(s, 'spin', ['fine'])).json?.result, 1000, 'a loop with an end');
  same((await Promise.all(Array.from({ length: 40 }, () => ask(s, '/')))).filter(r => r.status !== 200).length, 0, 'the threads serve others');
  await s.stop();
}

/** 185, 191: jobs and tasks that throw anything, in a process of their own that was started somewhere else */
async function jobs() {
  const dir = app('jobs', {
    'app/setup.clj': `(ns app.setup (:require [lyn.queue :as queue] [lyn.schedule :as schedule] [lyn.storage :as storage] [lyn.env :as env]))
(defn deep [n] (inc (deep n)))
(defn configure [_]
  (storage/local! :notes "storage/notes" "/notes")
  (queue/job! :write (fn [{:keys [name words]}] (storage/put! :notes name (.getBytes (pr-str words (env/get "WORD")))) nil))
  (queue/job! :error {:tries 1} (fn [_] (throw (Error. "an Error"))))
  (queue/job! :deep {:tries 1} (fn [_] (deep 1)))
  (schedule/every-minute! :broken (fn [] (throw (Error. "a broken task"))))
  (schedule/every-minute! :fine (fn [] (println "a fine task"))))
`,
    'ui/pages/index.lynclj': `(defn ^:rpc ^:public start [] (mapv #(queue/dispatch! % {:name "a.txt" :words {:a #{:b} "c" [1 nil]}}) [:error :deep :write]))
(defn ^:rpc ^:public numbers [] (select-keys (queue/stats) [:failed :pending :running]))
(defn ^:rpc ^:public reasons [] (mapv :error (queue/failed)))
(defcomponent Home [] <p on-click={(do (start) (numbers) (reasons))}>x</p>)
`, '.env': 'WORD=here\n',
  }, { bootstrap: 'app/setup.clj', queue_worker: false });
  const s = await serve(dir);
  check((await rpc(s, 'start')).status === 200, 'jobs are queued');
  const w = await run(['queue:work', dir, '--once'], { cwd: '/' });
  check(w.code === 0, '191: the worker goes on after an Error', w.out.slice(0, 600));
  const file = path.join(dir, 'storage/notes/a.txt');
  same(fs.existsSync(file) && fs.readFileSync(file, 'utf8'), '{:a ["b"], :c [1 nil]} "here"', '185: a job runs in the app\'s folder; what it is given is data as JSON has it');
  const why = (await rpc(s, 'reasons')).text;
  check(/an Error/.test(why) && /StackOverflow/i.test(why), 'why jobs have failed', why);
  await s.stop();
  const t = await run(['schedule:run', dir], { cwd: '/' });
  check(/a fine task/.test(t.out) && /a broken task/.test(t.out), 'a task that throws doesn\'t hold up the others', t.out.slice(0, 600));
}

/** A guard on a layout is one for every page inside; the function that a page calls has its own */
async function layouts() {
  const s = await serve(app('layouts', {
    'ui/pages/index.lynclj': '(defcomponent Home [] <p>home</p>)\n',
    'ui/pages/inside/layout.lynclj': '(defcomponent ^:auth Inside [children] <section>{children}</section>)\n',
    'ui/pages/inside/index.lynclj': '(defcomponent Start [] <p>secret-start</p>)\n',
    'ui/pages/inside/deep/[id].lynclj': '(defcomponent Deep [^long id] <p>secret {id}</p>)\n',
    'ui/pages/inside/open.lynclj': '(defcomponent ^:public Open [] <p>secret-open</p>)\n',
  }));
  same((await ask(s, '/')).status, 200, 'a page outside');
  for (const u of ['/inside', '/inside/', '/inside/deep/7', '/inside/open']) { const r = await ask(s, u); check(r.status === 401 && !r.text.includes('secret'), `a guard on a layout: ${u}`, `${r.status} ${r.text.slice(0, 200)}`); }
  await s.stop();
}

const all = [browser, endless, jobs, layouts, lines, ownNames, locale, long];
const only = process.argv[2];
await Promise.all([0, 1].map(async () => { for (let f; (f = all.shift());) if (!only || f.name === only) try { await f(); } catch (e) { check(false, f.name, String(e.stack || e)); } }));
stopAll();
done('lessons');
