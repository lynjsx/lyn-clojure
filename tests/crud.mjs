// The page that ui:crud writes for a table that is there already, with what tables of others hold: a name that is a word
// of SQL, ids that a browser's numbers can't hold, empty and odd values, secrets, and a database that doesn't take a row.
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { app, ask, check, done, open, plain, rpc, run, same, serve } from './lib.mjs';

const dir = app('crud', { 'ui/pages/index.lynclj': '(defcomponent Home [] <p>x</p>)\n' }, { database: 'database/app.sqlite' });
fs.mkdirSync(path.join(dir, 'database'), { recursive: true });
const sql = q => execFileSync('sqlite3', [path.join(dir, 'database/app.sqlite')], { input: q }).toString().trim();
sql(`CREATE TABLE "order" (id INTEGER PRIMARY KEY, "group" TEXT, code TEXT NOT NULL, amount REAL, pieces INTEGER, paid BOOLEAN, password_hash TEXT, is_admin INTEGER DEFAULT 0);
INSERT INTO "order" VALUES (9007199254740992, NULL, '  007 ', 1.5, 9007199254740993, 1, 'h4sh', 0), (9007199254740993, '', '1.50', NULL, NULL, 0, 'h4sh', 0), (-4, 'a', 'b', 2, 3, NULL, 'h4sh', 1);
CREATE TRIGGER no_blocked BEFORE INSERT ON "order" WHEN NEW.code = 'blocked' BEGIN SELECT RAISE(IGNORE); END;
CREATE TRIGGER kept BEFORE DELETE ON "order" WHEN OLD.id = -4 BEGIN SELECT RAISE(IGNORE); END;`);
const made = await run(['ui:crud', 'order', dir]);
check(made.code === 0, 'ui:crud for a table with the name of a word of SQL', made.out);
const source = fs.readFileSync(path.join(dir, 'ui/pages/order.lynclj'), 'utf8');
check(/Left out, as they hold secrets or rights: .*password_hash.*is_admin/.test(source), 'secrets and rights are left out, and it is said', source.slice(0, 600));
const s = await serve(dir);
const p = await open(s, '/order');
same(p.status, 200, 'the page opens');
check(!p.html.includes('h4sh'), '289: what the page doesn\'t show isn\'t in it');
const rows = () => p.all('tbody tr').map(r => [...r.children].slice(0, 6).map(c => c.textContent));
same(rows().map(r => r[0]), ['9007199254740993', '9007199254740992', '-4'], '331: ids as they are');
const button = (id, what) => p.all('tbody tr').find(r => r.children[0].textContent === id).querySelector(`.${what}`);

// Saved without a change
await p.click(button('9007199254740992', 'edit'));
await p.submit('form'); await p.until(() => !p.find('form'), 'saved');
await p.click(button('9007199254740993', 'edit'));
await p.submit('form'); await p.until(() => !p.find('form'), 'saved');
same(sql('SELECT quote(id), quote("group"), quote(code), quote(amount), quote(pieces), quote(paid), quote(password_hash) FROM "order" ORDER BY id DESC LIMIT 2').split('\n'),
  ["9007199254740993|''|'1.50'|NULL|NULL|0|'h4sh'", "9007199254740992|NULL|'  007 '|1.5|9007199254740993|1|'h4sh'"], '359: a row that is saved as it was stays as it was');

// Typed values
const field = label => p.all('form label').find(l => l.textContent.startsWith(label)).querySelector('input, textarea');
await p.click('.new');
for (const [l, v] of [['Code', '+63917'], ['Group', '1e5'], ['Pieces', '0'], ['Amount', '2.50']]) await p.type(field(l), v);
await p.submit('form'); await p.until(() => !p.find('form'), 'a new row');
same(sql('SELECT "group", code, pieces, amount FROM "order" ORDER BY rowid DESC LIMIT 1'), '1e5|+63917|0|2.5', '252: what was typed is what is kept, and 0 is not nothing');
await p.click('.new');
await p.type(field('Code'), 'x');
await p.type(field('Pieces'), '12kg');
await p.submit('form'); await p.idle(50);
check(p.find('form') && /Pieces|pieces|integer|number/i.test(p.text('form')) && p.all('form small').length === 1, '378: 12kg isn\'t 12', p.text('form'));
await p.type(field('Pieces'), '99999999999999999999');
await p.submit('form'); await p.idle(50);
check(!!p.find('form') && sql('SELECT count(*) FROM "order"') === '4', '376: a number beyond 64 bits isn\'t kept as something else', p.text('main').slice(0, 300));
await p.type(field('Pieces'), '');
await p.type(field('Code'), 'blocked');
await p.submit('form'); await p.idle(50);
check(p.find('[role=alert]') && sql('SELECT count(*) FROM "order"') === '4', '299: a row that the database didn\'t take isn\'t "saved"', p.text('main').slice(0, 300));
await p.type(field('Code'), '');
await p.submit('form'); await p.idle(50);
check(p.all('form small').length === 1, 'a field that can\'t be empty says so', p.text('form'));

// Deleting
p.window.confirm = () => true;
await p.click(button('9007199254740993', 'delete')); await p.idle(50);
same(sql('SELECT count(*), sum(id = 9007199254740993) FROM "order"'), '3|0', '331: only the row that was meant goes');
await p.click(button('-4', 'delete')); await p.idle(50);
check(/keeps it|gone/.test(p.text('[role=alert]')) && sql('SELECT count(*) FROM "order" WHERE id = -4') === '1', '333: a row that the database keeps isn\'t "deleted"', p.text('main').slice(0, 300));
same(p.errors, [], 'no errors on the page');
p.close();

// Asked by somebody who doesn't use the page
const listed = await rpc(s, 'list-order', ['', { '~:x': 1 }, false, 1]);
check(!listed.text.includes('h4sh'), 'the answer has no secret either', listed.text.slice(0, 300));
await rpc(s, 'save-order', [-4, plain({})]);
const r = await ask(s, '/_lyn/rpc', { method: 'POST', body: JSON.stringify({ fn: 'save-order', args: [-4, ['~#m', '~:code', 'ok', '~:is_admin', 0, '~:password_hash', 'mine']] }), headers: { 'Content-Type': 'application/json', 'X-Lyn-Rpc': '1' } });
same([r.status, sql('SELECT code, is_admin, password_hash FROM "order" WHERE id = -4')], [200, 'ok|1|h4sh'], 'columns that the page doesn\'t have can\'t be set through it');
await s.stop();
done('crud');
