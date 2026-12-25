// The queue can hold thousands of songs: its rows are made only while it's open, filled in only near the
// screen, and only the rows between two songs change when one follows the other. Runs queue.js against a
// tiny stand-in DOM in which every row is 60 tall and the screen shows ten.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const JS = path.join(__dirname, '../../main/assets/js');
const ROW = 60;
const VIEW = 600;

class Node {
  constructor(tag) {
    this.tagName = tag; this.children = []; this.className = ''; this.hidden = false; this.dataset = {}; this.attrs = {};
    this.listeners = {}; this.style = {}; this.value = ''; this.scrollTop = 0; this.offsetHeight = ROW;
  }
  appendChild(c) { this.children.push(c); c.parentNode = this; return c; }
  replaceWith(n) { const p = this.parentNode; p.children[p.children.indexOf(this)] = n; n.parentNode = p; }
  // Rows are stacked; hidden ones take no room, as in the page.
  get offsetTop() {
    if (!this.parentNode || this.hidden) return 0;
    let y = 0;
    for (const c of this.parentNode.children) { if (c === this) return y; if (!c.hidden) y += ROW; }
    return y;
  }
  setAttribute(k, v) { this.attrs[k] = v; }
  addEventListener(t, f) { (this.listeners[t] = this.listeners[t] || []).push(f); }
  set textContent(v) { this._text = v; this.children = []; }
  get textContent() { return this._text; }
  get classList() {
    const list = () => this.className.split(' ').filter(Boolean);
    const set = (l) => { this.className = l.join(' '); };
    return {
      add: (c) => set(list().filter((x) => x !== c).concat(c)), remove: (c) => set(list().filter((x) => x !== c)), contains: (c) => list().includes(c),
      toggle: (c, on) => set(list().filter((x) => x !== c).concat(on ? c : []))
    };
  }
  querySelector(sel) { return sel === '.mark use' && this.mark ? this.mark : null; }
  focus() {}
  blur() {}
}

function load() {
  const byId = {};
  const $ = (id) => (byId[id] = byId[id] || new Node('div'));
  const body = new Node('div');
  Object.defineProperties(body, { offsetTop: { value: 0 }, clientHeight: { value: VIEW } });
  const onScreen = [];
  let screen = 'library';
  const document = {
    querySelector: (sel) => (sel === '#s-queue .body' ? body : sel === '#q-list .now' ? $('q-list').children.find((c) => c.classList.contains('now')) || null : null),
    addEventListener: (t, f) => { if (t === 'screen') onScreen.push(f); }
  };
  const el = (t, c, text) => { const n = new Node(t); n.className = c || ''; if (text != null) n._text = text; return n; };
  const next = [];
  const sort = { busy: () => false, hold() {}, grip: () => el('span', 'grip') };
  const R = {
    ui: { $, el, icon: () => el('svg'), iconButton: () => el('button', 'icon'), sheet() {}, art: (id) => Object.assign(el('span', 'art'), { id }), snack() {}, screen: () => screen },
    sortable: { make: () => sort }, format: { time: String }, player: { upNext: (it) => next.push(it && it.id) }
  };
  const window = { R, document, console, setTimeout, clearTimeout, addEventListener() {}, Android: {} };
  window.window = window;
  vm.runInContext(fs.readFileSync(path.join(JS, 'queue.js'), 'utf8'), vm.createContext(window));
  $('s-queue').querySelector = () => body;
  R.queue.init();
  const list = $('q-list');
  return {
    window, $, body, list, next, sort,
    show: (name) => { screen = name; onScreen.forEach((f) => f({ detail: name })); },
    scroll: (y) => { body.scrollTop = y; body.listeners.scroll.forEach((f) => f()); },
    full: () => list.children.flatMap((li, i) => (li.children.length ? [i] : []))
  };
}

const songs = (n) => Array.from({ length: n }, (_, i) => ({ i, id: 't:' + i, title: 'Song ' + i, artist: 'X', dur: 60000 }));

