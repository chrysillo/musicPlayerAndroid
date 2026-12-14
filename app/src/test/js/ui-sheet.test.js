// Guards the menus and dialogs from ui.js: a ⋮ near the top opens its menu from the top, anything else
// from the bottom; a menu closes on a tap outside, on Back and on a swipe towards its edge; dialogs open
// and close. Runs ui.js against a tiny stand-in DOM with timers run by hand.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const JS = path.join(__dirname, '../../main/assets/js');

class Node {
  constructor(tag) {
    this.tagName = tag; this.children = []; this.parent = null; this.className = ''; this.attrs = {};
    this.listeners = {}; this.style = {}; this.offsetHeight = 300; this.top = 0;
  }
  appendChild(c) { c.parent = this; this.children.push(c); return c; }
  remove() { if (this.parent) this.parent.children = this.parent.children.filter((c) => c !== this); this.parent = null; }
  setAttribute(k, v) { this.attrs[k] = v; }
  getAttribute(k) { return this.attrs[k]; }
  addEventListener(t, f, o) { (this.listeners[t] = this.listeners[t] || []).push({ f, capture: o === true || !!(o && o.capture) }); }
  removeEventListener(t, f) { this.listeners[t] = (this.listeners[t] || []).filter((l) => l.f !== f); }
  setPointerCapture() {}
  getBoundingClientRect() { return { top: this.top }; }
  set textContent(v) { this._text = v; this.children = []; }
  get textContent() { return this._text; }
  closest(sel) { for (let n = this; n; n = n.parent) if (n.tagName === sel) return n; return null; }
  querySelector(sel) {
    const m = /^use\[href="(.+)"\]$/.exec(sel);
    for (const c of this.children) {
      if (m ? c.tagName === 'use' && c.attrs.href === m[1] : c.tagName === sel) return c;
      const r = c.querySelector(sel); if (r) return r;
    }
    return null;
  }
  // Fires an event here and up through the parents, capture listeners first.
  fire(type, props = {}) {
    const path = []; for (let n = this; n; n = n.parent) path.push(n);
    const e = Object.assign({ type, target: this, stopped: false, stopPropagation() { this.stopped = true; }, stopImmediatePropagation() { this.stopped = true; }, preventDefault() {} }, props);
    for (const capture of [true, false]) {
      for (const n of capture ? path.slice().reverse() : path) {
        for (const l of (n.listeners[type] || []).slice()) if (l.capture === capture && !e.stopped) l.f(e);
        if (e.stopped) return e;
      }
    }
    return e;
  }
}

function load() {
  const body = new Node('body');
  const doc = new Node('document');
  doc.body = body; body.parent = doc;
  doc.getElementById = () => new Node('div');
  doc.querySelectorAll = () => [];
  // Descendant chains of classes, such as ".scrim.center .dialog-actions".
  const all = (n) => n.children.flatMap((c) => [c].concat(all(c)));
  const has = (n, part) => part.split('.').filter(Boolean).every((c) => n.className.split(' ').includes(c));
  doc.querySelector = (sel) => {
    let found = [body];
    for (const part of sel.trim().split(/\s+/)) found = found.flatMap((r) => all(r).filter((n) => has(n, part)));
    return found[0] || null;
  };
  doc.createElement = (t) => new Node(t);
  doc.createElementNS = (_, t) => new Node(t);
  doc.dispatchEvent = () => {};
  let timers = [];
  const ctx = vm.createContext({
    document: doc, innerHeight: 800, navigator: {}, CustomEvent: class {},
    setTimeout: (f) => { timers.push(f); return timers.length; }, clearTimeout: () => {}
  });
  ctx.window = ctx;
  vm.runInContext(fs.readFileSync(path.join(JS, 'ui.js'), 'utf8'), ctx, { filename: 'ui.js' });
  const flush = () => { const t = timers; timers = []; t.forEach((f) => f()); };
  const scrim = () => body.children.find((c) => c.className.split(' ').includes('scrim')) || null;
  const more = (top) => {
    const b = new Node('button'); b.top = top;
    const svg = b.appendChild(new Node('svg')); svg.appendChild(new Node('use')).setAttribute('href', '#i-more');
    body.appendChild(b);
    return b;
  };
  return { R: ctx.R, body, flush, scrim, more };
}

const items = (ran) => [{ label: 'One', run: () => ran.push('one') }];

test('a menu from a ⋮ near the top drops from the top', () => {
  const { R, scrim, more } = load();
  more(20).fire('click');
  R.ui.sheet('Menu', items([]));
  assert.ok(scrim().className.split(' ').includes('top'));
});

test('a menu from a ⋮ low down, or from no ⋮ at all, rises from the bottom', () => {
  const { R, scrim, more, flush } = load();
  more(700).fire('click');
  R.ui.sheet('Menu', items([]));
  assert.ok(!scrim().className.includes('top'));
  R.ui.closeTop(); flush();
  R.ui.sheet('Menu', items([]));
  assert.ok(!scrim().className.includes('top'));
});

test('a menu closes on a tap outside and on Back', () => {
  const { R, scrim, flush } = load();
  R.ui.sheet('Menu', items([]));
  scrim().fire('click'); flush();
  assert.strictEqual(scrim(), null);
  R.ui.sheet('Menu', items([]));
  assert.strictEqual(R.ui.closeTop(), true); flush();
  assert.strictEqual(scrim(), null);
});

test('picking an item closes the menu and runs it', () => {
  const { R, scrim, flush } = load();
  const ran = [];
  R.ui.sheet('Menu', items(ran));
  scrim().children[0].children.find((c) => c.tagName === 'button').fire('click'); flush();
  assert.deepStrictEqual(ran, ['one']);
  assert.strictEqual(scrim(), null);
});

for (const [where, top, dir] of [['bottom', 700, 1], ['top', 20, -1]]) {
  test('swiping a ' + where + ' menu towards its edge closes it, a short swipe does not', () => {
    const { R, scrim, flush, more } = load();
    const swipe = (dy) => {
      const box = scrim().children[0];
      box.fire('pointerdown', { clientY: 400, pointerId: 1 });
      box.fire('pointermove', { clientY: 400 + dir * dy, pointerId: 1 });
      box.fire('pointerup', { clientY: 400 + dir * dy, pointerId: 1 });
      flush();
    };
    more(top).fire('click');
    R.ui.sheet('Menu', items([]));
    swipe(40);
    assert.ok(scrim(), 'a short swipe springs back');
    swipe(200);
    assert.strictEqual(scrim(), null);
  });
}

test('the release ending a swipe does not press the item under it', () => {
  const { R, scrim } = load();
  const ran = [];
  R.ui.sheet('Menu', items(ran));
  const box = scrim().children[0];
  const item = box.children.find((c) => c.tagName === 'button');
  box.fire('pointerdown', { clientY: 400, pointerId: 1 });
  box.fire('pointermove', { clientY: 430, pointerId: 1 });
  box.fire('pointerup', { clientY: 430, pointerId: 1 });
  item.fire('click');
  assert.deepStrictEqual(ran, []);
});

test('dialogs open and close', () => {
  const { R, scrim, flush } = load();
  R.ui.alert('Title', 'Text');
  assert.ok(scrim());
  assert.strictEqual(R.ui.closeTop(), true); flush();
  assert.strictEqual(scrim(), null);
  R.ui.confirm('Title', 'Text', 'Go', () => {});
  assert.ok(scrim());
  R.ui.closeTop(); flush();
  assert.strictEqual(scrim(), null);
});
