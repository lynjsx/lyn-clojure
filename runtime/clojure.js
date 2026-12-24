/*
 * Lyn runtime module: clojure. Clojure's values and the functions of clojure.core that browser code may use, with
 * the results that they have on the JVM: whole numbers of 64 bits, ratios, 2.0 as 2.0, keywords, maps and sets by
 * content and in Clojure's order, lazy sequences. Compiled browser code calls it as __clj (see
 * src/lyn/compiler/js.clj); tests/same.mjs compares both sides.
 *
 * How values are here: nil is null; text, true and false are JavaScript's; a long is a number, or a BigInt where a
 * number would round it; a double is a number, or a Dbl when it has no fraction. State and props hold what the server
 * wrote (src/java/dev/lyn/clojure/Wire.java) or a value of these; r() reads both.
 */
__lyn.extend('clojure', ({ global, lyn, modules, raw }) => {
  // --- errors
  class CljError extends Error {
    constructor(kind, message, data, cause) { super(message === null || message === undefined ? '' : message); this.name = kind; this.data = data; this.cause2 = cause || null; }
  }
  const fail = (kind, message) => { throw new CljError(kind, message); };
  const notNumber = (x) => (x === null || x === undefined ? fail('NullPointerException', 'nil isn\'t a number') : fail('ClassCastException', pr(x) + ' isn\'t a number'));
  const notThere = (what) => fail('UnsupportedOperationException', what + ' isn\'t there in the browser');

  // --- values
  class Dbl { constructor(n) { this.n = n; } toJSON() { return wire(this); } toString() { return dstr(this.n); } }
  class Ratio { constructor(n, d) { this.a = n; this.b = d; } toJSON() { return wire(this); } }
  class Chr { constructor(c) { this.c = c; } toJSON() { return wire(this); } }
  class Kw { constructor(s) { this.s = s; const i = s.indexOf('/'); this.ns = i > 0 && s.length > 1 ? s.slice(0, i) : null; this.name = this.ns === null ? s : s.slice(i + 1); } toJSON() { return wire(this); } }
  class Sym { constructor(s) { this.s = s; const i = s.indexOf('/'); this.ns = i > 0 && s.length > 1 ? s.slice(0, i) : null; this.name = this.ns === null ? s : s.slice(i + 1); } toJSON() { return wire(this); } }
  class Uuid { constructor(s) { this.s = s; } toJSON() { return wire(this); } }
  class Rgx { constructor(s) { this.s = s; this.js = null; } }
  class Atom { constructor(v) { this.v = v; } }
  class Vec { constructor(a) { this.a = a; } [Symbol.iterator]() { return this.a[Symbol.iterator](); } toJSON() { return wire(this); } }
  /** Where a sequence gets its items: those that are here already, and an iterator for the others. */
  class Src {
    constructor(buf, it) { this.buf = buf; this.it = it; }
    has(i) {
      while (this.buf.length <= i && this.it !== null) { const n = this.it.next(); if (n.done) this.it = null; else this.buf.push(n.value); }
      return i < this.buf.length;
    }
  }
  /** Lists and sequences: kind is 'list', 'seq' or 'lazy' (which str doesn't write out, as on the JVM). */
  class Seq {
    constructor(src, off, kind) { this.src = src; this.off = off; this.kind = kind; }
    *[Symbol.iterator]() { for (let i = this.off; this.src.has(i); i++) yield this.src.buf[i]; }
    toJSON() { return wire(this); }
  }
  const SORTED = 'sorted';
  class PMap {
    constructor(m, hashed) { this.m = m; this.hashed = hashed; this.o = null; } // m: id => [key, value]; hashed: false, true or SORTED
    entries() { return this.o || (this.o = this.hashed === SORTED ? [...this.m.values()].sort((a, b) => compare(a[0], b[0])) : this.hashed ? byHash([...this.m.values()]) : [...this.m.values()]); }
    *[Symbol.iterator]() { for (const e of this.entries()) yield new Vec(e); }
    toJSON() { return wire(this); }
  }
  class PSet {
    constructor(m, how) { this.m = m; this.how = how; this.o = null; }
    items() { return this.o || (this.o = this.how === SORTED ? [...this.m.values()].sort(compare) : byHash([...this.m.values()].map((v) => [v])).map((e) => e[0])); }
    [Symbol.iterator]() { return this.items()[Symbol.iterator](); }
    toJSON() { return wire(this); }
  }
  class Html { constructor(h) { this.$h = h; } toJSON() { return { $h: this.$h }; } }

  const intern = (table, make) => (s) => { let x = table.get(s); if (x === undefined) { x = make(s); table.set(s, x); } return x; };
  const kw = intern(new Map(), (s) => new Kw(s));
  const sym = intern(new Map(), (s) => new Sym(s));
  const chr = intern(new Map(), (c) => new Chr(c));
  const regex = (s) => new Rgx(s);
  const uuid = (s) => new Uuid(s);
  const dbl = (n) => (Number.isInteger(n) ? new Dbl(n) : n);
  const big = (s) => norm(BigInt(s));

  const LIST0 = new Seq(new Src([], null), 0, 'list');
  const vec = (a) => new Vec(a);
  const list = (a) => (a.length ? new Seq(new Src(a, null), 0, 'list') : LIST0);
  const seqOf = (a) => (a.length ? new Seq(new Src(a, null), 0, 'seq') : null);
  const lazy = (gen) => new Seq(new Src([], gen()), 0, 'lazy');
  const isColl = (x) => x instanceof Vec || x instanceof Seq || x instanceof PMap || x instanceof PSet;
  const isSeqential = (x) => x instanceof Vec || x instanceof Seq;
  const isLong = (x) => (typeof x === 'number' ? Number.isInteger(x) : typeof x === 'bigint');
  const isDouble = (x) => x instanceof Dbl || (typeof x === 'number' && !Number.isInteger(x));
  const isNum = (x) => typeof x === 'number' || typeof x === 'bigint' || x instanceof Dbl || x instanceof Ratio;
  const t = (x) => x !== null && x !== undefined && x !== false;

  // --- numbers
  const MAX = 9223372036854775807n;
  const MIN = -9223372036854775808n;
  const norm = (b) => {
    if (b > MAX || b < MIN) fail('ArithmeticException', 'integer overflow');
    return b >= -9007199254740991n && b <= 9007199254740991n ? Number(b) : b;
  };
  const gcd = (a, b) => { while (b !== 0n) [a, b] = [b, a % b]; return a < 0n ? -a : a; };
  const mkRatio = (n, d) => {
    if (d === 0n) fail('ArithmeticException', 'Divide by zero');
    const g = gcd(n, d);
    if (d < 0n) { n = -n; d = -d; }
    n /= g; d /= g;
    return d === 1n ? norm(n) : new Ratio(n, d);
  };
  const ratio = (a, b) => mkRatio(BigInt(a), BigInt(b));
  const num = (x) => (typeof x === 'number' ? x : typeof x === 'bigint' ? Number(x) : x instanceof Dbl ? x.n : x instanceof Ratio ? Number(x.a) / Number(x.b) : notNumber(x));
  function arith(op, a, b) {
    if (typeof a === 'number' && typeof b === 'number' && Number.isInteger(a) && Number.isInteger(b)) {
      const r = op === '+' ? a + b : op === '-' ? a - b : a * b;
      if (Number.isSafeInteger(r)) return r === 0 ? 0 : r;
    }
    if (!isNum(a)) notNumber(a);
    if (!isNum(b)) notNumber(b);
    if (isDouble(a) || isDouble(b)) { const x = num(a); const y = num(b); return dbl(op === '+' ? x + y : op === '-' ? x - y : x * y); }
    if (a instanceof Ratio || b instanceof Ratio) {
      const [an, ad] = a instanceof Ratio ? [a.a, a.b] : [BigInt(a), 1n];
      const [bn, bd] = b instanceof Ratio ? [b.a, b.b] : [BigInt(b), 1n];
      return op === '*' ? mkRatio(an * bn, ad * bd) : mkRatio(op === '+' ? an * bd + bn * ad : an * bd - bn * ad, ad * bd);
    }
    const x = BigInt(a); const y = BigInt(b);
    return norm(op === '+' ? x + y : op === '-' ? x - y : x * y);
  }
  function divide(a, b) {
    if (!isNum(a)) notNumber(a);
    if (!isNum(b)) notNumber(b);
    if (isDouble(a) || isDouble(b)) return dbl(num(a) / num(b));
    const [an, ad] = a instanceof Ratio ? [a.a, a.b] : [BigInt(a), 1n];
    const [bn, bd] = b instanceof Ratio ? [b.a, b.b] : [BigInt(b), 1n];
    return mkRatio(an * bd, ad * bn);
  }
  function whole(op, a, b) { // quot, rem
    if (!isNum(a)) notNumber(a);
    if (!isNum(b)) notNumber(b);
    if (num(b) === 0) fail('ArithmeticException', 'Divide by zero');
    if (isDouble(a) || isDouble(b)) {
      const x = num(a); const y = num(b); const q = Math.trunc(x / y);
      return dbl(op === 'q' ? q : x - q * y);
    }
    if (a instanceof Ratio || b instanceof Ratio) {
      const d = divide(a, b);
      const q = d instanceof Ratio ? norm(d.a / d.b) : d;
      return op === 'q' ? q : arith('-', a, arith('*', q, b));
    }
    if (typeof a === 'number' && typeof b === 'number') { const n = op === 'q' ? Math.trunc(a / b) : a % b; return n === 0 ? 0 : n; }
    return norm(op === 'q' ? BigInt(a) / BigInt(b) : BigInt(a) % BigInt(b));
  }
  const mod = (a, b) => { const m = whole('r', a, b); return num(m) === 0 || (num(b) > 0) === (num(m) > 0) ? m : arith('+', m, b); };
  function cmpNum(a, b) {
    if (typeof a === 'number' && typeof b === 'number') return a < b ? -1 : a > b ? 1 : 0;
    if (!isNum(a)) notNumber(a);
    if (!isNum(b)) notNumber(b);
    if (!isDouble(a) && !isDouble(b)) {
      const [an, ad] = a instanceof Ratio ? [a.a, a.b] : [BigInt(a), 1n];
      const [bn, bd] = b instanceof Ratio ? [b.a, b.b] : [BigInt(b), 1n];
      const x = an * bd; const y = bn * ad;
      return x < y ? -1 : x > y ? 1 : 0;
    }
    const x = num(a); const y = num(b);
    return x < y ? -1 : x > y ? 1 : 0;
  }
  const nan = (a) => typeof a === 'number' && Number.isNaN(a);
  const lt = (a, b) => { const c = cmpNum(a, b); return !(nan(a) || nan(b)) && c < 0; };
  const le = (a, b) => { const c = cmpNum(a, b); return !(nan(a) || nan(b)) && c <= 0; };
  const chain = (f) => (...xs) => { if (xs.length === 1) return true; for (let i = 1; i < xs.length; i++) if (!f(xs[i - 1], xs[i])) return false; return true; };

  /** A double as Java writes it: 3.0, 0.1, 1.0E10. */
  function dstr(v) {
    if (Number.isNaN(v)) return 'NaN';
    if (v === Infinity) return 'Infinity';
    if (v === -Infinity) return '-Infinity';
    if (v === 0) return Object.is(v, -0) ? '-0.0' : '0.0';
    const a = Math.abs(v);
    if (a >= 1e-3 && a < 1e7) { const s = String(v); return s.includes('.') ? s : s + '.0'; }
    const [m, e] = v.toExponential().split('e');
    return (m.includes('.') ? m : m + '.0') + 'E' + Number(e);
  }

  // --- hashes: only for the order of maps and sets, which is Clojure's
  const mul = Math.imul;
  const rotl = (x, n) => (x << n) | (x >>> (32 - n));
  const mixK = (k) => mul(rotl(mul(k, 0xcc9e2d51), 15), 0x1b873593);
  const mixH = (h, k) => (mul(rotl(h ^ k, 13), 5) + 0xe6546b64) | 0;
  const fmix = (h, len) => { h ^= len; h ^= h >>> 16; h = mul(h, 0x85ebca6b); h ^= h >>> 13; h = mul(h, 0xc2b2ae35); return h ^ (h >>> 16); };
  const hInt = (n) => (n === 0 ? 0 : fmix(mixH(0, mixK(n)), 4));
  const hLong = (n) => { const b = BigInt(n); if (b === 0n) return 0; const lo = Number(BigInt.asIntN(32, b)); const hi = Number(BigInt.asIntN(32, b >> 32n)); return fmix(mixH(mixH(0, mixK(lo)), mixK(hi)), 8); };
  const jhash = (s) => { let h = 0; for (let i = 0; i < s.length; i++) h = (mul(31, h) + s.charCodeAt(i)) | 0; return h; };
  const hChars = (s) => {
    let h = 0;
    for (let i = 1; i < s.length; i += 2) h = mixH(h, mixK(s.charCodeAt(i - 1) | (s.charCodeAt(i) << 16)));
    if (s.length % 2 === 1) h ^= mixK(s.charCodeAt(s.length - 1));
    return fmix(h, 2 * s.length);
  };
  const combine = (seed, h) => (seed ^ ((h + 0x9e3779b9 + (seed << 6) + (seed >> 2)) | 0)) | 0;
  const hSym = (x) => combine(hChars(x.name), x.ns === null ? 0 : jhash(x.ns));
  const coll = (h, n) => fmix(mixH(0, mixK(h)), n);
  const hBig = (b) => { // BigInteger.hashCode
    let m = b < 0n ? -b : b; const words = []; let h = 0;
    while (m > 0n) { words.unshift(Number(m & 0xffffffffn)); m >>= 32n; }
    for (const w of words) h = (mul(31, h) + w) | 0;
    return b < 0n ? -h | 0 : h;
  };
  const bits = new DataView(new ArrayBuffer(8));
  function hash(x) {
    if (x === null || x === undefined) return 0;
    if (typeof x === 'string') return hInt(jhash(x));
    if (isLong(x)) return hLong(x);
    if (x instanceof Kw) return (hSym(x) + 0x9e3779b9) | 0;
    if (x === true) return 1231;
    if (x === false) return 1237;
    if (isDouble(x)) { const n = num(x); if (n === 0) return 0; bits.setFloat64(0, n); return bits.getInt32(0) ^ bits.getInt32(4); }
    if (x instanceof Chr) return x.c.charCodeAt(0);
    if (x instanceof Sym) return hSym(x);
    if (x instanceof Ratio) return hBig(x.a) ^ hBig(x.b);
    if (x instanceof Uuid) { const h = x.s.replace(/-/g, ''); let r = 0; for (let i = 0; i < 32; i += 8) r ^= parseInt(h.slice(i, i + 8), 16) | 0; return r; }
    if (isSeqential(x)) { let h = 1; let n = 0; for (const y of x) { h = (mul(31, h) + hash(y)) | 0; n++; } return coll(h, n); }
    if (x instanceof PMap) { let h = 0; for (const [k, v] of x.m.values()) h = (h + hash(new Vec([k, v]))) | 0; return coll(h, x.m.size); }
    if (x instanceof PSet) { let h = 0; for (const v of x.m.values()) h = (h + hash(v)) | 0; return coll(h, x.m.size); }
    return 0;
  }
  function byHash(entries) {
    // a hash map is a tree that five bits after the other of the hash lead through; nil comes first
    return entries.map((e) => [e, hash(e[0])]).sort(([a, x], [b, y]) => {
      if (a[0] === null) return -1;
      if (b[0] === null) return 1;
      if (x === y) return 0;
      for (let s = 0; s < 32; s += 5) { const d = ((x >>> s) & 31) - ((y >>> s) & 31); if (d) return d; }
      return 0;
    }).map(([e]) => e);
  }

  // --- a text for each value, the same for equal ones: what maps and sets find their keys by
  const others = new WeakMap(); let nextOther = 0;
  function id(x) {
    if (x === null || x === undefined) return '_';
    if (typeof x === 'string') return '"' + x;
    if (isLong(x)) return '#' + x;
    if (typeof x === 'boolean') return x ? 'T' : 'F';
    if (x instanceof Kw) return ':' + x.s;
    if (isDouble(x)) { const n = num(x); return Number.isNaN(n) ? 'N' + nextOther++ : 'd' + (n === 0 ? 0 : n); }
    if (x instanceof Chr) return 'c' + x.c;
    if (x instanceof Sym) return '$' + x.s;
    if (x instanceof Uuid) return 'u' + x.s;
    if (x instanceof Ratio) return 'r' + x.a + '/' + x.b;
    const part = (y) => { const s = id(y); return s.length + ',' + s; };
    if (isSeqential(x)) { let s = '('; for (const y of x) s += part(y); return s; }
    if (x instanceof PMap) return '{' + [...x.m.entries()].map(([k, e]) => k.length + ',' + k + part(e[1])).sort().join('');
    if (x instanceof PSet) return '%' + [...x.m.keys()].map((k) => k.length + ',' + k).sort().join('');
    if (typeof x === 'object' || typeof x === 'function') { if (!others.has(x)) others.set(x, 'o' + nextOther++); return others.get(x); }
    return '?' + String(x);
  }
  function eq(a, b) {
    if (a === undefined) a = null;
    if (b === undefined) b = null;
    if (a === b) return true;
    if (a === null || b === null || typeof a === 'string' || typeof b === 'string' || typeof a === 'boolean' || typeof b === 'boolean' || a instanceof Kw || b instanceof Kw) return false;
    if (nan(a) || nan(b)) return false;
    if (isSeqential(a) && isSeqential(b)) {
      const x = a[Symbol.iterator](); const y = b[Symbol.iterator]();
      for (;;) { const m = x.next(); const n = y.next(); if (m.done || n.done) return Boolean(m.done && n.done); if (!eq(m.value, n.value)) return false; }
    }
    return id(a) === id(b);
  }

  // --- maps and sets
  const entry = (m, k) => m.m.get(id(k));
  function put(m, k, v) { // a new map
    const key = id(k); const there = m.m.has(key);
    const n = new Map(m.m); const old = n.get(key);
    n.set(key, [there ? old[0] : k, v]);
    return new PMap(n, m.hashed || (!there && m.m.size >= 8));
  }
  const EMPTY = new PMap(new Map(), false);
  function map(kvs, hashed) {
    const m = new Map();
    for (let i = 0; i < kvs.length; i += 2) { const key = id(kvs[i]); const old = m.get(key); m.set(key, [old ? old[0] : kvs[i], kvs[i + 1]]); }
    return new PMap(m, hashed || false);
  }
  /** Pairs one after the other into a map that is still nobody's: like assoc!, and as quick. */
  function pour(from, pairs) {
    const m = new Map(from.m); let hashed = from.hashed;
    for (const [k, v] of pairs) { const key = id(k); const old = m.get(key); if (!old && m.size >= 8) hashed = hashed || true; m.set(key, [old ? old[0] : k, v]); }
    return new PMap(m, hashed);
  }
  const set = (a, how) => { const m = new Map(); for (const x of a) { const k = id(x); if (!m.has(k)) m.set(k, x); } return new PSet(m, how); };

  function* chars(s) { for (let i = 0; i < s.length; i++) yield chr(s[i]); }
  /** Anything that seq takes, to go through. */
  function each(x) {
    if (x === null || x === undefined) return [];
    if (typeof x === 'string') return chars(x);
    if (isColl(x)) return x;
    if (Array.isArray(x)) return x;
    return fail('IllegalArgumentException', 'Don\'t know how to go through ' + pr(x));
  }
  const all = (x) => (x instanceof Vec ? x.a : x instanceof Seq && x.off === 0 && x.src.it === null ? x.src.buf : [...each(x)]);
  function seq(x) {
    if (x === null || x === undefined) return null;
    if (x instanceof Seq) return x.src.has(x.off) ? (x.kind === 'lazy' ? new Seq(x.src, x.off, 'seq') : x) : null;
    if (x instanceof Vec) return seqOf(x.a);
    return seqOf([...each(x)]);
  }
  const rest = (x) => { const s = seq(x); return s === null || !s.src.has(s.off + 1) ? LIST0 : new Seq(s.src, s.off + 1, s.kind); };
  const next = (x) => { const s = seq(x); return s === null || !s.src.has(s.off + 1) ? null : new Seq(s.src, s.off + 1, s.kind); };
  const first = (x) => { if (x instanceof Vec) return x.a.length ? x.a[0] : null; for (const y of each(x)) return y; return null; };
  const count = (x) => (x === null || x === undefined ? 0 : typeof x === 'string' ? x.length : x instanceof Vec ? x.a.length : x instanceof PMap || x instanceof PSet ? x.m.size : x instanceof Seq ? (x.src.it === null || x.src.has(Infinity), Math.max(0, x.src.buf.length - x.off)) : fail('UnsupportedOperationException', 'count isn\'t there for ' + pr(x)));
  const NONE = {};
  const index = (k) => (isLong(k) ? Number(k) : typeof k === 'number' || k instanceof Dbl ? Math.trunc(num(k)) : -1);
  function get(m, k, d = null) {
    if (m instanceof PMap) { const e = entry(m, k); return e ? e[1] : d; }
    if (m instanceof Vec) { const i = isLong(k) ? Number(k) : -1; return i >= 0 && i < m.a.length ? m.a[i] : d; }
    if (m instanceof PSet) { const key = id(k); return m.m.has(key) ? m.m.get(key) : d; }
    if (typeof m === 'string') { const i = isNum(k) ? index(k) : -1; return i >= 0 && i < m.length ? chr(m[i]) : d; }
    return d;
  }
  function nth(c, i, d = NONE) {
    const n = isNum(i) ? index(i) : notNumber(i);
    if (c === null || c === undefined) return d === NONE ? null : d;
    if (typeof c === 'string') { if (n >= 0 && n < c.length) return chr(c[n]); }
    else if (c instanceof Vec) { if (n >= 0 && n < c.a.length) return c.a[n]; }
    else if (c instanceof Seq) { if (n >= 0 && c.src.has(c.off + n)) return c.src.buf[c.off + n]; }
    else fail('UnsupportedOperationException', 'nth isn\'t there for ' + pr(c));
    return d === NONE ? fail('IndexOutOfBoundsException', 'There is no item ' + n) : d;
  }
  function conj1(c, x) {
    if (c === null || c === undefined) return list([x]);
    if (c instanceof Vec) return new Vec(c.a.concat([x]));
    if (c instanceof PMap) {
      if (x === null) return c;
      if (x instanceof PMap) return pour(c, x.entries());
      if (x instanceof Vec && x.a.length === 2) return put(c, x.a[0], x.a[1]);
      return fail('IllegalArgumentException', 'A map takes a pair [key value] or a map, and not ' + pr(x));
    }
    if (c instanceof PSet) { if (c.m.has(id(x))) return c; const m = new Map(c.m); m.set(id(x), x); return new PSet(m, c.how); }
    if (c instanceof Seq) { const s = c; return new Seq(new Src([x], s.src.it === null && s.off === 0 ? s.src.buf[Symbol.iterator]() : s[Symbol.iterator]()), 0, c.kind === 'list' ? 'list' : 'seq'); }
    return fail('ClassCastException', pr(c) + ' isn\'t a collection');
  }
  function into(to, from) {
    if (to === null || to === undefined) to = LIST0;
    if (to instanceof Vec) return new Vec(to.a.concat(all(from)));
    if (to instanceof PMap) return pour(to, (function* () { for (const x of each(from)) { if (x instanceof Vec && x.a.length === 2) yield x.a; else if (x instanceof PMap) yield* x.entries(); else if (x !== null) fail('IllegalArgumentException', 'A map takes pairs [key value], and not ' + pr(x)); } })());
    if (to instanceof PSet) { const m = new Map(to.m); for (const x of each(from)) { const k = id(x); if (!m.has(k)) m.set(k, x); } return new PSet(m, to.how); }
    let out = to; for (const x of each(from)) out = conj1(out, x); return out;
  }
  function assoc(m, ...kvs) {
    if (kvs.length % 2) fail('IllegalArgumentException', 'assoc takes keys and values, two by two');
    let out = m;
    for (let i = 0; i < kvs.length; i += 2) {
      if (out === null || out === undefined) out = map([kvs[i], kvs[i + 1]]);
      else if (out instanceof PMap) out = put(out, kvs[i], kvs[i + 1]);
      else if (out instanceof Vec) {
        const n = isLong(kvs[i]) ? Number(kvs[i]) : fail('IllegalArgumentException', 'Key must be integer');
        if (n < 0 || n > out.a.length) fail('IndexOutOfBoundsException', 'There is no item ' + n);
        const a = out.a.slice(); a[n] = kvs[i + 1]; out = new Vec(a);
      } else fail('ClassCastException', 'assoc isn\'t there for ' + pr(out));
    }
    return out;
  }
  function dissoc(m, ...ks) {
    if (m === null || m === undefined) return null;
    if (!(m instanceof PMap)) fail('ClassCastException', 'dissoc isn\'t there for ' + pr(m));
    const n = new Map(m.m); for (const k of ks) n.delete(id(k));
    return n.size === m.m.size ? m : new PMap(n, m.hashed);
  }
  const contains = (c, k) => {
    if (c === null || c === undefined) return false;
    if (c instanceof PMap || c instanceof PSet) return c.m.has(id(k));
    if (c instanceof Vec) return isLong(k) && Number(k) >= 0 && Number(k) < c.a.length;
    if (typeof c === 'string') return isNum(k) && index(k) >= 0 && index(k) < c.length;
    return fail('IllegalArgumentException', 'contains? isn\'t there for ' + pr(c) + ': (some #{x} items) looks for an item');
  };

  // --- functions. A function knows how many values it takes, as on the JVM
  const wrong = (n) => fail('ArityException', 'Wrong number of args (' + n + ') passed to a function');
  const mark = (f, g) => { f.clj = true; return f; };
  const fn = (n, more, f) => mark(more ? (...a) => (a.length < n ? wrong(a.length) : f(...a)) : (...a) => (a.length !== n ? wrong(a.length) : f(...a)));
  const fns = (sigs) => mark((...a) => { const s = sigs.find((x) => !x[1] && x[0] === a.length) || sigs.find((x) => x[1] && a.length >= x[0]); return s ? s[2](...a) : wrong(a.length); });
  const bound = (f, s, p) => { const g = (...a) => f(s, p, ...a); g.clj = true; return g; };
  const restOf = (a) => (a.length ? seqOf(a) : null);
  const asMap = (x) => (x instanceof Seq || x === null || x === undefined ? (x instanceof Seq ? (count(x) === 1 && first(x) instanceof PMap ? first(x) : map(all(x))) : null) : x);
  function callable(f) {
    if (typeof f === 'function') return f;
    if (f instanceof Kw || f instanceof Sym) return (m, d) => get(m, f, d === undefined ? null : d);
    if (f instanceof PMap) return (k, d) => get(f, k, d === undefined ? null : d);
    if (f instanceof PSet) return (k) => get(f, k, null);
    if (f instanceof Vec) return (i) => nth(f, i);
    return f === null || f === undefined ? fail('NullPointerException', 'nil can\'t be called') : fail('ClassCastException', pr(f) + ' can\'t be called');
  }
  const call = (f, ...a) => callable(f)(...a);
  /** Hands a value to a handler that came as a prop. */
  const give = (f, s, p, x) => (f === null || f === undefined ? null : f(s, p, x === undefined ? null : x));
  const and = (a, f) => (t(a) ? f() : a);
  const or = (a, f) => (t(a) ? a : f());

  // --- text
  const LAZY = 'str of a lazy sequence isn\'t its items, on the server neither: use (apply str items), (str/join ", " items) or (pr-str items)';
  const quote = (s) => '"' + s.replace(/[\\"\n\t\r\f\b]/g, (c) => ({ '\\': '\\\\', '"': '\\"', '\n': '\\n', '\t': '\\t', '\r': '\\r', '\f': '\\f', '\b': '\\b' })[c]) + '"';
  const CHARS = { '\n': 'newline', ' ': 'space', '\t': 'tab', '\r': 'return', '\f': 'formfeed', '\b': 'backspace' };
  function pr(x) { return write(x, true); }
  function write(x, readably) {
    if (x === null || x === undefined) return 'nil';
    if (typeof x === 'string') return readably ? quote(x) : x;
    if (isDouble(x)) { const n = num(x); return Number.isFinite(n) ? dstr(n) : '##' + (Number.isNaN(n) ? 'NaN' : n > 0 ? 'Inf' : '-Inf'); }
    if (x instanceof Chr) return readably ? '\\' + (CHARS[x.c] || x.c) : x.c;
    if (x instanceof Vec) return '[' + x.a.map((y) => write(y, readably)).join(' ') + ']';
    if (x instanceof Seq) return '(' + [...x].map((y) => write(y, readably)).join(' ') + ')';
    if (x instanceof PSet) return '#{' + x.items().map((y) => write(y, readably)).join(' ') + '}';
    if (x instanceof PMap) return '{' + x.entries().map(([k, v]) => write(k, readably) + ' ' + write(v, readably)).join(', ') + '}';
    if (x instanceof Rgx) return '#"' + x.s + '"';
    if (x instanceof Uuid) return readably ? '#uuid "' + x.s + '"' : x.s;
    return str1(x);
  }
  function str1(x) {
    if (x === null || x === undefined) return '';
    if (typeof x === 'string') return x;
    if (typeof x === 'number' && Number.isInteger(x)) return String(x);
    if (typeof x === 'bigint' || typeof x === 'boolean') return String(x);
    if (isDouble(x)) return dstr(num(x));
    if (x instanceof Kw) return ':' + x.s;
    if (x instanceof Chr) return x.c;
    if (x instanceof Sym || x instanceof Uuid || x instanceof Rgx) return x.s;
    if (x instanceof Ratio) return x.a + '/' + x.b;
    if (x instanceof Seq && x.kind === 'lazy') return fail('IllegalArgumentException', LAZY);
    if (isColl(x)) return write(x, true);
    if (x instanceof Html) return x.$h;
    if (x instanceof Error) return fail('IllegalArgumentException', 'An error isn\'t text: (ex-message e) is');
    if (typeof x === 'function') return fail('IllegalArgumentException', 'A function isn\'t text');
    return String(x);
  }
  const str = (...xs) => { let s = ''; for (const x of xs) s += str1(x); return s; };

  // --- order
  const cmpStr = (a, b) => { const n = Math.min(a.length, b.length); for (let i = 0; i < n; i++) { const d = a.charCodeAt(i) - b.charCodeAt(i); if (d) return d; } return a.length - b.length; };
  const cmpNamed = (a, b) => { if (a.s === b.s) return 0; if (a.ns === null && b.ns !== null) return -1; if (a.ns !== null) { if (b.ns === null) return 1; const c = cmpStr(a.ns, b.ns); if (c) return c; } return cmpStr(a.name, b.name); };
  function compare(a, b) {
    if (a === undefined) a = null;
    if (b === undefined) b = null;
    if (a === b) return 0;
    if (a === null) return -1;
    if (b === null) return 1;
    if (isNum(a)) return isNum(b) ? cmpNum(a, b) : fail('ClassCastException', pr(a) + ' and ' + pr(b) + ' have no order');
    if (typeof a === 'string' && typeof b === 'string') return cmpStr(a, b);
    if (a instanceof Kw && b instanceof Kw) return cmpNamed(a, b);
    if (a instanceof Sym && b instanceof Sym) return cmpNamed(a, b);
    if (a instanceof Chr && b instanceof Chr) return a.c.charCodeAt(0) - b.c.charCodeAt(0);
    if (typeof a === 'boolean' && typeof b === 'boolean') return a ? 1 : -1;
    if (a instanceof Uuid && b instanceof Uuid) return cmpStr(a.s, b.s);
    if (a instanceof Vec && b instanceof Vec) { if (a.a.length !== b.a.length) return a.a.length < b.a.length ? -1 : 1; for (let i = 0; i < a.a.length; i++) { const c = compare(a.a[i], b.a[i]); if (c) return c; } return 0; }
    return fail('ClassCastException', pr(a) + ' and ' + pr(b) + ' have no order');
  }
  const comparator = (f) => { const g = callable(f); return (a, b) => { const x = g(a, b); if (typeof x === 'boolean') return x ? -1 : t(g(b, a)) ? 1 : 0; return Math.trunc(num(x)); }; };

  // --- sequences
  const lz = (f) => (...a) => { const c = a.length; return lazy(() => f(...a, c)); };
  const need = (what, a, n) => (a.length < n ? fail('ArityException', what + ' without a collection makes a transducer, which isn\'t there in the browser') : a);
  function* mapping(f, colls) {
    f = callable(f);
    if (colls.length === 1) { for (const x of each(colls[0])) yield f(x); return; }
    const its = colls.map((c) => each(c)[Symbol.iterator]());
    for (;;) { const row = []; for (const it of its) { const n = it.next(); if (n.done) return; row.push(n.value); } yield f(...row); }
  }
  const mapv = (f, ...c) => { if (c.length === 1) { f = callable(f); const out = []; for (const x of each(c[0])) out.push(f(x)); return new Vec(out); } return new Vec([...mapping(f, c)]); };
  function reduce(f, ...a) {
    const g = callable(f);
    const it = each(a[a.length - 1])[Symbol.iterator]();
    let acc;
    if (a.length === 2) acc = a[0];
    else { const n = it.next(); if (n.done) return g(); acc = n.value; }
    for (let n = it.next(); !n.done; n = it.next()) { acc = g(acc, n.value); if (acc instanceof Reduced) return acc.v; }
    return acc;
  }
  class Reduced { constructor(v) { this.v = v; } }
  function* parts(n, step, pad, c, whole2) {
    n = Number(n); step = Number(step);
    const xs = each(c)[Symbol.iterator](); let buf = []; let skip = 0;
    for (let m = xs.next(); !m.done; m = xs.next()) {
      if (skip > 0) { skip--; continue; }
      buf.push(m.value);
      if (buf.length === n) { yield list(buf); if (step < n) buf = buf.slice(step); else { skip = step - n; buf = []; } }
    }
    if (whole2) { while (buf.length) { yield list(buf); buf = buf.slice(step); } }
    else if (pad !== NONE && buf.length) { const p = [...each(pad)].slice(0, n - buf.length); yield list(buf.concat(p)); }
  }
  function range(...a) {
    if (a.length === 0) return lazy(function* () { for (let i = 0; ; i++) yield i; });
    const [from, to, step] = a.length === 1 ? [0, a[0], 1] : [a[0], a[1], a.length > 2 ? a[2] : 1];
    const up = num(step) > 0;
    const s = lazy(function* () { for (let i = from; num(step) === 0 ? !eq(from, to) : up ? lt(i, to) : lt(to, i); i = arith('+', i, step)) yield i; });
    s.kind = 'seq'; // (a range writes itself out)
    return s.src.has(0) ? s : LIST0;
  }
  const flat = function* (x) { for (const y of each(x)) { if (isSeqential(y)) yield* flat(y); else yield y; } };
  const keyval = (e) => (e instanceof Vec && e.a.length === 2 ? e.a : fail('ClassCastException', pr(e) + ' isn\'t an entry of a map'));
  const sortWith = (cmp, c) => { const a = [...each(c)].sort(cmp); return a.length ? new Seq(new Src(a, null), 0, 'seq') : LIST0; };
  const best = (dir) => (f, x, ...more) => { f = callable(f); let b = x; let v = f(x); for (const y of more) { const w = f(y); if (dir > 0 ? !lt(w, v) : !lt(v, w)) { b = y; v = w; } } return b; };
  const names = (x) => (typeof x === 'string' ? x : x instanceof Kw || x instanceof Sym ? x.name : fail('ClassCastException', pr(x) + ' has no name'));
  const updateIn = (m, ks, f) => { const [k, ...more] = ks; return assoc(m, k, more.length ? updateIn(get(m, k), more, f) : f(get(m, k))); };
  const toInt = (x) => (x instanceof Chr ? x.c.charCodeAt(0) : isLong(x) ? x : x instanceof Ratio ? norm(x.a / x.b) : isDouble(x) ? (Number.isFinite(num(x)) && Math.abs(num(x)) < 9.3e18 ? norm(BigInt(Math.trunc(num(x)))) : fail('IllegalArgumentException', 'Value out of range for long: ' + dstr(num(x)))) : notNumber(x));
  const bit = (f) => (...a) => norm(BigInt.asIntN(64, a.map((x) => (isLong(x) ? BigInt(x) : fail('IllegalArgumentException', 'bit operation not supported for: ' + pr(x)))).reduce(f)));
  const isEmpty = (x) => seq(x) === null;
  const NUMBER = /^[\x00-\x20]*[+-]?(?:NaN|Infinity|(?:(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)[fFdD]?)[\x00-\x20]*$/;
  const text = (what, s) => (typeof s === 'string' ? s : fail(s === null || s === undefined ? 'NullPointerException' : 'IllegalArgumentException', what + ' takes text, and not ' + pr(s)));
  const toDouble = (s) => dbl(Number(s.replace(/[\x00-\x20]/g, '').replace(/[fFdD]$/, (c) => (/nity$/.test(s) ? c : ''))));
  const toLong = (s) => (/^[+-]?\d+$/.test(s) ? BigInt(s.replace(/^\+/, '')) : null);

  // --- format
  const shortest = (n) => { // digits and where the point stands
    const [m, e] = Math.abs(n).toExponential().split('e');
    return [m.replace('.', ''), Number(e) + 1];
  };
  function fixed(n, places) { // half up on the shortest digits, as java.util.Formatter
    let [d, p] = shortest(n);
    if (n === 0) { d = '0'; p = 1; }
    if (p <= 0) { d = '0'.repeat(1 - p) + d; p = 1; }
    if (d.length < p) d += '0'.repeat(p - d.length);
    let whole2 = d.slice(0, p); let frac = d.slice(p);
    if (frac.length > places) {
      const up = frac[places] >= '5';
      const kept = whole2 + frac.slice(0, places);
      const v = String(BigInt(kept) + (up ? 1n : 0n)).padStart(kept.length, '0');
      whole2 = v.slice(0, v.length - places); frac = v.slice(v.length - places);
    } else frac = frac.padEnd(places, '0');
    return places ? whole2 + '.' + frac : whole2;
  }
  function format(f, ...args) {
    let i = 0;
    return text('format', f).replace(/%(\d+\$)?([-#+ 0,(]*)(\d+)?(\.\d+)?([a-zA-Z%])/g, (all2, pos, flags, width, prec, c) => {
      if (c === 'n') return '\n';
      if (c === '%') return '%';
      if (/[#( ]/.test(flags)) notThere('The format ' + all2);
      const at = pos ? parseInt(pos, 10) - 1 : i++;
      if (at >= args.length) fail('MissingFormatArgumentException', 'Format specifier \'' + all2 + '\'');
      const x = args[at];
      const bad = () => fail('IllegalFormatConversionException', all2 + ' doesn\'t fit ' + pr(x));
      let s;
      if (c === 's' || c === 'S') { s = x === null || x === undefined ? 'null' : x instanceof Seq && x.kind === 'lazy' ? fail('IllegalArgumentException', LAZY) : str1(x); if (prec) s = s.slice(0, Number(prec.slice(1))); if (c === 'S') s = s.toUpperCase(); }
      else if (c === 'd') s = x === null ? 'null' : isLong(x) ? String(x) : bad();
      else if (c === 'x' || c === 'X') { s = isLong(x) ? BigInt.asUintN(64, BigInt(x)).toString(16) : bad(); if (c === 'X') s = s.toUpperCase(); }
      else if (c === 'f') { if (x === null) s = 'null'; else { if (!isDouble(x)) bad(); const n = num(x); s = Number.isFinite(n) ? (n < 0 || Object.is(n, -0) ? '-' : '') + fixed(n, prec ? Number(prec.slice(1)) : 6) : n > 0 ? 'Infinity' : n < 0 ? '-Infinity' : 'NaN'; } }
      else if (c === 'b') s = String(t(x));
      else if (c === 'c') s = x instanceof Chr ? x.c : bad();
      else return notThere('The format ' + all2);
      if ((c === 'd' || c === 'f') && x !== null) {
        if (flags.includes(',')) s = s.replace(/^(-?)(\d+)/, (_, m, n) => m + n.replace(/\B(?=(\d{3})+$)/g, ','));
        if (flags.includes('+') && !s.startsWith('-')) s = '+' + s;
        if (flags.includes('0') && width) { const m = /^[+-]/.test(s) ? s[0] : ''; s = m + s.slice(m.length).padStart(Number(width) - m.length, '0'); }
      }
      return width ? (flags.includes('-') ? s.padEnd(Number(width)) : s.padStart(Number(width))) : s;
    });
  }

  // --- regular expressions: Java's, in the part that JavaScript has too (the compiler refuses the rest)
  function rx(p, flags = '') {
    if (!(p instanceof Rgx)) fail('ClassCastException', pr(p) + ' isn\'t a regular expression');
    if (!p.js) {
      let s = p.s; let f = 'g';
      const m = /^\(\?([ims]+)\)/.exec(s);
      if (m) { s = s.slice(m[0].length); f += m[1]; }
      let out = ''; let cls = false;
      for (let i = 0; i < s.length; i++) {
        const c = s[i];
        if (c === '\\') { const n = s[++i]; out += n === 's' ? (cls ? ' \\t\\n\\x0B\\f\\r' : '[ \\t\\n\\x0B\\f\\r]') : n === 'S' && !cls ? '[^ \\t\\n\\x0B\\f\\r]' : '\\' + n; }
        else if (c === '[' && !cls) { cls = true; out += c; }
        else if (c === ']' && cls) { cls = false; out += c; }
        else if (c === '$' && !cls && !f.includes('m')) out += '(?=(?:\\r\\n|[\\n\\r\\u0085\\u2028\\u2029])?(?![\\s\\S]))';
        else out += c;
      }
      p.js = [out, f];
    }
    return new RegExp(flags === '^$' ? '^(?:' + p.js[0] + ')(?![\\s\\S])' : p.js[0], p.js[1]);
  }
  const groups = (m) => (m.length === 1 ? m[0] : new Vec(Array.from(m, (x) => (x === undefined ? null : x))));
  const strOf = (x) => text('This', x);

  // --- clojure.core
  const NOARG = (what) => () => fail('ArityException', what);
  const c = {
    '+': (...a) => { let r = 0; for (const x of a) r = arith('+', r, x); return r; },
    '-': (a, ...b) => { if (!b.length) return arith('-', 0, a); let r = a; for (const x of b) r = arith('-', r, x); return r; },
    '*': (...a) => { let r = 1; for (const x of a) r = arith('*', r, x); return r; },
    '/': (a, ...b) => { if (!b.length) return divide(1, a); let r = a; for (const x of b) r = divide(r, x); return r; },
    inc: (a) => arith('+', a, 1), dec: (a) => arith('-', a, 1),
    quot: (a, b) => whole('q', a, b), rem: (a, b) => whole('r', a, b), mod,
    max: (a, ...b) => { let r = isNum(a) ? a : notNumber(a); for (const x of b) { if (nan(r)) return r; r = nan(x) || lt(r, x) ? x : r; } return r; },
    min: (a, ...b) => { let r = isNum(a) ? a : notNumber(a); for (const x of b) { if (nan(r)) return r; r = nan(x) || lt(x, r) ? x : r; } return r; },
    abs: (a) => (isDouble(a) ? dbl(Math.abs(num(a))) : lt(a, 0) ? (a === MIN ? a : arith('-', 0, a)) : a),
    '=': (a, ...b) => { let x = a; for (const y of b) { if (!eq(x, y)) return false; x = y; } return true; },
    '==': chain((a, b) => !(nan(a) || nan(b)) && cmpNum(a, b) === 0),
    'not=': (...a) => !c['='](...a),
    '<': chain(lt), '>': chain((a, b) => lt(b, a)), '<=': chain(le), '>=': chain((a, b) => le(b, a)),
    compare, 'zero?': (a) => num(a) === 0, 'pos?': (a) => num(a) > 0, 'neg?': (a) => num(a) < 0,
    'even?': (a) => (isLong(a) ? BigInt(a) % 2n === 0n : fail('IllegalArgumentException', 'Argument must be an integer: ' + pr(a))), 'odd?': (a) => !c['even?'](a),
    'identical?': (a, b) => a === b, not: (a) => !t(a), 'true?': (a) => a === true, 'false?': (a) => a === false, 'nil?': (a) => a === null || a === undefined, 'some?': (a) => a !== null && a !== undefined,
    boolean: t, 'number?': isNum, 'integer?': isLong, 'int?': isLong, 'float?': isDouble, 'double?': isDouble, 'ratio?': (a) => a instanceof Ratio, 'rational?': (a) => isLong(a) || a instanceof Ratio,
    'pos-int?': (a) => isLong(a) && a > 0, 'neg-int?': (a) => isLong(a) && a < 0, 'nat-int?': (a) => isLong(a) && a >= 0,
    'string?': (a) => typeof a === 'string', 'char?': (a) => a instanceof Chr, 'keyword?': (a) => a instanceof Kw, 'symbol?': (a) => a instanceof Sym,
    'map?': (a) => a instanceof PMap, 'vector?': (a) => a instanceof Vec, 'set?': (a) => a instanceof PSet, 'list?': (a) => a instanceof Seq && a.kind === 'list', 'seq?': (a) => a instanceof Seq,
    'coll?': isColl, 'sequential?': isSeqential, 'associative?': (a) => a instanceof PMap || a instanceof Vec, 'counted?': (a) => isColl(a) && !(a instanceof Seq && a.kind === 'lazy'),
    'fn?': (a) => typeof a === 'function', 'ifn?': (a) => typeof a === 'function' || a instanceof Kw || a instanceof Sym || a instanceof Vec || a instanceof PMap || a instanceof PSet,
    'empty?': isEmpty, 'any?': () => true, 'boolean?': (a) => typeof a === 'boolean', 'map-entry?': (a) => a instanceof Vec && a.a.length === 2, 'reversible?': (a) => a instanceof Vec, 'indexed?': (a) => a instanceof Vec,
    'seqable?': (a) => a === null || typeof a === 'string' || isColl(a), 'ident?': (a) => a instanceof Kw || a instanceof Sym, 'simple-keyword?': (a) => a instanceof Kw && a.ns === null, 'qualified-keyword?': (a) => a instanceof Kw && a.ns !== null,
    'NaN?': (a) => Number.isNaN(num(a)), 'infinite?': (a) => Math.abs(num(a)) === Infinity,
    str, 'pr-str': (...a) => a.map(pr).join(' '), 'print-str': (...a) => a.map((x) => write(x, false)).join(' '),
    name: names, namespace: (x) => (x instanceof Kw || x instanceof Sym ? x.ns : fail('ClassCastException', pr(x) + ' has no namespace')),
    keyword: (...a) => (a.length === 2 ? kw((a[0] === null ? '' : a[0] + '/') + a[1]) : typeof a[0] === 'string' ? kw(a[0]) : a[0] instanceof Kw ? a[0] : a[0] instanceof Sym ? kw(a[0].s) : null),
    symbol: (...a) => (a.length === 2 ? sym((a[0] === null ? '' : a[0] + '/') + a[1]) : typeof a[0] === 'string' ? sym(a[0]) : a[0] instanceof Sym ? a[0] : a[0] instanceof Kw ? sym(a[0].s) : fail('IllegalArgumentException', 'no conversion to symbol')),
    subs: (s, a, b) => { s = strOf(s); a = Number(a); b = b === undefined ? s.length : Number(b); return a < 0 || b > s.length || a > b ? fail('StringIndexOutOfBoundsException', 'begin ' + a + ', end ' + b + ', length ' + s.length) : s.slice(a, b); },
    format,
    char: (x) => (x instanceof Chr ? x : isNum(x) && num(x) >= 0 && num(x) <= 65535 ? chr(String.fromCharCode(Math.trunc(num(x)))) : fail('IllegalArgumentException', 'Value out of range for char: ' + pr(x))),
    int: (x) => { const n = toInt(x); return n >= -2147483648 && n <= 2147483647 ? n : fail('IllegalArgumentException', 'Value out of range for int: ' + pr(x)); },
    long: toInt, double: (x) => dbl(num(x)), rand: (n) => dbl(Math.random() * (n === undefined ? 1 : num(n))), 'rand-int': (n) => Math.trunc(Math.random() * num(n)), 'rand-nth': (x) => nth(x, Math.floor(Math.random() * count(x))),
    'random-uuid': () => uuid(global.crypto && global.crypto.randomUUID ? global.crypto.randomUUID() : 'xxxxxxxx-xxxx-4xxx-axxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16))),
    'parse-long': (s) => { const n = toLong(text('parse-long', s)); return n === null || n > MAX || n < MIN ? null : norm(n); },
    'parse-double': (s) => (NUMBER.test(text('parse-double', s)) ? toDouble(s) : null),
    'parse-boolean': (s) => (text('parse-boolean', s) === 'true' ? true : s === 'false' ? false : null),
    'parse-uuid': (s) => (/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(text('parse-uuid', s)) ? uuid(s.toLowerCase()) : null),
    'bit-and': bit((a, b) => a & b), 'bit-or': bit((a, b) => a | b), 'bit-xor': bit((a, b) => a ^ b), 'bit-not': bit((a) => a) && ((a) => norm(~BigInt(a))),
    'bit-shift-left': (a, n) => norm(BigInt.asIntN(64, BigInt(a) << (BigInt(n) & 63n))), 'bit-shift-right': (a, n) => norm(BigInt(a) >> (BigInt(n) & 63n)), 'bit-test': (a, n) => ((BigInt(a) >> (BigInt(n) & 63n)) & 1n) === 1n,
    first, second: (x) => first(next(x)), last: (x) => { let l = null; for (const y of each(x)) l = y; return l; }, rest, next, ffirst: (x) => first(first(x)), fnext: (x) => first(next(x)), nfirst: (x) => next(first(x)), nnext: (x) => next(next(x)),
    nth, nthrest: (x, n) => { let s = x; for (let i = Number(n); i > 0; i--) { if (seq(s) === null) break; s = rest(s); } return s; }, nthnext: (x, n) => { let s = seq(x); for (let i = Number(n); i > 0 && s !== null; i--) s = next(s); return s; },
    cons: (x, s) => new Seq(new Src([x], each(s)[Symbol.iterator]()), 0, 'seq'),
    conj: (...a) => { if (!a.length) return vec([]); let r = a[0]; for (let i = 1; i < a.length; i++) r = conj1(r, a[i]); return r; },
    seq, empty: (x) => (x instanceof Vec ? vec([]) : x instanceof PMap ? new PMap(new Map(), x.hashed) : x instanceof PSet ? set([], x.how) : x instanceof Seq ? LIST0 : null),
    into: (...a) => (a.length === 0 ? vec([]) : a.length === 1 ? a[0] : a.length === 2 ? into(a[0], a[1]) : notThere('into with a transducer')),
    count, get, 'get-in': (m, ks, d) => { let x = m; for (const k of each(ks)) { x = get(x, k, NONE); if (x === NONE) return d === undefined ? null : d; } return x; },
    assoc, 'assoc-in': (m, ks, v) => updateIn(m, all(ks), () => v), update: (m, k, f, ...a) => assoc(m, k, callable(f)(get(m, k), ...a)), 'update-in': (m, ks, f, ...a) => updateIn(m, all(ks), (x) => callable(f)(x, ...a)),
    dissoc, disj: (s, ...xs) => { if (s === null) return null; const m = new Map(s.m); for (const x of xs) m.delete(id(x)); return new PSet(m, s.how); },
    'contains?': contains, find: (m, k) => { if (m instanceof Vec) return contains(m, k) ? vec([k, get(m, k)]) : null; const e = m === null ? null : entry(m, k); return e ? new Vec(e) : null; },
    'select-keys': (m, ks) => { let out = EMPTY; for (const k of each(ks)) { if (m === null) break; if (m instanceof PMap) { const e = entry(m, k); if (e) out = put(out, e[0], e[1]); } else if (contains(m, k)) out = put(out, k, get(m, k)); } return out; },
    keys: (m) => seqOf([...each(m)].map((e) => keyval(e)[0])), vals: (m) => seqOf([...each(m)].map((e) => keyval(e)[1])), key: (e) => keyval(e)[0], val: (e) => keyval(e)[1],
    merge: (...ms) => { if (!ms.some(t)) return null; let r = ms[0] === null || ms[0] === false ? EMPTY : ms[0]; for (const m of ms.slice(1)) r = conj1(r, m); return r; },
    'merge-with': (f, ...ms) => { if (!ms.some(t)) return null; f = callable(f); let r = ms[0] || EMPTY; for (const m of ms.slice(1)) for (const e of each(m)) { const [k, v] = keyval(e); const o = entry(r, k); r = put(r, k, o ? f(o[1], v) : v); } return r; },
    zipmap: (ks, vs) => { const b = each(vs)[Symbol.iterator](); const out = []; for (const k of each(ks)) { const n = b.next(); if (n.done) break; out.push([k, n.value]); } return pour(EMPTY, out); },
    'hash-map': (...a) => (a.length ? map(a, true) : EMPTY), 'array-map': (...a) => map(a), 'hash-set': (...a) => set(a), 'sorted-map': (...a) => map(a, SORTED), 'sorted-set': (...a) => set(a, SORTED), 'sorted?': (x) => (x instanceof PMap && x.hashed === SORTED) || (x instanceof PSet && x.how === SORTED), set: (x) => set(each(x)), vec: (x) => new Vec([...each(x)]), vector: (...a) => new Vec(a), list: (...a) => list(a),
    'list*': (...a) => seqOf([...a.slice(0, -1), ...each(a[a.length - 1])]),
    peek: (x) => (x === null ? null : x instanceof Vec ? (x.a.length ? x.a[x.a.length - 1] : null) : first(x)), pop: (x) => (x === null ? null : isEmpty(x) ? fail('IllegalStateException', 'Can\'t pop empty ' + (x instanceof Vec ? 'vector' : 'list')) : x instanceof Vec ? new Vec(x.a.slice(0, -1)) : rest(x)),
    subvec: (v, a, b) => { a = Number(a); b = b === undefined ? v.a.length : Number(b); return a < 0 || b > v.a.length || a > b ? fail('IndexOutOfBoundsException', null) : new Vec(v.a.slice(a, b)); },
    reverse: (x) => list([...each(x)].reverse()), rseq: (x) => seqOf([...each(x)].reverse()),
    map: (f, ...a) => { need('map', a, 1); return lazy(() => mapping(f, a)); }, mapv,
    'map-indexed': (f, ...a) => { need('map-indexed', a, 1); f = callable(f); return lazy(function* () { let i = 0; for (const x of each(a[0])) yield f(i++, x); }); },
    mapcat: (f, ...a) => { need('mapcat', a, 1); return lazy(function* () { for (const x of mapping(f, a)) yield* each(x); }); },
    filter: (f, ...a) => { need('filter', a, 1); f = callable(f); return lazy(function* () { for (const x of each(a[0])) if (t(f(x))) yield x; }); },
    filterv: (f, x) => { f = callable(f); return new Vec([...each(x)].filter((y) => t(f(y)))); },
    remove: (f, ...a) => { need('remove', a, 1); f = callable(f); return lazy(function* () { for (const x of each(a[0])) if (!t(f(x))) yield x; }); },
    keep: (f, ...a) => { need('keep', a, 1); f = callable(f); return lazy(function* () { for (const x of each(a[0])) { const y = f(x); if (y !== null && y !== undefined) yield y; } }); },
    'keep-indexed': (f, ...a) => { need('keep-indexed', a, 1); f = callable(f); return lazy(function* () { let i = 0; for (const x of each(a[0])) { const y = f(i++, x); if (y !== null && y !== undefined) yield y; } }); },
    reduce, 'reduce-kv': (f, init, m) => { f = callable(f); let r = init; if (m instanceof Vec) m.a.forEach((v, i) => { r = f(r, i, v); }); else for (const e of each(m)) { r = f(r, e.a[0], e.a[1]); if (r instanceof Reduced) return r.v; } return r; },
    reductions: (f, ...a) => { f = callable(f); return lazy(function* () { const it = each(a[a.length - 1])[Symbol.iterator](); let r; if (a.length === 2) r = a[0]; else { const n = it.next(); if (n.done) { yield f(); return; } r = n.value; } yield r; for (let n = it.next(); !n.done; n = it.next()) { r = f(r, n.value); yield r; } }); },
    reduced: (x) => new Reduced(x),
    take: (n, ...a) => { need('take', a, 1); return lazy(function* () { let i = num(n); if (i <= 0) return; for (const x of each(a[0])) { yield x; if (--i <= 0) return; } }); },
    'take-while': (f, ...a) => { need('take-while', a, 1); f = callable(f); return lazy(function* () { for (const x of each(a[0])) { if (!t(f(x))) return; yield x; } }); },
    'take-last': (n, x) => { const xs = [...each(x)]; n = Number(n); return n <= 0 ? null : seqOf(xs.slice(Math.max(0, xs.length - n))); },
    'take-nth': (n, ...a) => { need('take-nth', a, 1); return lazy(function* () { let i = 0; for (const x of each(a[0])) if (i++ % Number(n) === 0) yield x; }); },
    drop: (n, ...a) => { need('drop', a, 1); return lazy(function* () { let i = num(n); for (const x of each(a[0])) { if (i > 0) i--; else yield x; } }); },
    'drop-while': (f, ...a) => { need('drop-while', a, 1); f = callable(f); return lazy(function* () { let on = true; for (const x of each(a[0])) { if (on && t(f(x))) continue; on = false; yield x; } }); },
    'drop-last': (...a) => { const [n, x] = a.length === 1 ? [1, a[0]] : a; return lazy(function* () { const xs = [...each(x)]; yield* xs.slice(0, Math.max(0, xs.length - Math.max(0, Number(n)))); }); },
    butlast: (x) => seqOf([...each(x)].slice(0, -1)),
    'split-at': (n, x) => vec([c.take(n, x), c.drop(n, x)]), 'split-with': (f, x) => vec([c['take-while'](f, x), c['drop-while'](f, x)]),
    partition: (n, ...a) => { need('partition', a, 1); return lazy(() => parts(n, a.length > 1 ? a[0] : n, a.length > 2 ? a[1] : NONE, a[a.length - 1], false)); },
    'partition-all': (n, ...a) => { need('partition-all', a, 1); return lazy(() => parts(n, a.length > 1 ? a[0] : n, NONE, a[a.length - 1], true)); },
    'partition-by': (f, ...a) => { need('partition-by', a, 1); f = callable(f); return lazy(function* () { let buf = []; let k; for (const x of each(a[0])) { const v = f(x); if (buf.length && !eq(v, k)) { yield seqOf(buf); buf = []; } k = v; buf.push(x); } if (buf.length) yield seqOf(buf); }); },
    'group-by': (f, x) => { f = callable(f); const g = new Map(); for (const y of each(x)) { const k = f(y); const i = id(k); if (!g.has(i)) g.set(i, [k, []]); g.get(i)[1].push(y); } return pour(EMPTY, [...g.values()].map(([k, v]) => [k, new Vec(v)])); },
    frequencies: (x) => { const g = new Map(); for (const y of each(x)) { const i = id(y); if (g.has(i)) g.get(i)[1]++; else g.set(i, [y, 1]); } return pour(EMPTY, g.values()); },
    distinct: (...a) => { need('distinct', a, 1); return lazy(function* () { const s = new Set(); for (const x of each(a[0])) { const i = id(x); if (!s.has(i)) { s.add(i); yield x; } } }); },
    dedupe: (...a) => { need('dedupe', a, 1); return lazy(function* () { let l = NONE; for (const x of each(a[0])) { if (l === NONE || !eq(l, x)) yield x; l = x; } }); },
    interleave: (...a) => lazy(function* () { for (const v of mapping((...x) => x, a.length === 1 ? [a[0], a[0]] : a)) yield* (a.length === 1 ? [v[0]] : v); }),
    interpose: (s, ...a) => { need('interpose', a, 1); return lazy(function* () { let on = false; for (const x of each(a[0])) { if (on) yield s; on = true; yield x; } }); },
    concat: (...a) => lazy(function* () { for (const x of a) yield* each(x); }), flatten: (x) => lazy(() => (isSeqential(x) ? flat(x) : [][Symbol.iterator]())),
    sort: (...a) => (a.length === 1 ? sortWith(compare, a[0]) : sortWith(comparator(a[0]), a[1])),
    'sort-by': (f, ...a) => { f = callable(f); const cmp = a.length === 1 ? compare : comparator(a[0]); return sortWith((x, y) => cmp(f(x), f(y)), a[a.length - 1]); },
    range, repeat: (...a) => lazy(function* () { for (let i = a.length === 1 ? Infinity : num(a[0]); i > 0; i--) yield a[a.length - 1]; }), repeatedly: (...a) => { const f = callable(a[a.length - 1]); return lazy(function* () { for (let i = a.length === 1 ? Infinity : num(a[0]); i > 0; i--) yield f(); }); },
    iterate: (f, x) => { f = callable(f); return lazy(function* () { for (let y = x; ; y = f(y)) yield y; }); }, cycle: (x) => lazy(function* () { const xs = [...each(x)]; while (xs.length) yield* xs; }),
    some: (f, x) => { f = callable(f); for (const y of each(x)) { const r = f(y); if (t(r)) return r; } return null; }, 'every?': (f, x) => { f = callable(f); for (const y of each(x)) if (!t(f(y))) return false; return true; },
    'not-every?': (f, x) => !c['every?'](f, x), 'not-any?': (f, x) => !t(c.some(f, x)),
    apply: (f, ...a) => callable(f)(...a.slice(0, -1), ...each(a[a.length - 1])), partial: (f, ...a) => (...b) => callable(f)(...a, ...b),
    comp: (...fs) => (...a) => { if (!fs.length) return a[0]; let r = callable(fs[fs.length - 1])(...a); for (let i = fs.length - 2; i >= 0; i--) r = callable(fs[i])(r); return r; },
    complement: (f) => (...a) => !t(callable(f)(...a)), constantly: (x) => () => x, identity: (x) => x, juxt: (...fs) => (...a) => vec(fs.map((f) => callable(f)(...a))), fnil: (f, ...ds) => (...a) => callable(f)(...a.map((x, i) => (x === null && i < ds.length ? ds[i] : x))),
    'every-pred': (...fs) => (...a) => a.every((x) => fs.every((f) => t(callable(f)(x)))), 'some-fn': (...fs) => (...a) => { let r = null; for (const x of a) for (const f of fs) { r = callable(f)(x); if (t(r)) return r; } return r; },
    'max-key': best(1), 'min-key': best(-1),
    'run!': (f, x) => { f = callable(f); for (const y of each(x)) f(y); return null; }, doall: (x) => { count(x); return x; }, dorun: (x) => { count(x); return null; },
    'tree-seq': (b, k, x) => { b = callable(b); k = callable(k); return lazy(function* walk(y = x) { yield y; if (t(b(y))) for (const z of each(k(y))) yield* walk(z); }); },
    'distinct?': (...a) => new Set(a.map(id)).size === a.length, replace: (m, x) => { const f = (y) => { if (m instanceof PMap) { const e = entry(m, y); return e ? e[1] : y; } return contains(m, y) ? get(m, y) : y; }; return x instanceof Vec ? mapv(f, x) : c.map(f, x); },
    'update-vals': (m, f) => { f = callable(f); if (m.hashed === SORTED) return pour(EMPTY, m.entries().map(([k, v]) => [k, f(v)])); const n = new Map(); for (const [i, [k, v]] of m.m) n.set(i, [k, f(v)]); return new PMap(n, m.hashed); }, 'update-keys': (m, f) => { f = callable(f); return pour(EMPTY, m.entries().map(([k, v]) => [f(k), v])); },
    'ex-info': (m, d, cause) => new CljError('ExceptionInfo', m, d, cause), 'ex-message': (e) => (e instanceof Error ? e.message : null), 'ex-data': (e) => (e instanceof CljError && e.data !== undefined ? e.data : null), 'ex-cause': (e) => (e instanceof CljError ? e.cause2 : null),
    atom: (v) => new Atom(v), deref: (a) => (a instanceof Atom || a instanceof Reduced ? a.v : fail('ClassCastException', pr(a) + ' isn\'t an atom')), 'swap!': (a, f, ...b) => { a.v = callable(f)(a.v, ...b); return a.v; }, 'reset!': (a, v) => { a.v = v; return v; },
    memoize: (f) => { const m = new Map(); return (...a) => { const k = id(vec(a)); if (!m.has(k)) m.set(k, callable(f)(...a)); return m.get(k); }; },
    shuffle: (x) => { const a = [...each(x)]; for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return vec(a); }, 'not-empty': (x) => (isEmpty(x) ? null : x),
    're-pattern': (s) => (s instanceof Rgx ? s : regex(strOf(s))), 're-find': (r, s) => { const m = rx(r).exec(strOf(s)); return m ? groups(m) : null; }, 're-matches': (r, s) => { const m = rx(r, '^$').exec(strOf(s)); return m ? groups(m) : null; }, 're-seq': (r, s) => seqOf(Array.from(strOf(s).matchAll(rx(r)), groups)),
    // java.lang.Math, clojure.math and the numbers' classes
    math_abs: (a) => c.abs(a), math_floor: (a) => dbl(Math.floor(num(a))), math_ceil: (a) => dbl(Math.ceil(num(a))), math_sqrt: (a) => dbl(Math.sqrt(num(a))), math_signum: (a) => dbl(Math.sign(num(a))), math_pow: (a, b) => dbl(num(a) ** num(b)),
    math_round: (a) => { const n = num(a); if (Number.isNaN(n)) return 0; const f = Math.floor(n + 0.5); const r = n - Math.floor(n) === 0.49999999999999994 ? Math.floor(n) : f; return r >= 9223372036854775807 ? MAX : r <= -9223372036854775808 ? MIN : norm(BigInt(r)); },
    MAX, MIN,
    parseLong: (s) => { const n = toLong(s === null ? 'null' : strOf(s)); return n === null || n > MAX || n < MIN ? fail('NumberFormatException', 'For input string: "' + s + '"') : norm(n); },
    parseInt: (s) => { const n = toLong(s === null ? 'null' : strOf(s)); return n === null || n > 2147483647n || n < -2147483648n ? fail('NumberFormatException', 'For input string: "' + s + '"') : norm(n); },
    parseDouble: (s) => (NUMBER.test(text('parseDouble', s)) ? toDouble(s) : fail('NumberFormatException', s.trim() === '' ? 'empty String' : 'For input string: "' + s + '"')),
    isDigit: (x) => /^\p{Nd}$/u.test(x.c), isLetter: (x) => /^\p{L}$/u.test(x.c), isUpper: (x) => /^\p{Uppercase}$/u.test(x.c), isLower: (x) => /^\p{Lowercase}$/u.test(x.c),
    upperCase: (s) => strOf(s).toUpperCase(), lowerCase: (s) => strOf(s).toLowerCase(), jtrim: (s) => strOf(s).replace(/^[\x00-\x20]+|[\x00-\x20]+$/g, ''), jlength: (s) => strOf(s).length, jempty: (s) => (typeof s === 'string' ? s.length === 0 : isEmpty(s)),
    jstarts: (s, p) => strOf(s).startsWith(strOf(p)), jends: (s, p) => strOf(s).endsWith(strOf(p)), jcontains: (s, p) => (typeof s === 'string' ? s.includes(strOf(p)) : fail('IllegalArgumentException', '.contains is for text here: (some #{x} items) looks for an item')),
    jindexOf: (s, p) => strOf(s).indexOf(p instanceof Chr ? p.c : p), jcharAt: (s, i) => (Number(i) >= 0 && Number(i) < strOf(s).length ? chr(s[Number(i)]) : fail('StringIndexOutOfBoundsException', 'index ' + i + ', length ' + s.length)), jsubstring: (s, a, b) => c.subs(s, a, b), exMessage: (e) => e.message
  };

  // --- clojure.string
  const WS = /[\t-\r\x1c-\x20\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]/;
  const triml = (s) => { let i = 0; while (i < s.length && WS.test(s[i])) i++; return s.slice(i); };
  const trimr = (s) => { let i = s.length; while (i > 0 && WS.test(s[i - 1])) i--; return s.slice(0, i); };
  const asText = (s) => (s === null || s === undefined ? fail('NullPointerException', 'nil isn\'t text') : str1(s));
  function split(s, re, limit = 0) {
    s = asText(s); limit = Number(limit);
    const out = []; let from = 0;
    if (s === '') return vec(['']);
    for (const m of s.matchAll(rx(re))) {
      if (limit > 0 && out.length === limit - 1) break;
      if (m[0] === '' && (m.index === 0 || m.index >= s.length)) continue;
      if (m.index === 0 && m[0].length > 0 && false) continue;
      out.push(s.slice(from, m.index)); from = m.index + m[0].length;
    }
    if (!out.length && from === 0) return vec([s]);
    out.push(s.slice(from));
    if (limit === 0) while (out.length > 0 && out[out.length - 1] === '') out.pop();
    return vec(out);
  }
  const template = (r, m) => { // $1 and \ in the text of a replacement
    let out = '';
    for (let i = 0; i < r.length; i++) {
      if (r[i] === '\\') out += r[++i] === undefined ? fail('IllegalArgumentException', 'character to be escaped is missing') : r[i];
      else if (r[i] === '$') { if (!/\d/.test(r[i + 1] || '')) fail('IllegalArgumentException', 'Illegal group reference'); let g = Number(r[++i]); if (g >= m.length) fail('IndexOutOfBoundsException', 'No group ' + g); while (/\d/.test(r[i + 1] || '') && g * 10 + Number(r[i + 1]) < m.length) g = g * 10 + Number(r[++i]); out += m[g] === undefined ? '' : m[g]; }
      else out += r[i];
    }
    return out;
  };
  const replacer = (once) => (s, a, b) => {
    s = asText(s);
    if (a instanceof Chr && b instanceof Chr) return once ? s.replace(a.c, () => b.c) : s.split(a.c).join(b.c);
    if (typeof a === 'string') return typeof b === 'string' ? (once ? s.replace(a, () => b) : s.replaceAll(a, () => b)) : fail('IllegalArgumentException', 'Text is replaced by text');
    if (!(a instanceof Rgx)) fail('IllegalArgumentException', 'Invalid match arg: ' + pr(a));
    let out = ''; let from = 0;
    for (const m of s.matchAll(rx(a))) { out += s.slice(from, m.index) + (typeof b === 'string' ? template(b, m) : str1(callable(b)(groups(m)))); from = m.index + m[0].length; if (once) break; }
    return out + s.slice(from);
  };
  /** (http/encode x), as URLEncoder's with %20 for a space */
  const encode = (x) => encodeURIComponent(str1(x).replace(/[\uD800-\uDBFF][\uDC00-\uDFFF]|[\uD800-\uDFFF]/g, (c) => c.length > 1 ? c : '?')).replace(/[!'()*]/g, (c) => '%' + c.charCodeAt(0).toString(16).toUpperCase());
  const strFns = {
    'blank?': (s) => s === null || s === undefined || triml(s) === '', capitalize: (s) => { s = asText(s); return s.length < 2 ? s.toUpperCase() : s[0].toUpperCase() + s.slice(1).toLowerCase(); },
    'ends-with?': (s, x) => asText(s).endsWith(x), 'starts-with?': (s, x) => asText(s).startsWith(x), 'includes?': (s, x) => asText(s).includes(strOf(x)),
    escape: (s, m) => { let o = ''; for (const x of chars(s)) { const r = callable(m)(x); o += t(r) ? str1(r) : x.c; } return o; },
    'index-of': (s, x, from) => { const i = s.indexOf(x instanceof Chr ? x.c : x, from === undefined ? 0 : Number(from)); return i < 0 ? null : i; }, 'last-index-of': (s, x, from) => { const i = s.lastIndexOf(x instanceof Chr ? x.c : x, from === undefined ? Infinity : Number(from)); return i < 0 ? null : i; },
    join: (...a) => { const xs = [...each(a[a.length - 1])].map(str1); return xs.join(a.length > 1 ? str1(a[0]) : ''); }, 'lower-case': (s) => asText(s).toLowerCase(), 'upper-case': (s) => asText(s).toUpperCase(),
    replace: replacer(false), 'replace-first': replacer(true), reverse: (s) => { let o = ''; const cs = Array.from(s); for (let i = cs.length - 1; i >= 0; i--) o += cs[i]; return o; }, split, 'split-lines': (s) => split(s, LINES),
    trim: (s) => triml(trimr(asText(s))), triml: (s) => triml(asText(s)), trimr: (s) => trimr(asText(s)), 'trim-newline': (s) => asText(s).replace(/[\r\n]+$/, '')
  };
  const LINES = regex('\\r?\\n');

  // --- clojure.set
  const sets = {
    union: (...a) => { let r = null; for (const x of a) r = r === null ? x : x !== null && r.m.size < x.m.size ? into(x, r) : into(r, x); return r === null ? set([]) : r; },
    intersection: (a, ...more) => { let r = a; for (const b of more) r = set([...each(r)].filter((x) => contains(b, x))); return r; },
    difference: (a, ...more) => { let r = a; for (const b of more) r = set([...each(r)].filter((x) => !contains(b, x))); return r; },
    'subset?': (a, b) => count(a) <= count(b) && [...each(a)].every((x) => contains(b, x)), 'superset?': (a, b) => sets['subset?'](b, a), select: (f, s) => set([...each(s)].filter((x) => t(callable(f)(x)))),
    index: () => notThere('clojure.set/index'), 'map-invert': (m) => pour(EMPTY, m.entries().map(([k, v]) => [v, k])),
    'rename-keys': (m, ks) => { let r = dissoc(m, ...c.keys(ks) || []); for (const [a, b] of ks.entries()) if (contains(m, a)) r = put(r, b, get(m, a)); return r; }
  };

  // --- what comes from the server and goes there: see Wire.java
  function wire(x) {
    if (x === null || x === undefined || typeof x === 'boolean') return x === undefined ? null : x;
    if (typeof x === 'string') return x.startsWith('~') ? '~' + x : x;
    if (typeof x === 'number') return Number.isFinite(x) ? x : '~d' + dstr(x);
    if (typeof x === 'bigint') return '~n' + x;
    if (x instanceof Dbl) return '~d' + dstr(x.n);
    if (x instanceof Kw) return '~:' + x.s;
    if (x instanceof Chr) return '~c' + x.c;
    if (x instanceof Ratio) return '~r' + x.a + '/' + x.b;
    if (x instanceof Sym) return '~$' + x.s;
    if (x instanceof Uuid) return '~u' + x.s;
    if (x instanceof Vec) return x.a.map(wire);
    if (x instanceof Seq) return ['~#l', ...[...x].map(wire)];
    if (x instanceof PSet) return [x.how === SORTED ? '~#S' : '~#s', ...x.items().map(wire)];
    if (x instanceof PMap) return [x.hashed === SORTED ? '~#M' : x.hashed ? '~#h' : '~#m', ...x.entries().flatMap(([k, v]) => [wire(k), wire(v)])];
    if (x instanceof Html) return { $h: x.$h };
    if (typeof File !== 'undefined' && x instanceof File) return fail('IllegalArgumentException', 'A file isn\'t sent as a value: post the form to an endpoint');
    return fail('IllegalArgumentException', 'A ' + (typeof x === 'function' ? 'function' : typeof x) + ' can\'t be sent to the server');
  }
  function read(j) {
    if (typeof j === 'string') {
      if (j.charCodeAt(0) !== 126 || j.length < 2) return j;
      const s = j.slice(2);
      switch (j[1]) {
        case '~': return j.slice(1);
        case ':': return kw(s);
        case 'd': return dbl(Number(s.replace('E', 'e')));
        case 'c': return chr(s);
        case 'n': return big(s);
        case 'r': { const [a, b] = s.split('/'); return ratio(a, b); }
        case '$': return sym(s);
        case 'u': return uuid(s);
        default: return j;
      }
    }
    if (j === null || j === undefined) return null;
    if (typeof j !== 'object') return j;
    if (Array.isArray(j)) {
      const tag = typeof j[0] === 'string' && j[0].startsWith('~#') ? j[0] : '';
      const items = (tag ? j.slice(1) : j).map(read);
      return tag === '' ? vec(items) : tag === '~#l' ? list(items) : tag === '~#s' ? set(items) : tag === '~#S' ? set(items, SORTED) : map(items, tag === '~#M' ? SORTED : tag === '~#h');
    }
    if (Object.prototype.hasOwnProperty.call(j, '$h') && !(j instanceof Html)) return new Html(j.$h);
    return j;
  }
  const seen = new WeakMap();
  /** A slot of state or props as a value: what the server wrote is read once. */
  function r(x) {
    if (typeof x === 'string') return read(x);
    if (x === null || x === undefined) return null;
    if (typeof x !== 'object') return x;
    const o = raw(x);
    if (!Array.isArray(o) && !(Object.getPrototypeOf(o) === Object.prototype && '$h' in o)) return o;
    let v = seen.get(o);
    if (v === undefined) { v = read(o); seen.set(o, v); }
    return v;
  }
  /** A value for such a slot. */
  const w = (x) => (typeof x === 'string' && x.startsWith('~') ? '~' + x : x === undefined ? null : x);
  const setSlot = (s, name, v) => {
    if (v instanceof Seq && v.kind === 'lazy') { count(v); v = new Seq(v.src, v.off, 'lazy'); }
    const old = s[name];
    if (!(old === null || typeof old !== 'object') && eq(r(old), v)) return v; // the same again draws nothing
    s[name] = w(v);
    return v;
  };
  const rows = (x) => (Array.isArray(raw(x)) ? Array.from(raw(x)) : []);

  // --- what markup shows
  const plans = new WeakMap();
  /** Parsed HTML as what __pe.h takes; null when only the parsed nodes themselves will do. */
  function planOf(n) {
    if (n.nodeType === 3) return n.nodeValue;
    if (n.nodeType !== 1) return undefined;
    if (/^(script|base|template)$/i.test(n.localName)) return null;
    const attrs = {};
    for (const { name, value } of Array.from(n.attributes)) { if (/^(on|srcdoc$|data-pe-)/i.test(name)) return null; attrs[name] = value; }
    const kids = [];
    for (const k of n.childNodes) { const x = planOf(k); if (x === null) return null; if (x !== undefined) kids.push(x); }
    return { tag: n.localName, attrs, kids };
  }
  const grow = (x) => (typeof x === 'string' ? x : global.__pe.h(x.tag, x.attrs, ...x.kids.map(grow)));
  /** HTML that the server made or that is trusted. The same value may stand in many places: each gets nodes of its own. */
  function markup(v) {
    let plan = plans.get(v);
    if (!plan) {
      const box = document.createElement('template');
      box.innerHTML = v.$h;
      const parts = Array.from(box.content.childNodes, planOf).filter((x) => x !== undefined);
      plan = parts.includes(null) || !global.__pe ? { nodes: Array.from(box.content.childNodes) } : { parts };
      plans.set(v, plan);
      // (a component of the page is in it: there is one of it, with its state)
      if (plan.nodes && v.$h.includes('data-pe-id')) queueMicrotask(() => lyn.hydrateAll());
    }
    return plan.nodes || plan.parts.map(grow);
  }
  /** Markup that a name holds may stand in two places, or be there again at the next change: each time it is new. */
  const used = new WeakSet();
  const again = (v) => {
    if (!(v instanceof modules.blocks.VNode)) return Array.isArray(v) ? v.map(again) : v;
    const n = Object.assign(Object.create(Object.getPrototypeOf(v)), v, { el: v.tag === '#node' ? v.el : null, vals: null, nodes: null, holes: null });
    if (Array.isArray(v.children)) n.children = v.children.map(again);
    return n;
  };
  function show(x) {
    if (x === null || x === undefined || typeof x === 'boolean') return null;
    if (typeof x === 'string') return x;
    if (x instanceof Html) return markup(x);
    if (Array.isArray(x)) return x.map(show);
    if (x instanceof PMap) return fail('IllegalArgumentException', 'A map can\'t be shown on a page: show what is in it, as in {(:name user)}');
    if (isColl(x)) return [...x].map(show);
    if (modules.blocks && x instanceof modules.blocks.VNode) { if (used.has(x)) return again(x); used.add(x); return x; }
    if (typeof x === 'function') return fail('IllegalArgumentException', 'A function can\'t be shown on a page: call it');
    if (typeof x === 'object' && x.nodeType) return x;
    return str1(x);
  }
  const plainText = (x) => { const v = show(x); return v === null ? '' : Array.isArray(v) ? v.map(plainText).join('') : String(v); };
  const word = (x) => (x instanceof Kw || x instanceof Sym ? x.s : x);
  const namesIn = (x, out) => {
    if (x === null || x === undefined || x === false) return;
    if (x instanceof PMap) { for (const [k, v] of x.entries()) if (t(v)) namesIn(k, out); }
    else if (isColl(x)) { for (const y of x) namesIn(y, out); }
    else { const s = str1(word(x)); if (s !== '') out.push(s); }
  };
  const classes = (x) => { if (!isColl(x) && typeof x !== 'boolean') return attr(x); const out = []; if (typeof x !== 'boolean') namesIn(x, out); return out.length ? out.join(' ') : null; };
  const styles = (x) => { if (!(x instanceof PMap)) return attr(x); const o = {}; for (const [k, v] of x.entries()) if (v !== null && v !== false) o[str1(word(k))] = str1(word(v)); return o; };
  function attr(x) {
    if (x === null || x === undefined || typeof x === 'boolean' || typeof x === 'string') return x === undefined ? null : x;
    if (isColl(x)) return fail('IllegalArgumentException', 'An attribute takes text, a number, true or false, and not a collection');
    return str1(word(x));
  }
  const rawHtml = (x) => (x === null || x === undefined ? '' : x instanceof Html ? x.$h : esc(str1(x)));
  const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  const key = (x) => (x === null || x === undefined ? undefined : typeof x === 'number' || typeof x === 'string' ? x : id(x));

  // --- events: (:value event), (:key event) ...
  let current = null;
  const PROPS = ['value', 'checked', 'key', 'code', 'shift', 'ctrl', 'alt', 'meta', 'x', 'y', 'name', 'id', 'type', 'form', 'data', 'file', 'files', 'scroll-top'];
  function event(e) {
    current = e;
    const el = e.currentTarget && e.currentTarget.nodeType === 1 && e.currentTarget !== document ? e.currentTarget : e.target;
    const at = e.target && 'value' in e.target ? e.target : el;
    const kvs = [];
    const add = (k, v) => { if (v !== undefined && v !== null) kvs.push(kw(k), v); };
    add('type', e.type);
    if (at) {
      if (typeof at.value === 'string') add('value', at.multiple && at.options ? vec(Array.from(at.selectedOptions, (o) => o.value)) : at.value);
      if (typeof at.checked === 'boolean') add('checked', at.checked);
      if (typeof at.name === 'string' && at.name) add('name', at.name);
      if (at.id) add('id', at.id);
      if (at.files) { const fs = Array.from(at.files, (f) => { const m = map([kw('name'), f.name, kw('size'), f.size, kw('type'), f.type]); m.file = f; return m; }); add('files', vec(fs)); add('file', fs[0]); }
    }
    if (el && el.dataset) add('data', pour(EMPTY, Object.keys(el.dataset).filter((k) => !/^pe[A-Z]/.test(k)).map((k) => [kw(k.replace(/[A-Z]/g, (l) => '-' + l.toLowerCase())), el.dataset[k]])));
    if ('key' in e) { add('key', e.key); add('code', e.code); }
    if ('shiftKey' in e) { add('shift', e.shiftKey); add('ctrl', e.ctrlKey); add('alt', e.altKey); add('meta', e.metaKey); }
    if (e.type === 'scroll' && e.currentTarget) add('scroll-top', Math.round(e.currentTarget.scrollTop || 0));
    if ('clientX' in e) { add('x', Math.trunc(e.clientX)); add('y', Math.trunc(e.clientY)); }
    const f = el && (el.tagName === 'FORM' ? el : el.closest ? el.closest('form') : null);
    if (f) { const got = new Map(); for (const [k, v] of new FormData(f)) if (typeof v === 'string') got.set(k, got.has(k) ? vec([...(got.get(k) instanceof Vec ? got.get(k) : [got.get(k)]), v]) : v); add('form', pour(EMPTY, [...got].map(([k, v]) => [kw(k), v]))); }
    return map(kvs, true);
  }
  const now = (what) => current || fail('IllegalStateException', '(browser/' + what + ') is for the moment of an event');
  const kept = (f) => { try { return f(window.localStorage); } catch (_) { return null; } };
  const find = (sel, f) => { queueMicrotask(() => { const el = document.querySelector(str1(sel)); if (el) f(el); }); return null; };
  const b = {
    navigate: (path) => { const to = new URL(str1(path), window.location.href); if (to.origin !== window.location.origin) return fail('IllegalArgumentException', '(browser/navigate) stays in this app, and doesn\'t go to ' + to.origin); if (lyn.navigate) lyn.navigate(to.pathname + to.search + to.hash); else window.location.assign(to.href); return null; },
    reload: () => { window.location.reload(); return null; }, back: () => { window.history.back(); return null; }, log: (...a) => { console.log(...a.map((x) => write(x, false))); return null; },
    alert: (x) => { window.alert(str1(x)); return null; }, confirm: (x) => Boolean(window.confirm(str1(x))), focus: (s) => find(s, (el) => el.focus()), 'scroll-to': (s) => find(s, (el) => el.scrollIntoView && el.scrollIntoView({ behavior: 'smooth', block: 'start' })),
    'copy-text': (x) => { if (navigator.clipboard) navigator.clipboard.writeText(str1(x)).catch(() => {}); return null; },
    'storage-get': (k) => kept((s) => s.getItem(str1(word(k)))), 'storage-put': (k, v) => { kept((s) => s.setItem(str1(word(k)), str1(v))); return null; }, 'storage-remove': (k) => { kept((s) => s.removeItem(str1(word(k)))); return null; },
    after: (ms, f) => { setTimeout(async () => { try { await callable(f)(); } catch (e) { console.error('[Lyn] (browser/after): ' + e.message); } }, num(ms)); return null; },
    'prevent-default': () => { now('prevent-default').preventDefault(); return null; }, 'stop-propagation': () => { now('stop-propagation').stopPropagation(); return null; },
    'set-drag-data': (x) => { const e = now('set-drag-data'); if (e.dataTransfer) { e.dataTransfer.setData('text/plain', str1(x)); e.dataTransfer.effectAllowed = 'move'; } return null; }, 'drag-data': () => { const e = now('drag-data'); return e.dataTransfer ? e.dataTransfer.getData('text/plain') : ''; }
  };

  // --- server functions, and errors in handlers
  async function rpc(name, args) { const x = await lyn.callServer(name, args.map(wire)); return read(raw(x)); }
  const KINDS = { Exception: () => true, Throwable: () => true, RuntimeException: (e) => !(e instanceof CljError) || !/^(StackOverflowError)$/.test(e.name), ExceptionInfo: (e) => (e instanceof CljError && e.name === 'ExceptionInfo') || typeof e.status === 'number', HttpError: (e) => typeof e.status === 'number', ValidationError: (e) => typeof e.status === 'number' && e.status === 422 };
  const PARENTS = { IllegalArgumentException: ['NumberFormatException', 'ArityException', 'MissingFormatArgumentException', 'IllegalFormatConversionException'], IndexOutOfBoundsException: ['StringIndexOutOfBoundsException'] };
  const catches = (e, name) => (KINDS[name] ? KINDS[name](e) : e.name === name || (PARENTS[name] || []).includes(e.name));
  /** What validate said: the first problem of each field. */
  const problems = (said) => pour(EMPTY, Object.keys(said).map((k) => [kw(k), String(Array.isArray(said[k]) ? said[k][0] : said[k])]));
  /** What catch binds: a server's error has its status and what it said as data, (:status (ex-data e)). */
  const caught = (e) => {
    if (e instanceof CljError || typeof e.status !== 'number') return e;
    const said = e.data && (e.data.errors || (e.data.data && e.data.data.errors));
    const errs = said ? problems(said) : null;
    const x = new CljError('ExceptionInfo', e.message, errs ? map([kw('status'), e.status, kw('errors'), errs]) : map([kw('status'), e.status]), null);
    x.status = e.status;
    return x;
  };
  const failure = (kind, message) => new CljError(kind, message === undefined ? null : message);
  // --- (call "/address"): what an address answers, as a map that the page follows
  /** JSON as Clojure's data, with keywords for names. */
  function json(j) {
    if (j === null || j === undefined) return null;
    if (typeof j !== 'object') return j;
    j = raw(j);
    if (Array.isArray(j)) return vec(j.map(json));
    return pour(EMPTY, Object.keys(j).map((k) => [kw(k), json(j[k])]));
  }
  /** The other way: names for keywords, and a file that somebody chose as itself. */
  function plain(x) {
    if (x === null || x === undefined || typeof x === 'string' || typeof x === 'boolean' || typeof x === 'number') return x === undefined ? null : x;
    if (x instanceof Kw || x instanceof Sym) return x.s;
    if (x instanceof Dbl) return x.n;
    if (x instanceof Ratio) return num(x);
    if (x instanceof Chr) return x.c;
    if (x instanceof Uuid || typeof x === 'bigint') return String(x instanceof Uuid ? x.s : x);
    if (x instanceof PMap) {
      if (x.file) return x.file;
      const kvs = x.entries().map(([k, v]) => [k instanceof Kw ? k.s : str1(k), plain(v)]);
      if (typeof Blob === 'function' && kvs.some(([, v]) => v instanceof Blob)) { const f = new FormData(); for (const [k, v] of kvs) if (v !== null) f.append(k, v instanceof Blob ? v : typeof v === 'object' ? JSON.stringify(v) : String(v), ...(v instanceof Blob ? [v.name || 'file'] : [])); return f; }
      const o = {}; for (const [k, v] of kvs) Object.defineProperty(o, k, { value: v, enumerable: true, configurable: true, writable: true }); return o;
    }
    if (isColl(x)) return [...each(x)].map(plain);
    return fail('IllegalArgumentException', pr(x) + ' can\'t be sent');
  }
  const SLOTS = ['loading', 'status', 'data', 'error', 'errorData', 'code', 'progress'];
  function asked(s, n) {
    const [loading, status, data, error, more, code, progress] = SLOTS.map((k) => s[n + '$' + k]);
    const errors = more && typeof more === 'object' && raw(more).errors && typeof raw(more).errors === 'object' ? problems(raw(raw(more).errors)) : null;
    return map([kw('loading'), loading === true, kw('status'), kw(status || 'idle'), kw('data'), json(data), kw('error'), error === undefined ? null : error, kw('errors'), errors, kw('code'), code || 0, kw('progress'), progress || 0]);
  }
  /** (call! ...): asks again, with this body if there is one. */
  async function ask(s, i, body) {
    if (body === undefined || body === null) return json(await s.__call(i));
    body = plain(body);
    if (typeof body !== 'object') fail('IllegalArgumentException', 'call! sends a map, a vector or a file, not ' + pr(body));
    return json(await s.__call(i, body));
  }
  const slots = (n) => Object.fromEntries(SLOTS.map((k) => [k, n + '$' + k]));

  const raising = (e) => (e instanceof Error ? e : new CljError('ClassCastException', pr(e) + ' can\'t be thrown: (throw (ex-info "..." {}))'));
  const noCase = (v) => fail('IllegalArgumentException', 'No matching clause: ' + str1(v));

  const clj = { encode, asked, ask, slots, plain, kw, sym, chr, ratio, regex, uuid, big, dbl, vec, map, list, set: setSlot, setOf: set, t, r, w, rows, get, call, give, bound, eq, and, or, lazy, each, fn, fns, restOf, asMap, show, text: plainText, attr, classes, styles, rawHtml, key, event, rpc, catches, caught, raising, now: (e) => { current = e; }, failure, noCase, c, str: strFns, sets, b, wire, read, pr };
  global.__clj = clj;
  return clj;
});
