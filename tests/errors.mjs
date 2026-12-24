// What the compiler says about mistakes, and where: file:line:column, in the words of somebody who writes Clojure.
//   node tests/errors.mjs [part of a name]
import fs from 'node:fs';
import path from 'node:path';
import { app, run, check, done } from './lib.mjs';

const comp = body => `(ns ui.pages.index)\n(defcomponent ^{:page "/"} Home []\n  ${body})\n`;
const CASES = [
  // [what, source, line, words]
  ['a tag that isn\'t closed', comp('<p>a'), 3, 'p'],
  ['a tag closed by another', comp('<p>a</b>'), 3, '</b>'],
  ['a list that isn\'t closed', '(ns ui.pages.index)\n(defn f [x]\n  (inc x)\n', 2, 'closed'],
  ['a name that isn\'t there, on the server', comp('<p>{(foo 1)}</p>'), 3, 'foo'],
  ['a name with a letter wrong', comp('(let [quantity (state 1)] <p on-click={(set! quantity (inc quantitty))}>{quantity}</p>)'), 3, 'did you mean quantity'],
  ['a function of the server in a handler', '(ns ui.pages.index)\n(defn secret [] 1)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)]\n    <p on-click={(set! n (secret))}>{n}</p>))\n', 5, '^:rpc'],
  ['a server function in markup', '(ns ui.pages.index)\n(defn ^:rpc ^:public ask [n] n)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)]\n    <p on-click={(set! n 2)}>{(ask n)}</p>))\n', 5, 'handler'],
  ['a server function in a function that is handed on', '(ns ui.pages.index)\n(defn ^:rpc ^:public ask [n] n)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)]\n    <p on-click={(set! n (map (fn [x] (ask x)) [1]))}>{n}</p>))\n', 5, 'doseq'],
  ['too many values for a server function', '(ns ui.pages.index)\n(defn ^:rpc ^:public ask [n] n)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)]\n    <p on-click={(set! n (ask 1 2))}>{n}</p>))\n', 5, 'takes'],
  ['state that changes while the page is drawn', comp('(let [n (state 1)] <p>{(set! n 2)}</p>)'), 3, 'handler'],
  ['a change of what isn\'t state', comp('(let [n (state 1) m (inc n)] <p on-click={(set! m 2)}>{m}</p>)'), 3, 'isn\'t state'],
  ['state outside of let', comp('<p>{(state 1)}</p>'), 3, 'let'],
  ['Java in the browser', comp('(let [n (state 1)] <p>{(java.util.ArrayList. n)}</p>)'), 3, 'Java'],
  ['a function of clojure.core that the browser hasn\'t', comp('(let [n (state 1)] <p on-click={(set! n (slurp "x"))}>{n}</p>)'), 3, 'server'],
  ['a transducer', comp('(let [n (state [1])] <p>{(count (into [] (map inc) n))}</p>)'), 3, 'transducer'],
  ['a regular expression of Java\'s', comp('(let [n (state "a")] <p>{(re-find #"a*+b" n)}</p>)'), 3, 'JavaScript'],
  ['println in a handler', comp('(let [n (state 1)] <p on-click={(println n)}>{n}</p>)'), 3, 'browser/log'],
  ['browser/navigate while drawing', comp('(let [n (state 1)] <p on-click={(set! n 2)}>{(browser/log n)}</p>)'), 3, 'handler'],
  ['a component that isn\'t there', comp('<Badg />'), 3, '<Badg>'],
  ['a parameter that isn\'t there', '(ns ui.pages.index)\n(defcomponent Badge [text] <b>{text}</b>)\n(defcomponent ^{:page "/"} Home []\n  <Badge txt="a" />)\n', 4, 'did you mean text. It takes text'],
  ['the same attribute twice', comp('<p class="a" className="b">x</p>'), 3, 'twice'],
  ['a handler that isn\'t code', comp('<p on-click="go()">x</p>'), 3, 'code in { }'],
  ['old handlers', comp('<p onclick="go()">x</p>'), 3, 'on-click'],
  ['a server function that says nothing about who', '(ns ui.pages.index)\n(defn ^:rpc ask [n] n)\n', 2, '^:public'],
  ['a guard behind the name of a function', '(ns ui.pages.index)\n(defn ^:rpc ^:public ask ^{:auth "admin"} [n] n)\n', 2, 'does nothing here'],
  ['a guard behind the name of a page', '(ns ui.pages.index)\n(defcomponent ^{:page "/"} Home\n  ^:auth [] <p>x</p>)\n', 0, '^:auth does nothing here'],
  ['a guard on a function inside a function', '(ns ui.pages.index)\n(defn helper [n]\n  (let [f ^:auth (fn [] n)] (f)))\n', 3, 'does nothing here'],
  ['a guard on a value', '(ns ui.pages.index)\n(def ^:public x 1)\n', 2, 'does nothing here'],
  ['a guard of another framework', '(ns ui.pages.index)\n(defcomponent ^{:page "/" :authenticated true} Home [] <p>x</p>)\n', 2, ':authenticated says nothing'],
  ['the same on a server function', '(ns ui.pages.index)\n(defn ^:rpc ^:public ^:logged-in ask [n] n)\n', 2, ':logged-in says nothing'],
  ['an option of a permission with a letter wrong', '(ns ui.pages.index)\n(defn ^:rpc ^{:permission {:kee "x"}} ask [n] n)\n', 2, 'did you mean :key'],
  ['an option of a panel with a letter wrong', '(ns ui.pages.index)\n(defn ^{:admin {:type :table :abilty :boss}} ask [] [])\n', 2, 'did you mean :ability'],
  ['an option of a panel\'s field', '(ns ui.pages.index)\n(defn ^{:admin {:type :form :fields {:n {:minn 1}}}} ask [n] n)\n', 2, 'did you mean :min'],
  ['an endpoint that says nothing about who', '(ns ui.pages.index)\n(defn ^{:get "/api/x"} x [] 1)\n', 2, '^:public'],
  ['metadata with a letter wrong', '(ns ui.pages.index)\n(defn ^:rpc ^:publc ask [n] n)\n', 2, 'did you mean ^:public'],
  ['a component with a small letter', '(ns ui.pages.index)\n(defcomponent badge [] <b>x</b>)\n', 2, 'capital'],
  ['two forms in braces', comp('<p>{1 2}</p>'), 3, 'one form'],
  ['let with an odd number', comp('(let [a] <p>{a}</p>)'), 3, 'two by two'],
  ['too few arguments for if', comp('(let [n (state 1)] <p>{(if n)}</p>)'), 3, 'if'],
  ['recur in the middle', comp('(let [n (state 1)] <p on-click={(do (recur) 1)}>{n}</p>)'), 3, 'recur'],
  ['a spread that follows state', comp('(let [n (state 1)] <p on-click={(set! n 2)}><b {& {:title n}}>x</b></p>)'), 3, 'name the attributes'],
  ['a permission where the markup follows state', '(ns ui.pages.index)\n(defcomponent Badge [text] <b>{text}</b>)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)] <p on-click={(set! n 2)}>{(when (> n 1) <Badge permission="see" text={n} />)}</p>))\n', 4, 'permitted?'],
  ['two files with one namespace', '(ns ui.other)\n', 1, 'one file'],
  ['a regex that isn\'t one', '(ns ui.pages.index)\n(def x #"(")\n', 2, ''],
  ['a map with one key twice', '(ns ui.pages.index)\n(def x\n  {:a 1 :a 2})\n', 3, ':a'],
  ['an entity that isn\'t closed', comp('<p title={x>a</p>'), 3, ''],
  ['a parameter for a page that needs a value', '(ns ui.pages.index)\n(defn f [] (throw (ex-info "loaded" {})))\n(def y (f))\n', 2, 'loaded'],
  ['what clojure.spec says', '(ns ui.pages.index)\n(defn f [x]\n  (let [y] x))\n', 3, 'let'],
  ['a namespace that isn\'t there', '(ns ui.pages.index\n  (:require [shopp.core :as s]))\n', 0, 'shopp.core'],
  ['an unknown alias', '(ns ui.pages.index)\n(defn f []\n  (dbb/query "x"))\n', 3, 'did you mean db'],
  ['a number that isn\'t one', '(ns ui.pages.index)\n(def x 12abc)\n', 2, '12abc'],
  ['a handler prop without a parameter', '(ns ui.pages.index)\n(defcomponent Badge [text] <b>{text}</b>)\n(defcomponent ^{:page "/"} Home []\n  (let [n (state 1)] <Badge text="a" on-pick={(set! n 2)} />))\n', 4, 'on-pick'],
  ['call! where the page is drawn', comp('(let [t (call "/x")] <p>{(call! t)}</p>)'), 3, 'handler'],
  ['call! with something else', comp('(let [t (state 1)] <p on-click={(call! t)}>{t}</p>)'), 3, 'name of a (call'],
  ['call with an option that isn\'t one', comp('(let [t (call "/x" {:verb :post})] <p>{(:data t)}</p>)'), 3, ':verb'],
  ['a change of what an address answers', comp('(let [t (call "/x")] <p on-click={(set! t 1)}>{(:data t)}</p>)'), 3, 'isn\'t state'],
  ['an element in a textarea', comp('(let [n (state 1)] <textarea on-input={(set! n 2)}><b>x</b>{n}</textarea>)'), 3, 'text only'],
  ['swap! on state', comp('(let [n (state 1)] <p on-click={(swap! n inc)}>{n}</p>)'), 3, '(set! n (inc n))'],
  ['reset! on state', comp('(let [n (state 1)] <p on-click={(reset! n 2)}>{n}</p>)'), 3, '(set! n ...)'],
  ['@ before state', comp('(let [n (state 1)] <p on-click={(set! n 2)}>{@n}</p>)'), 3, 'without the @'],
  ['an atom of the server in a handler', comp('(let [n (atom 1)] <p on-click={(swap! n inc)}>{@n}</p>)'), 3, '(state ...)'],
  ['a vector for markup', comp('[:div {:class "a"} "x"]'), 0, '<div>'],
];
const only = process.argv[2];
let i = 0;
const work = CASES.filter(c => !only || c[0].includes(only));
// all in one Java process would be quicker, but this is what somebody sees
const one = async ([what, source, line, words]) => {
  const dir = app(`e${i++}`, { 'ui/pages/index.lynclj': source, ...(what.startsWith('two files') ? { 'ui/other.lynclj': '(ns ui.other)\n' } : {}) });
  const r = await run(['check', dir]);
  const at = r.out.match(/index\.lynclj:(\d+):(\d+): (.*)/);
  if (process.env.SHOW) console.log(`${what}\n    ${r.out.trim().replaceAll(path.dirname(dir), '')}`);
  check(r.code !== 0 && at && (!line || Number(at[1]) === line) && r.out.includes(words) && !/Exception|clojure\.lang|Syntax error/.test(r.out), what, r.out.trim().slice(0, 500));
};
for (let k = 0; k < work.length; k += 3) await Promise.all(work.slice(k, k + 3).map(one));
done('errors');
