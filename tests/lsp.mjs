// The language server, as an editor talks to it: errors while typing, completion, hover, definition, outline.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { LYNCLJ, app, check, done, same, sleep } from './lib.mjs';

const dir = fs.realpathSync(app('lsp', {
  'app/prices.clj': '(ns app.prices)\n\n(defn euros\n  "Cents as text."\n  [cents] (str cents " ct"))\n',
  'ui/lib/shop.lynclj': `(ns ui.lib.shop)

(defn teas [] [{:sku "a" :name "Assam" :price 390}])
(defn ^:shared label [t] (str/upper-case (:name t)))

(defn ^:rpc ^:public order
  "Orders one tea."
  ([sku] (order sku 1))
  ([sku pieces] (str pieces " of " sku)))
`,
  'ui/components/Card.lynclj': '(defcomponent Card [{:keys [title wide children] :or {wide false}}]\n  <section class={(if wide "wide" "")}><h2>{title}</h2>{children}</section>)\n',
  'ui/pages/index.lynclj': '(defcomponent Index [] <p>hello</p>)\n',
}));
const child = spawn(LYNCLJ, ['lsp'], { stdio: ['pipe', 'pipe', 'pipe'] });
let log = '';
child.stderr.on('data', d => log += d);
process.on('exit', () => child.kill('SIGKILL'));
let buffer = Buffer.alloc(0);
const got = [];
child.stdout.on('data', d => {
  buffer = Buffer.concat([buffer, d]);
  for (;;) {
    const m = /^Content-Length: (\d+)\r\n\r\n/.exec(buffer.toString('latin1'));
    if (!m || buffer.length < m[0].length + +m[1]) return;
    got.push(JSON.parse(buffer.subarray(m[0].length, m[0].length + +m[1]).toString()));
    buffer = buffer.subarray(m[0].length + +m[1]);
  }
});
const send = m => { const b = Buffer.from(JSON.stringify({ jsonrpc: '2.0', ...m })); child.stdin.write(`Content-Length: ${b.length}\r\n\r\n`); child.stdin.write(b); };
const answer = async (f, ms = 20000) => { for (const t = Date.now(); Date.now() - t < ms; await sleep(5)) { const i = got.findIndex(f); if (i >= 0) return got.splice(i, 1)[0]; } throw new Error(`no answer: ${f}\n${log}`); };
let id = 0;
const ask = async (method, params) => { const n = ++id; send({ id: n, method, params }); const r = await answer(m => m.id === n); if (r.error) throw new Error(JSON.stringify(r.error)); return r.result; };
const uri = f => pathToFileURL(path.join(dir, f)).href;
const PAGE = uri('ui/pages/index.lynclj');
let version = 0, text = '';
const type = async (t, u = PAGE) => {
  text = t;
  got.splice(0, got.length, ...got.filter(m => m.method !== 'textDocument/publishDiagnostics'));
  send(version++ ? { method: 'textDocument/didChange', params: { textDocument: { uri: u, version }, contentChanges: [{ text }] } } : { method: 'textDocument/didOpen', params: { textDocument: { uri: u, languageId: 'lynclj', version, text } } });
  return (await answer(m => m.method === 'textDocument/publishDiagnostics' && m.params.uri === u)).params.diagnostics;
};
/** The place of | in what is asked for, seen from its line. */
const at = (piece, u = PAGE) => {
  const n = piece.indexOf('|'), i = text.indexOf(piece.replace('|', '')) + n;
  if (i < n) throw new Error(`not in the text: ${piece}`);
  const before = text.slice(0, i).split('\n');
  return { textDocument: { uri: u }, position: { line: before.length - 1, character: before.at(-1).length } };
};
const hover = async piece => (await ask('textDocument/hover', at(piece)))?.contents?.value;
const complete = async piece => (await ask('textDocument/completion', at(piece))).map(i => i.label);
const target = async piece => { const r = await ask('textDocument/definition', at(piece)); return r && [r.uri, r.range.start.line, r.range.start.character]; };

