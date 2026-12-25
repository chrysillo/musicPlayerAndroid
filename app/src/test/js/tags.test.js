// The tag editor opens without waiting for the files: its fields fill in when native answers.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

class Node {
  constructor(tag) {
    this.tagName = tag.toUpperCase(); this.children = []; this.className = ''; this.textContent = '';
    this.hidden = false; this.value = ''; this.defaultValue = ''; this.classes = new Set(); this.listeners = {};
    this.classList = {
      add: (c) => this.classes.add(c), remove: (c) => this.classes.delete(c), contains: (c) => this.classes.has(c),
      toggle: (c, on) => { if (on) this.classes.add(c); else this.classes.delete(c); }
    };
  }
  appendChild(c) { c.parentNode = this; this.children.push(c); return c; }
  insertBefore(c) { return this.appendChild(c); }
  setAttribute() {}
  removeAttribute() {}
  addEventListener(t, f) { this.listeners[t] = f; }
  closest() { return this.parentNode; }
  querySelector() { return null; }
}

function open(info) {
  const byId = {};
  const $ = (id) => (byId[id] = byId[id] || new Node('div'));
  $('tg-dd').parentNode = new Node('span');
  const inputs = [];
  let screen = 'library';
  const calls = [];
  const document = {
    querySelector: () => new Node('div'),
    querySelectorAll: (sel) => (sel.startsWith('#tg-form') ? inputs : []),
    createElement: (t) => { const n = new Node(t); if (t === 'input') inputs.push(n); return n; }
  };
  const Android = {
    tagsBusy: () => false, tagsOf: () => JSON.stringify(info),
    readTags: (id, n) => calls.push(['readTags', id, n]), genreOptions() {},
    saveTags: (id, json) => calls.push(['saveTags', id, JSON.parse(json)])
  };
  const el = (t, c, text) => { const n = new Node(t); n.className = c || ''; if (text) n.textContent = text; return n; };
  const window = { Android, document, Image: function () { return new Node('img'); }, setTimeout, console };
  window.window = window;
  window.R = { ui: { $, el, icon: () => new Node('svg'), artUrl: (id) => id, snack() {}, screen: () => screen, show: (s) => { screen = s; } } };
  vm.runInContext(fs.readFileSync(path.join(__dirname, '../../main/assets/js/tags.js'), 'utf8'), vm.createContext(window));
  window.R.tags.init();
  window.R.tags.edit({ id: 'x', name: 'X' });
  return { window, calls, inputs, screen: () => screen, input: (k) => inputs.find((i) => i.name === k), save: () => $('tg-save').listeners.click() };
}

const song = { folder: false, count: 1, file: 'a.mp3', fields: {} };

test('the editor is on screen before the tags are read, then fills in', () => {
  const e = open(song);
  assert.strictEqual(e.screen(), 'tags');
  const [name, id, n] = e.calls[0];
  assert.deepStrictEqual([name, id], ['readTags', 'x']);
  e.window.onTagFields(n, { fields: { title: 'T', year: '1999' } });
  assert.strictEqual(e.input('title').value, 'T');
  assert.strictEqual(e.input('year').defaultValue, '1999');
});

test('what was typed before the tags arrived stays, and only that is saved', () => {
  const e = open(song);
  e.input('title').value = 'Mine';
  e.window.onTagFields(e.calls[0][2], { fields: { title: 'T', artist: 'A' } });
  assert.strictEqual(e.input('title').value, 'Mine');
  e.save();
  assert.deepStrictEqual(e.calls.at(-1), ['saveTags', 'x', { fields: { title: 'Mine' }, art: 'keep' }]);
});

test('an answer to an earlier request is ignored', () => {
  const e = open(song);
  e.window.onTagFields(e.calls[0][2] - 1, { fields: { title: 'Old' } });
  assert.strictEqual(e.input('title').value, '');
});

test('a save that did not happen reads the tags again if they had not arrived', () => {
  const e = open(song);
  e.input('title').value = 'Mine';
  e.save();
  e.window.onTagsSaved(false);
  assert.strictEqual(e.calls.at(-1)[0], 'readTags');
  assert.ok(e.calls.at(-1)[2] > e.calls[0][2]);
});

test('choosing a cover for a folder of several albums reads no tags', () => {
  const cover = (n) => ({ ids: ['t:' + n], album: 'A' + n, on: false });
  const e = open({ folder: true, count: 40, fields: {}, covers: [cover(1), cover(2)] });
  assert.strictEqual(e.screen(), 'tags');
  assert.deepStrictEqual(e.calls, []);
});