test('a closed queue makes no rows until it is opened, but its count and the next song are right', () => {
  const q = load();
  q.window.onQueue(songs(100), 4, false);
  assert.strictEqual(q.list.children.length, 0);
  assert.strictEqual(q.$('q-sub').textContent, '100 tracks · 95 min');
  assert.strictEqual(q.next.pop(), 't:5');
  q.show('queue');
  assert.strictEqual(q.list.children.length, 100);
});

test('only rows near the screen are filled in, and more as it scrolls', () => {
  const q = load();
  q.window.onQueue(songs(2000), 0, false);
  q.show('queue');
  assert.strictEqual(q.list.children.length, 2000);
  assert.ok(q.full().length <= 30, q.full().length + ' rows filled');
  q.scroll(1000 * ROW);
  for (let i = 1000; i < 1010; i++) assert.ok(q.full().includes(i), 'row ' + i + ' is on screen');
  assert.ok(q.full().length <= 75);
});

test('opening the queue far down shows the playing song and its neighbours', () => {
  const q = load();
  q.window.onQueue(songs(2000), 1500, false);
  q.show('queue');
  assert.strictEqual(q.body.scrollTop, 1500 * ROW - 60);
  for (let i = 1499; i < 1509; i++) assert.ok(q.full().includes(i));
});

test('the next song changes two rows and leaves the others as they are', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(50), 3, false);
  const before = q.list.children.slice();
  q.window.onQueueAt(4);
  const changed = q.list.children.flatMap((li, i) => (li === before[i] ? [] : [i]));
  assert.deepStrictEqual(changed, [3, 4]);
  assert.match(q.list.children[3].className, /\bplayed\b/);
  assert.match(q.list.children[4].className, /\bnow\b/);
  assert.ok(q.list.children[4].children.length, 'and they are filled in');
  assert.strictEqual(q.next.pop(), 't:5');
});

test('the same song again changes nothing', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(50), 3, false);
  const before = q.list.children.slice();
  q.window.onQueueAt(3);
  assert.ok(q.list.children.every((li, i) => li === before[i]));
});

test('songs that go by while the queue is closed show when it is opened again', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(500), 0, false);
  q.show('library');
  q.window.onQueueAt(400);
  q.show('queue');
  assert.match(q.list.children[400].className, /\bnow\b/);
  assert.ok(q.full().includes(400) && q.full().includes(405));
  assert.strictEqual(q.list.children.filter((li) => /\bnow\b/.test(li.className)).length, 1);
});

test('in play order while shuffled, the current song is found by its own position', () => {
  const q = load();
  q.show('queue');
  const items = songs(10).reverse();
  q.window.onQueue(items, 9, true);
  q.window.onQueueAt(7);
  assert.match(q.list.children[2].className, /\bnow\b/);
});

test('searching fills in the matches wherever they are in the queue', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(2000), 0, false);
  q.$('q-search').listeners.click.forEach((f) => f());
  q.$('q-q').value = 'song 1987';
  q.$('q-q').listeners.input.forEach((f) => f());
  assert.deepStrictEqual(q.list.children.flatMap((li, i) => (li.hidden ? [] : [i])), [1987]);
  assert.ok(q.full().includes(1987));
});

test('new pictures are shown after tags are saved', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(20), 0, false);
  const before = q.list.children[5];
  q.window.R.queue.refresh();
  assert.notStrictEqual(q.list.children[5], before);
  assert.ok(q.list.children[5].children.length);
});

test('a change while a row is held waits', () => {
  const q = load();
  q.show('queue');
  q.window.onQueue(songs(20), 0, false);
  q.sort.busy = () => true;
  const before = q.list.children.slice();
  q.window.onQueueAt(5);
  q.window.onQueue(songs(3), 0, false);
  assert.ok(q.list.children.length === 20 && q.list.children.every((li, i) => li === before[i]));
});
