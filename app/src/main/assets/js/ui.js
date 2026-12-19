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
  // The last ⋮ button pressed: a sheet it opens near the top of the screen drops down from the top,
  // unless the button sits low on its own area (Now playing's, at the foot of the cover).
  let lastMore = null;
  document.addEventListener('click', (e) => {
    lastMore = e.target.closest && e.target.closest('button') && e.target.closest('button').querySelector('use[href="#i-more"]') ? e.target.closest('button') : null;
  }, true);

  function sheet(title, items) {
    closeTop();
    const fromTop = lastMore && lastMore.id !== 'np-more' && lastMore.getBoundingClientRect().top < innerHeight / 2;
    lastMore = null;
    const box = el('div', 'sheet');
    if (title) box.appendChild(el('p', 'sheet-title', title));
    items.forEach((it) => {
      const b = el('button', 'sheet-item' + (it.danger ? ' danger' : ''));
      if (it.icon) b.appendChild(icon(it.icon));
      b.appendChild(el('span', null, it.label));
      b.addEventListener('click', () => { closeTop(); it.run(); });
      box.appendChild(b);
    });
    present(box, fromTop, null, 'scrim' + (fromTop ? ' top' : ''));
    return box;
  }

  // A sheet of its own content (the tag lookup), from the bottom: swiping it down anywhere but on
  // what matches [scrolls] (its own scrolling list), a tap outside or Back puts it away, and then [onClose] runs.
  function panel(box, scrolls, onClose) {
    closeTop();
    present(box, false, scrolls, 'scrim', onClose);
  }

  function present(box, fromTop, scrolls, cls, onClose) {
    const scrim = el('div', cls);
    scrim.appendChild(box);
    scrim.addEventListener('click', (e) => { if (e.target === scrim) closeTop(); });
    document.body.appendChild(scrim);
    // It slides in from its edge and back out to it when closed.
    const out = fromTop ? -1 : 1;
    const slide = (y, ms) => {
      box.style.transition = ms ? 'transform ' + ms + 'ms ease-out' : 'none';
      box.style.transform = y ? 'translateY(' + y + 'px)' : '';
      scrim.style.transition = ms ? 'background-color ' + ms + 'ms ease-out' : 'none';
      scrim.style.backgroundColor = 'rgba(0,0,0,' + (0.55 * Math.max(0, 1 - Math.abs(y) / box.offsetHeight)) + ')';
    };
    slide(out * box.offsetHeight, 0);
    box.getBoundingClientRect();
    slide(0, 120);
    closer = () => { slide(out * box.offsetHeight, 100); setTimeout(() => scrim.remove(), 100); if (onClose) onClose(); };
    // Swiping it towards its edge puts it away; let go short of a third and it springs back.
    let drag = null;
    box.addEventListener('pointerdown', (e) => {
      if (scrolls && e.target.closest && e.target.closest(scrolls)) return;
      // A slider in it (the sleep timer's) drags its thumb, not the sheet.
      if (e.target.closest && e.target.closest('input[type=range]')) return;
      drag = { y: e.clientY, id: e.pointerId, d: 0, on: false };
    });
    box.addEventListener('pointermove', (e) => {
      if (!drag || e.pointerId !== drag.id) return;
      const d = (e.clientY - drag.y) * out;
      if (!drag.on && d > 8) { drag.on = true; try { box.setPointerCapture(e.pointerId); } catch (_) { /* gone */ } }
      if (!drag.on) return;
      drag.d = Math.max(0, d);
      slide(out * drag.d, 0);
    });
    const end = (e) => {
      if (!drag || e.pointerId !== drag.id) return;
      const { on, d } = drag;
      drag = null;
      if (!on) return;
      // The release that ends a swipe doesn't also press an item.
      const eat = (ev) => { ev.stopPropagation(); ev.preventDefault(); };
      box.addEventListener('click', eat, true);
      setTimeout(() => box.removeEventListener('click', eat, true), 0);
      // A third of the way, or 200px for a tall one.
      if (d > Math.min(box.offsetHeight / 3, 200)) closeTop(); else slide(0, 120);
    };
    box.addEventListener('pointerup', end);
    box.addEventListener('pointercancel', end);
  }

  let snackTimer = 0;
  // Sits over the mini player (or the tabs), clear of the list; swipe it sideways to dismiss.
  function hideSnack(dir) {
    const s = $('snack');
    clearTimeout(snackTimer);
    if (s.hidden) return;
    s.style.transition = '';
    s.style.transform = dir ? 'translateX(' + (dir * 120) + '%)' : 'translateY(16px)';
    s.style.opacity = '0';
    snackTimer = setTimeout(() => { s.hidden = true; }, 200);
  }

  // action: { label, run }, a button at the end (Undo); the message then stays a little longer.
  function snack(text, action) {
    const s = $('snack');
    s.textContent = '';
    s.appendChild(el('span', 'grow', text));
    if (action) {
      const b = el('button', 'snack-act', action.label);
      b.addEventListener('click', () => { hideSnack(0); action.run(); });
      s.appendChild(b);
    }
    const mini = $('mini');
    const anchor = mini && !mini.hidden ? mini : $('tabs');
    const r = anchor && anchor.getBoundingClientRect ? anchor.getBoundingClientRect() : null;
    s.style.bottom = r && r.height ? (innerHeight - r.bottom + 8) + 'px' : '';
    const fresh = s.hidden;
    s.hidden = false;
    if (fresh) {
      s.style.transition = 'none';
      s.style.transform = 'translateY(16px)';
      s.style.opacity = '0';
      void s.offsetHeight;
      s.style.transition = '';
    }
    s.style.transform = '';
    s.style.opacity = '';
    clearTimeout(snackTimer);
    snackTimer = setTimeout(() => { hideSnack(0); }, action ? 5000 : 1500);
  }

  (function swipeSnack() {
    const s = $('snack');
    if (!s || !s.addEventListener) return;
    let x0 = null;
    let dx = 0;
    s.addEventListener('pointerdown', (e) => {
      if (e.target.closest && e.target.closest('button')) return;
      x0 = e.clientX; dx = 0;
      clearTimeout(snackTimer);
      s.style.transition = 'none';
      if (s.setPointerCapture) s.setPointerCapture(e.pointerId);
    });
    s.addEventListener('pointermove', (e) => {
      if (x0 === null) return;
      dx = e.clientX - x0;
      s.style.transform = 'translateX(' + dx + 'px)';
      s.style.opacity = String(Math.max(0.2, 1 - Math.abs(dx) / s.offsetWidth));
    });
    const end = () => {
      if (x0 === null) return;
      x0 = null;
      s.style.transition = '';
      if (Math.abs(dx) > s.offsetWidth * 0.3) { hideSnack(Math.sign(dx)); return; }
      s.style.transform = '';
      s.style.opacity = '';
      snackTimer = setTimeout(() => { hideSnack(0); }, 3000);
    };
    s.addEventListener('pointerup', end);
    s.addEventListener('pointercancel', end);
  })();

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
      img.src = artUrl(id);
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
    setTimeout(() => { input.focus(); const n = input.value.length; input.setSelectionRange(n, n); }, 50);
  }

  // Covers by media ID. The version goes up after tags are saved, so the WebView doesn't keep
  // showing a cover it already decoded for the same address.
  let artVersion = 0;
  function artUrl(id) {
    return 'https://art.invalid/' + encodeURIComponent(id) + (artVersion ? '?v=' + artVersion : '');
  }
  function artChanged() { artVersion++; }

  R.ui = { $, el, icon, iconButton, sheet, panel, closeTop, snack, show, onHold, alert, confirm, ask, art, artUrl, artChanged, screen: () => current };
})(window.R = window.R || {});
