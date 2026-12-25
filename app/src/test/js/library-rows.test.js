// Guards the library rows: folders and songs look and behave alike, with no labels, badges, counts
// or extra buttons saying what they are. Runs ui.js and library.js against a tiny stand-in DOM.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const JS = path.join(__dirname, '../../main/assets/js');

class Node {
  constructor(tag) {
    this.tagName = tag; this.children = []; this.className = ''; this.textContent = '';
    this.hidden = false; this.attrs = {}; this.listeners = {}; this.scrollTop = 0; this.value = ''; this.dataset = {};
  }
  appendChild(c) { this.children.push(c); c.parentNode = this; return c; }
  replaceWith(n) { const p = this.parentNode; p.children[p.children.indexOf(this)] = n; n.parentNode = p; }
  setAttribute(k, v) { this.attrs[k] = v; }
  getAttribute(k) { return this.attrs[k]; }
  focus() {}
  blur() {}
  addEventListener(t, f) { (this.listeners[t] = this.listeners[t] || []).push(f); }
  get classList() {
    const n = this;
    const list = () => n.className.split(' ').filter(Boolean);
    const add = (c) => { if (!list().includes(c)) n.className = list().concat(c).join(' '); };
    const remove = (c) => { n.className = list().filter((x) => x !== c).join(' '); };
    return { add, remove, toggle: (c, on) => ((on === undefined ? !list().includes(c) : on) ? add(c) : remove(c)), contains: (c) => list().includes(c) };
  }
  get style() { return {}; }
  set textContent(v) { this._text = v; if (v === '') this.children = []; }
  get textContent() { return this._text; }
  // Enough of querySelector for the page: "tag", ".cls" and descendant chains of them.
  querySelector(sel) { return find([this], sel.trim().split(/\s+/)); }
  all() { return this.children.flatMap((c) => [c].concat(c.all ? c.all() : [])); }
  text() { return [this._text || ''].concat(this.children.map((c) => (c.text ? c.text() : ''))).join(' '); }
}

function find(roots, parts) {
  let found = roots;
  for (const p of parts) {
    const ok = (n) => (p[0] === '.' ? n.className.split(' ').includes(p.slice(1)) : n.tagName === p);
    found = found.flatMap((r) => r.all().filter(ok));
  }
  return found[0] || null;
}

