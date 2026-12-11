// DOM helpers, screens, the bottom sheet and the snackbar.
(function (R) {
  const $ = (id) => document.getElementById(id);
  const SVG = 'http://www.w3.org/2000/svg';

  function el(tag, cls, text) {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function icon(name) {
    const s = document.createElementNS(SVG, 'svg');
    const u = document.createElementNS(SVG, 'use');
    u.setAttribute('href', '#i-' + name);
    s.appendChild(u);
    return s;
  }

  function iconButton(name, label, run) {
    const b = el('button', 'icon');
    b.setAttribute('aria-label', label);
    b.appendChild(icon(name));
    b.addEventListener('click', (e) => { e.stopPropagation(); run(); });
    return b;
  }

  // One sheet at a time; Back closes it first.
  let closer = null;
  function closeTop() {
    if (!closer) return false;
    const c = closer;
    closer = null;
    c();
    return true;
  }

  // items: { label, icon, danger, run }
  function sheet(title, items) {
    closeTop();
    const scrim = el('div', 'scrim');
    const box = el('div', 'sheet');
    if (title) box.appendChild(el('p', 'sheet-title', title));
    items.forEach((it) => {
      const b = el('button', 'sheet-item' + (it.danger ? ' danger' : ''));
      if (it.icon) b.appendChild(icon(it.icon));
      b.appendChild(el('span', null, it.label));
      b.addEventListener('click', () => { closeTop(); it.run(); });
      box.appendChild(b);
    });
    scrim.appendChild(box);
    scrim.addEventListener('click', (e) => { if (e.target === scrim) closeTop(); });
    document.body.appendChild(scrim);
    closer = () => scrim.remove();
  }

  let snackTimer = 0;
  // action: { label, run }, a button at the end (Undo); the message then stays a little longer.
  function snack(text, action) {
    const s = $('snack');
    s.textContent = '';
    s.appendChild(el('span', 'grow', text));
    if (action) {
      const b = el('button', 'snack-act', action.label);
      b.addEventListener('click', () => { s.hidden = true; action.run(); });
      s.appendChild(b);
    }
    s.hidden = false;
    clearTimeout(snackTimer);
    snackTimer = setTimeout(() => { s.hidden = true; }, action ? 5000 : 1500);
  }

  let current = 'library';
  function show(name) {
    document.querySelectorAll('.screen').forEach((s) => s.classList.toggle('on', s.id === 's-' + name));
    current = name;
    document.dispatchEvent(new CustomEvent('screen', { detail: name }));
  }

  // Holding an element for half a second runs fn; the tap that ends the hold doesn't also count as a click.
  function onHold(target, fn) {
    let timer = 0;
    let start = null;
    let held = false;
    const cancel = () => { clearTimeout(timer); timer = 0; };
    target.addEventListener('pointerdown', (e) => {
      if (e.target.closest('button, .grip')) return;
      held = false;
      start = { x: e.clientX, y: e.clientY };
      timer = setTimeout(() => { held = true; timer = 0; if (navigator.vibrate) navigator.vibrate(15); fn(); }, 500);
    });
    target.addEventListener('pointermove', (e) => {
      if (timer && start && Math.hypot(e.clientX - start.x, e.clientY - start.y) > 10) cancel();
    });
    ['pointerup', 'pointercancel', 'pointerleave'].forEach((t) => target.addEventListener(t, cancel));
    target.addEventListener('click', (e) => { if (held) { e.stopImmediatePropagation(); e.preventDefault(); held = false; } }, true);
    target.addEventListener('contextmenu', (e) => e.preventDefault());
  }

  // A message with an OK button.
  function alert(title, text) {
    closeTop();
    const scrim = el('div', 'scrim center');
    const box = el('div', 'dialog');
    box.appendChild(el('p', 'dialog-title', title));
    if (text) box.appendChild(el('p', 'dialog-text', text));
    const row = el('div', 'dialog-actions');
    const ok = el('button', 'text-btn', 'OK');
    ok.addEventListener('click', closeTop);
    row.appendChild(ok);
    box.appendChild(row);
    scrim.appendChild(box);
    scrim.addEventListener('click', (e) => { if (e.target === scrim) closeTop(); });
    document.body.appendChild(scrim);
    closer = () => scrim.remove();
  }

  // A square picture for a track or folder: its artwork, or the given icon when it has none.
  function art(id, fallback) {
    const box = el('span', 'art');
    box.appendChild(icon(fallback));
    if (id) {
      const img = new Image();
      img.alt = '';
      img.loading = 'lazy';
      img.onload = () => box.classList.add('has');
      img.src = 'https://art.invalid/' + encodeURIComponent(id);
      box.appendChild(img);
    }
    return box;
  }

  // A question with Cancel and an action button; run() is called only if the action is chosen.
  function confirm(title, text, action, run) {
    alert(title, text);
    const row = document.querySelector('.scrim.center .dialog-actions');
    row.textContent = '';
    const cancel = el('button', 'text-btn', 'Cancel');
    cancel.addEventListener('click', closeTop);
    const ok = el('button', 'text-btn danger', action);
    ok.addEventListener('click', () => { closeTop(); run(); });
    row.appendChild(cancel);
    row.appendChild(ok);
  }

  // A question with a text box; run(text) is called with what was typed, if it isn't blank.
  function ask(title, value, action, run) {
    alert(title, null);
    const box = document.querySelector('.scrim.center .dialog');
    const row = box.querySelector('.dialog-actions');
    const input = el('input', 'dialog-input');
    input.type = 'text';
    input.value = value || '';
    input.maxLength = 80;
    input.autocomplete = 'off';
    input.setAttribute('enterkeyhint', 'done');
    box.insertBefore(input, row);
    row.textContent = '';
    const cancel = el('button', 'text-btn', 'Cancel');
    cancel.addEventListener('click', closeTop);
    const ok = el('button', 'text-btn', action);
    const go = () => { const t = input.value.trim(); if (!t) return; closeTop(); run(t); };
    ok.addEventListener('click', go);
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') go(); });
    row.appendChild(cancel);
    row.appendChild(ok);
    setTimeout(() => { input.focus(); input.select(); }, 50);
  }

  R.ui = { $, el, icon, iconButton, sheet, closeTop, snack, show, onHold, alert, confirm, ask, art, screen: () => current };
})(window.R = window.R || {});