const init = await ask('initialize', { processId: null, rootUri: pathToFileURL(dir).href, capabilities: {} });
check(['hoverProvider', 'definitionProvider', 'documentSymbolProvider', 'completionProvider'].every(k => init.capabilities[k]), 'what it can do', init);
send({ method: 'initialized', params: {} });

const good = `(ns ui.pages.index
  (:require [app.prices :as prices]
            [ui.lib.shop :refer [teas order label]]))

(defcomponent Index []
  (let [all (teas)
        tea-count (state 1)
        said (state "")
        twice (* 2 tea-count)
        more (fn [n] (set! tea-count (+ tea-count n)))]
    <Card title="Teas é">
      <button on-click={(do (more 1) (set! said (order (:sku (first all)) tea-count)))}>{tea-count} {twice}</button>
      {(for [tea all] <p key={(:sku tea)}>{(label tea)} {(prices/euros (:price tea))}</p>)}
      <b>{said}</b>
    </Card>))
`;
const lines = d => d.map(x => x.range.start.line);
same(await type(good), [], 'a page that is right');
same((await type(good.replace('(+ tea-count n)', '(+ tea-cuont n)'))).map(x => [x.range.start, x.range.end, /did you mean tea-count/.test(x.message)]), [[{ line: 9, character: 40 }, { line: 9, character: 49 }, true]], 'a name that is wrong, at its place');
same((await type(good.replace('</Card>', '</Crad>'))).length, 1, 'markup that does not close');
same(lines(await type(good.replace('title="Teas é"', 'titel="Teas"'))), [10], 'a prop that is not there');
same(lines(await type(good.replace('(more 1)', '(println 1 (slurp "a"))'))), [11], 'what the browser cannot do');
same(lines(await type(good.replace('(more 1)', '(more 1'))).length, 1, 'a bracket that is missing');
same(await type(good), [], 'and right again');

const has = async (piece, re, what) => { const h = await hover(piece); check(re.test(h), `hover: ${what}`, h); };
await has('a|ll (teas)', /all {2}\(teas\)/, 'a value');
await has('{tea-c|ount}', /tea-count {2}\(state 1\)[^]*set!/, 'state');
await has('{tw|ice}', /\(\* 2 tea-count\)[^]*follows/, 'a value that is computed from state');
await has('ord|er (:sku', /\^:rpc \^:public\n\(order sku\)\n\(order sku pieces\)[^]*Orders one tea/, 'a server function');
await has('(label t|ea)', /Each of all/, 'an element of for');
await has('(mo|re 1)', /\(more n\)[^]*function of this component/, 'a function of the component');
await has('<Ca|rd', /<Card title wide=\{false\}>/, 'a component');
await has('(sta|te 1)', /belongs to one component/, 'a word of Lyn');
await has('prices/eu|ros', /\(euros cents\)[^]*Cents as text/, 'a function of app/');
await has('(fir|st all)', /\(first coll\)[^]*clojure\.core/, 'a function of Clojure');
same(await hover('Teas| é'), undefined, 'hover: nothing to say about text');
same(await target('ord|er (:sku'), [uri('ui/lib/shop.lynclj'), 5, 21], 'definition: in another file');
same(await target('<Ca|rd'), [uri('ui/components/Card.lynclj'), 0, 14], 'definition: a component');
same(await target('(mo|re 1)'), [PAGE, 9, 8], 'definition: in this component');
same(await target('prices/eu|ros'), [uri('app/prices.clj'), 2, 6], 'definition: in app/');
same(await target('(fir|st all)'), null, 'definition: Clojure\'s own has no file here');