function load(answers = {}) {
  const byId = {};
  const document = {
    getElementById: (id) => (byId[id] = byId[id] || new Node('div')),
    querySelector: (sel) => {
      const [first, ...rest] = sel.trim().split(/\s+/);
      if (first[0] !== '#') return new Node('div');
      const root = document.getElementById(first.slice(1));
      // Page parts the stand-in doesn't build (scroll containers, bars) come back as loose nodes.
      return rest.length ? find([root], rest) || new Node('div') : root;
    },
    querySelectorAll: () => [],
    createElement: (t) => new Node(t),
    createElementNS: (_, t) => new Node(t),
    addEventListener() {}, body: new Node('body')
  };
  const calls = [];
  const Android = new Proxy({}, {
    get: (_, k) => (answers[k] ? answers[k] : k === 'access' ? () => 'granted' : k === 'folders' ? () => '[{"path":"/m","name":"Music"}]' : (...a) => { calls.push([k, ...a]); return ''; })
  });
  const Image = function () { return new Node('img'); };
  const navigator = {};
  const window = { R: {}, Android, document, Image, navigator, module: undefined, setTimeout, clearTimeout, requestAnimationFrame: (f) => f() };
  window.window = window;
  const ctx = vm.createContext(Object.assign(window, { console }));
  for (const f of ['ui.js', 'library.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  return { window, byId: new Proxy(byId, { get: (_, id) => document.getElementById(id) }), calls };
}

const items = [
  { id: 'd:/m/80S', name: '80S', folder: true, sub: '' },
  { id: 'd:/m/Rock', name: 'Rock', folder: true, sub: '' },
  { id: 't:content://media/1', name: 'Song', folder: false, sub: 'Artist' }
];

function browse() {
  const env = load();
  if (env.window.onFolders) try { env.window.onFolders(); } catch (e) { /* load() may ask native */ }
  env.window.onBrowse('root', items, true, true);
  return env;
}

const rows = (list) => list.children.filter((c) => c.tagName === 'li');
const buttons = (row) => row.all().filter((c) => c.tagName === 'button');

test('a folder holding folders and songs has no section headings or counts', () => {
  const { byId } = browse();
  const list = byId['lib-list'];
  assert.strictEqual(rows(list).length, 3, 'one row per item, nothing in between');
  assert.ok(rows(list).every((r) => !r.className.includes('section')));
  assert.doesNotMatch(list.text(), /Folders|Tracks|Songs|·\s*\d/);
});

test('folder rows have no badge or label saying they are folders', () => {
  const { byId } = browse();
  const folder = rows(byId['lib-list'])[0];
  assert.ok(!folder.all().some((c) => /badge/.test(c.className)));
  assert.doesNotMatch(folder.text(), /folder/i);
});

const isFolder = (row) => row.className.includes('folder');

test('folders have play then add to queue; songs only add to queue', () => {
  const { byId } = browse();
  for (const row of rows(byId['lib-list'])) {
    const b = buttons(row);
    assert.strictEqual(b.length, isFolder(row) ? 2 : 1, 'no ⋮ or other buttons on ' + row.className);
    if (isFolder(row)) assert.match(b[0].getAttribute('aria-label'), /^Play /);
    assert.match(b[b.length - 1].getAttribute('aria-label'), /to queue$/);
  }
});

test('the row buttons play or queue that row without opening it', () => {
  const { byId, calls } = browse();
  for (const row of rows(byId['lib-list'])) {
    const b = buttons(row);
    calls.length = 0;
    b[b.length - 1].listeners.click[0]({ stopPropagation() {} });
    assert.deepStrictEqual(calls.map((c) => c[0]), ['enqueue']);
    if (isFolder(row)) {
      calls.length = 0;
      b[0].listeners.click[0]({ stopPropagation() {} });
      assert.deepStrictEqual(calls.map((c) => c[0]), ['play']);
    }
  }
});

test('search results use the same rows, with no headings or counts', () => {
  const env = load();
  try { env.window.R.library.init(); } catch (e) { /* the rest of the page wiring isn't stood in */ }
  env.byId['lib-search'].listeners.click.forEach((f) => f({}));
  env.byId['lib-q'].value = 'r';
  const folders = [{ id: 'd:/m/Rock', name: 'Rock', where: 'Music', count: 12, chain: [] }];
  const songs = [{ id: 't:content://media/1', name: 'Song', sub: 'Artist', folder: 'd:/m' }];
  env.window.onSearch('r', folders, songs);
  const list = env.byId['lib-results'];
  assert.strictEqual(rows(list).length, 2, 'one row per result, nothing in between');
  assert.doesNotMatch(list.text(), /Folders|Songs|12/);
  for (const row of rows(list)) assert.strictEqual(buttons(row).length, isFolder(row) ? 2 : 1);
});

test('messages at the bottom go away quickly; one with Undo stays a few seconds', () => {
  const src = fs.readFileSync(path.join(JS, 'ui.js'), 'utf8');
  const m = /snackTimer = setTimeout\([^,]+,\s*action \? (\d+) : (\d+)\)/.exec(src);
  assert.ok(Number(m[2]) <= 1500, 'snackbar stays ' + m[2] + ' ms');
  assert.ok(Number(m[1]) <= 6000, 'with Undo it stays ' + m[1] + ' ms');
});

test('the playing song in the queue has no bars icon', () => {
  const src = fs.readFileSync(path.join(JS, 'queue.js'), 'utf8');
  assert.doesNotMatch(src, /icon\('bars'\)/);
});

test('progress line and playback bar in Library and Queue', () => {
  const src = fs.readFileSync(path.join(JS, 'player.js'), 'utf8');
  assert.match(src, /\$\('mini'\)\.hidden = !has \|\| !\['library', 'queue'\]\.includes\(screen\)/);
});

test('the playing row in the queue keeps its artwork, with play or pause over it, and tapping it toggles', () => {
  const env = load();
  const ctx = vm.createContext(env.window);
  for (const f of ['format.js', 'sortable.js', 'queue.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  env.window.R.ui.screen = () => 'queue';
  env.window.onQueue([
    { id: 't:1', title: 'A', artist: 'X', dur: 60000 },
    { id: 't:2', title: 'B', artist: 'X', dur: 60000 },
    { id: 't:3', title: 'C', artist: 'X', dur: 60000 }
  ], 1, false);
  const [, now, next] = rows(env.byId['q-list']);
  assert.match(now.className, /\bnow\b/);
  assert.strictEqual(now.children.length, next.children.length, 'same number of parts, so the ✕ lines up');
  assert.strictEqual(now.children[1].className, next.children[1].className, 'the title sits where the others do');
  assert.ok(!now.all().some((c) => /q-prog|q-time/.test(c.className)), 'no progress bar: the playing bar has it');
  const pic = now.children[0];
  assert.match(pic.className, /\bart\b/, 'its artwork, like the other rows');
  const href = () => pic.all().find((c) => c.tagName === 'use' && /mark/.test(c.parent ? c.parent.className : 'mark') && /#i-(play|pause)/.test(c.getAttribute('href'))).getAttribute('href');
  assert.strictEqual(href(), '#i-play', 'paused: play');
  env.window.R.queue.playing(true);
  assert.strictEqual(href(), '#i-pause', 'playing: pause');
  env.calls.length = 0;
  now.listeners.click.forEach((f) => f({ stopPropagation() {}, stopImmediatePropagation() {}, preventDefault() {} }));
  assert.deepStrictEqual(env.calls.map((c) => c[0]), ['toggle'], 'tapping the playing row pauses or plays, never restarts');
  env.calls.length = 0;
  next.listeners.click.forEach((f) => f({ stopPropagation() {}, stopImmediatePropagation() {}, preventDefault() {} }));
  assert.deepStrictEqual(env.calls.map((c) => c[0]), ['jump'], 'another row plays from there');
});

test('inside a folder the line under the title has the path and Up, and no Play all or Add to queue', () => {
  const html = fs.readFileSync(path.join(JS, '../index.html'), 'utf8');
  const line = html.slice(html.indexOf('id="lib-line"'), html.indexOf('id="lib-results"'));
  assert.match(line, /id="lib-crumbs"/);
  assert.match(line, /id="lib-up"/);
  assert.doesNotMatch(line, /lib-playall|lib-addall/);
  const css = fs.readFileSync(path.join(JS, '../css/app.css'), 'utf8');
  assert.match(css, /\.lib-line \{[^}]*position: sticky/, 'stays at the top while the list scrolls');
});

test('added songs offer Undo; a replaced or cleared queue gets only a short-lived line at the top', () => {
  const env = load();
  const ctx = vm.createContext(env.window);
  for (const f of ['format.js', 'sortable.js', 'queue.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  env.window.onUndoable('add', 3);
  assert.ok(env.byId['q-prev'].hidden, 'adding shows only the snackbar');
  env.window.onUndoable('replace', 8);
  assert.ok(!env.byId['q-prev'].hidden);
  assert.match(env.byId['q-prev-text'].textContent, /^8 tracks replaced$/);
  const src = fs.readFileSync(path.join(JS, 'queue.js'), 'utf8');
  env.window.onUndoable('clear', 1);
  assert.ok(!env.byId['q-prev'].hidden);
  assert.match(env.byId['q-prev-text'].textContent, /^1 track cleared$/);
  assert.match(src, /}, 8000\)/, 'the line goes away by itself after a few seconds');
  assert.doesNotMatch(src, /clear: 'Queue cleared'/, 'clearing has no snackbar');
});

test('the snackbar says how many songs were added', () => {
  const env = load();
  const ctx = vm.createContext(env.window);
  const said = [];
  env.window.R.ui.snack = (text, action) => said.push([text, !!action]);
  for (const f of ['format.js', 'sortable.js', 'queue.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  env.window.onSongsAdded('add', 12);
  env.window.onSongsAdded('add', 1);
  env.window.onSongsAdded('replace', 30);
  assert.deepEqual(said, [['12 songs added to the queue', true], ['1 song added to the queue', true], ['30 songs added to new queue', false]]);
});

test('no how-to hints in the page text', () => {
  for (const f of fs.readdirSync(JS).filter((f) => f.endsWith('.js'))) {
    const src = fs.readFileSync(path.join(JS, f), 'utf8').split('\n').filter((l) => !/^\s*\/\//.test(l)).join('\n');
    assert.doesNotMatch(src, /'[^'\n]*\b(tap to|hold (to|for)|drag the)\b[^'\n]*'/i, f);
  }
});

test('queue rows: artist under the title, length in its own column before the grip and ✕', () => {
  const env = load();
  const ctx = vm.createContext(env.window);
  for (const f of ['format.js', 'sortable.js', 'queue.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  env.window.R.ui.screen = () => 'queue';
  env.window.onQueue([
    { id: 't:1', title: 'A', artist: 'A very long artist name indeed', dur: 322000 },
    { id: 't:2', title: 'B', artist: 'X', dur: 61000 }
  ], 0, false);
  for (const row of rows(env.byId['q-list'])) {
    const parts = row.children.map((c) => c.className.split(' ')[0]);
    assert.deepStrictEqual(parts.slice(1), ['name', 'q-dur', 'grip', 'icon'], 'length, grip and ✕ in that order');
    assert.doesNotMatch(row.children[1].text(), /\d:\d\d/, 'the length is not under the title');
  }
  assert.strictEqual(rows(env.byId['q-list'])[0].children[2].textContent, '5:22');
  const css = fs.readFileSync(path.join(JS, '../css/app.css'), 'utf8');
  assert.match(css, /#q-list \.q-dur \{[^}]*flex: none/);
});

test('the playing row differs only by its background, not by accent-coloured text or icon', () => {
  const css = fs.readFileSync(path.join(JS, '../css/app.css'), 'utf8');
  const rules = css.match(/#q-list \.row\.now[^{]*\{[^}]*\}/g) || [];
  for (const r of rules) assert.doesNotMatch(r, /color: var\(--acc/, r);
});

test('queue rows have even space at the left and right edges', () => {
  const css = fs.readFileSync(path.join(JS, '../css/app.css'), 'utf8');
  const px = (re) => Number(re.exec(css)[1]);
  const left = px(/#q-list \.row \{[^}]*padding-left: (\d+)px/);
  const right = px(/#q-list \.row \{[^}]*padding-right: (\d+)px/);
  const button = px(/#q-list \.row > \.icon \{[^}]*width: (\d+)px/);
  const glyph = px(/\.row \.icon svg \{[^}]*width: (\d+)px/);
  assert.strictEqual(right + (button - glyph) / 2, left, 'the ✕ sits as far from the right edge as the picture does from the left');
});

test('playlist songs are laid out like the queue: picture, title, length, grip and ✕', () => {
  const env = load({
    playlist: () => JSON.stringify({ name: 'Gym', songs: [
      { i: 0, id: 't:1', name: 'A', sub: 'X', dur: 61000 },
      { i: 1, name: 'gone.mp3', gone: true }
    ] }),
    playlists: () => JSON.stringify([{ id: 'Gym', name: 'Gym', art: '' }])
  });
  const ctx = vm.createContext(env.window);
  for (const f of ['format.js', 'sortable.js', 'playlists.js']) vm.runInContext(fs.readFileSync(path.join(JS, f), 'utf8'), ctx, { filename: f });
  env.window.R.playlists.render();
  rows(env.byId['pl-list'])[0].listeners.click.forEach((f) => f({ stopImmediatePropagation() {}, preventDefault() {} }));
  for (const row of rows(env.byId['pl-list'])) {
    assert.deepStrictEqual(row.children.map((c) => c.className.split(' ')[0]), ['art', 'name', 'q-dur', 'grip', 'icon']);
  }
  assert.strictEqual(rows(env.byId['pl-list'])[0].children[2].textContent, '1:01');
});

test('File details opens at once and fills in when the file has been read', () => {
  const env = load();
  const box = new Node('div');
  const note = new Node('p');
  note.className = 'dialog-text';
  const said = [];
  env.window.R.ui.alert = (title, text) => { said.push([title, text]); note.textContent = text; box.appendChild(note); };
  const find = env.window.document.querySelector;
  env.window.document.querySelector = (sel) => (sel === '.scrim.center .dialog' ? box : find(sel));
  env.window.R.library.fileDetails({ id: 't:1', name: 'Song' });
  assert.deepStrictEqual(said, [['Song', 'Reading the file…']]);
  assert.deepStrictEqual(env.calls.map((c) => [...c]), [['fileInfo', 't:1']]);
  env.window.onFileInfo('t:2', [['Path', '/other.mp3']]);
  assert.strictEqual(note.textContent, 'Reading the file…', "another song's answer is not this one's");
  env.window.onFileInfo('t:1', [['Path', '/m/song.mp3'], ['Bitrate', '320 kbps']]);
  assert.match(box.text(), /song\.mp3/);
  assert.match(box.text(), /320 kbps/);
  assert.doesNotMatch(box.text(), /Reading/);
});

test("File details says so when the file can't be read", () => {
  const env = load();
  const box = new Node('div');
  const note = new Node('p');
  note.className = 'dialog-text';
  box.appendChild(note);
  env.window.R.ui.alert = () => {};
  env.window.document.querySelector = () => box;
  env.window.R.library.fileDetails({ id: 't:1', name: 'Song' });
  env.window.onFileInfo('t:1', []);
  assert.strictEqual(note.textContent, "Couldn't read this file");
});