// Completion while the form isn't finished: what is known comes from the last state that could be read
await type(good.replace('{said}', '{(prices/}'));
let words = await complete('{(prices/|}');
same(words, ['euros'], 'completion: a namespace');
await type(good.replace('{said}', '{(str/up}'));
check((await complete('(str/up|')).includes('upper-case'), 'completion: clojure.string', await complete('(str/up|'));
await type(good.replace('{said}', '{(db/}'));
check((await complete('(db/|')).includes('query'), 'completion: db', await complete('(db/|'));
await type(good.replace('{said}', '{(:pr}'));
same(await complete('(:pr|'), [':price'], 'completion: the keys of rows');
await type(good.replace('<b>', '<Ca'));
same(await complete('<Ca|'), ['Card', 'canvas', 'caption'], 'completion: tags', words);
await type(good.replace('<Card title="Teas é">', '<Card title="Teas é" >'));
same(await complete('é" |'), ['title', 'wide', 'children', 'key'], "completion: a component's props");
await type(good.replace('<b>', '<b class="x" on->'));
words = await complete('class="x" on-|');
check(words.includes('on-click') && !words.includes('class'), 'completion: attributes', words);
await type(good.replace('{said}', '{te}'));
words = await complete('{te|');
check(['tea', 'teas', 'tea-count'].every(w => words.includes(w)), 'completion: names', words);
await type('(defn ^: a [])\n' + good);
check((await complete('(defn ^:|')).includes(':rpc'), 'completion: metadata');

await type(good);
same((await ask('textDocument/documentSymbol', { textDocument: { uri: PAGE } })).map(s => [s.name, s.range.start.line]), [['Index', 4]], 'the outline');
// An error in a file that isn't open is told too, and is taken back
fs.writeFileSync(path.join(dir, 'ui/components/Card.lynclj'), '(defcomponent Card [title children] <b>{titel}{children}</b>)\n');
send({ method: 'textDocument/didSave', params: { textDocument: { uri: uri('ui/components/Card.lynclj') } } });
check((await answer(m => m.method === 'textDocument/publishDiagnostics' && m.params.uri.endsWith('Card.lynclj'))).params.diagnostics.length > 0, 'an error in another file');
fs.writeFileSync(path.join(dir, 'ui/components/Card.lynclj'), '(defcomponent Card [title children] <b>{title}{children}</b>)\n');
send({ method: 'textDocument/didSave', params: { textDocument: { uri: uri('ui/components/Card.lynclj') } } });
same((await answer(m => m.method === 'textDocument/publishDiagnostics' && m.params.uri.endsWith('Card.lynclj') && !m.params.diagnostics.length)).params.diagnostics, [], 'and it is taken back');

// What a file prints while it is loaded doesn't get between the messages
fs.writeFileSync(path.join(dir, 'app/loud.clj'), '(ns app.loud)\n(println "Content-Length: 5")\n(.println System/out "loud")\n');
send({ method: 'textDocument/didSave', params: { textDocument: { uri: PAGE } } });
same((await answer(m => m.method === 'textDocument/publishDiagnostics' && m.params.uri === PAGE)).params.diagnostics, [], 'an app that prints');
// The compiler only checks: what a page's file would do when it is loaded isn't done
same(await type(good.replace('(defcomponent Index', '(def made (spit "' + path.join(dir, 'made.txt') + '" "x"))\n(defcomponent Index')), [], 'a form with an effect');
check(!fs.existsSync(path.join(dir, 'made.txt')), 'checking runs none of a page\'s own forms');
await type(good);

// What makes no sense is answered or left out, and the server goes on
send({ id: 'far', method: 'workspace/unheardOf', params: {} });
same((await answer(m => m.id === 'far')).error?.code, -32601, 'a question that it does not know');
send([1, 2]);
send({ id: 'odd', method: 'textDocument/hover', params: 7 });
check(await answer(m => m.id === 'odd'), 'a question without a place');
child.stdin.write('Content-Length: 3\r\n\r\n{{{');
same(await ask('textDocument/hover', { textDocument: { uri: 'untitled:1' }, position: { line: 0, character: 0 } }), null, 'a file without a place');
await ask('shutdown');
const over = new Promise(r => child.on('close', r));
send({ method: 'exit' });
same(await Promise.race([over, sleep(5000).then(() => 'still there')]), 0, 'exit');
done('lsp');
