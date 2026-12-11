// The queue screen, in play order (shuffled while shuffle is on): what's played, dimmed; what's playing,
// on a card with its progress; then what's next. Tap a row to play it, ✕ to remove it, hold it and drag
// to move it (shuffle off); holding without moving, or any hold with shuffle on, opens its menu.
(function (R) {
  const { $, el, icon, iconButton, sheet, art } = R.ui;

  // The last list, for the time left and the card's progress.
  let shown = { items: [], nowAt: -1, shuffled: false };

  const titleOf = (it) => it.title || 'Track';
  const artistOf = (it) => {
    const t = titleOf(it);
    return it.artist && it.artist.toLowerCase() !== t.toLowerCase() ? it.artist : '';
  };

  window.onQueue = function (items, current, shuffled) {
    if (drag || pending) { stale = true; return; } // a fresh list mid-hold would pull the row from under the finger
    stale = false;
    const list = $('q-list');
    const first = list.children.length === 0;
    list.textContent = '';
    // While shuffled the list is in play order; each item's own position, it.i, is what the player uses.
    const posOf = (it, i) => (it.i === undefined ? i : it.i);
    const nowAt = items.findIndex((it, i) => posOf(it, i) === current);
    shown = { items, nowAt, shuffled };
    items.forEach((it, i) => {
      const at = posOf(it, i);
      const title = titleOf(it);
      const artist = artistOf(it);
      let li;
      if (i === nowAt) {
        li = el('li', 'row now');
        li.appendChild(art(it.id, 'note'));
        const name = el('span', 'name', title);
        if (artist) name.appendChild(el('small', null, artist));
        const prog = el('span', 'q-prog');
        const bar = el('i');
        bar.appendChild(el('b'));
        prog.appendChild(bar);
        prog.appendChild(el('span', 'q-time'));
        name.appendChild(prog);
        li.appendChild(name);
        const bars = icon('bars');
        bars.classList.add('bars');
        li.appendChild(bars);
      } else if (nowAt >= 0 && i < nowAt) {
        li = el('li', 'row played');
        li.appendChild(art(it.id, 'note'));
        const name = el('span', 'name', title);
        if (artist) name.appendChild(el('span', 'muted', ' · ' + artist));
        li.appendChild(name);
      } else {
        li = el('li', 'row');
        li.appendChild(art(it.id, 'note'));
        const name = el('span', 'name', title);
        const sub = [artist, it.dur > 0 ? R.format.time(it.dur) : ''].filter(Boolean).join(' · ');
        if (sub) name.appendChild(el('small', null, sub));
        li.appendChild(name);
      }
      // Every row keeps its grip (shuffle off) and its ✕.
      if (!shuffled) li.appendChild(grip(li, i));
      li.appendChild(iconButton('close', 'Remove ' + title, () => Android.removeAt(at)));
      list.appendChild(li);
      li.classList.add('q');
      li.dataset.pos = String(i);
      li.addEventListener('click', () => Android.jump(at));
      hold(li, i, () => sheet(artist ? artist + ' – ' + title : title, [
        { label: 'Play now', icon: 'play', run: () => Android.jump(at) },
        { label: 'Remove from queue', icon: 'close', run: () => Android.removeAt(at) },
        { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: title }) },
        { label: 'Delete file', icon: 'trash', danger: true, run: () => R.tags.remove({ id: it.id, name: title }) }
      ]));
    });
    $('q-empty').hidden = items.length > 0;
    $('q-clear').hidden = items.length === 0;
    $('q-sub').hidden = items.length === 0;
    if (R.player) R.player.upNext(nowAt >= 0 && nowAt < items.length - 1 ? items[nowAt + 1] : null);
    progress(lastPos, lastDur);
    if (first) scrollToNow();
  };

  // From the player, every tick: the card's progress and the time left.
  let lastPos = 0;
  let lastDur = 0;
  function progress(pos, dur) {
    lastPos = pos;
    lastDur = dur;
    const { items, nowAt, shuffled } = shown;
    const card = document.querySelector('#q-list .now');
    if (card) {
      card.querySelector('.q-prog b').style.width = (dur > 0 ? Math.min(100, (pos / dur) * 100) : 0).toFixed(2) + '%';
      card.querySelector('.q-time').textContent = R.format.time(pos) + ' / ' + R.format.time(dur);
    }
    let left = nowAt >= 0 ? Math.max(0, dur - pos) : 0;
    for (let i = Math.max(nowAt + 1, 0); i < items.length; i++) left += items[i].dur > 0 ? items[i].dur : 0;
    const mins = Math.round(left / 60000);
    const hint = shuffled ? 'tap to play, ✕ to remove, hold for more' : 'tap to play, ✕ to remove, drag the grip or hold to move';
    $('q-sub').textContent = [items.length + (items.length === 1 ? ' track' : ' tracks'), mins + ' min left', hint].join(' · ');
  }

  // Opening the queue shows what's playing near the top, with the last played track above it.
  function scrollToNow() {
    const card = document.querySelector('#q-list .now');
    const body = document.querySelector('#s-queue .body');
    if (card) body.scrollTop = Math.max(0, card.offsetTop - body.offsetTop - 60);
  }

  // ---- Holding a row: to move it (shuffle off) or for its menu ----

  let drag = null;     // the row being moved: { li, from, to, startY, mids, h, rows, others }
  let pending = null;  // a row being held, not yet long enough
  let stale = false;   // a list came while holding; ask again after

  function hold(li, index, menu) {
    let timer = 0;
    let start = null;
    let held = false;
    li.addEventListener('pointerdown', (e) => {
      if (e.target.closest('button, .grip') || e.button > 0) return;
      held = false;
      start = { x: e.clientX, y: e.clientY, id: e.pointerId };
      pending = li;
      timer = setTimeout(() => {
        timer = 0;
        held = true;
        if (navigator.vibrate) navigator.vibrate(15);
        if (shown.shuffled) { pending = null; menu(); return; }
        begin(li, index, start, menu);
      }, 450);
    });
    li.addEventListener('pointermove', (e) => {
      if (!start || e.pointerId !== start.id) return;
      if (timer && Math.hypot(e.clientX - start.x, e.clientY - start.y) > 10) { clearTimeout(timer); timer = 0; pending = null; }
      if (drag && drag.li === li) move(e);
    });
    const end = (e) => {
      if (!start || e.pointerId !== start.id) return;
      clearTimeout(timer);
      timer = 0;
      start = null;
      pending = null;
      if (drag && drag.li === li) finish(e.type === 'pointerup');
      else if (stale) Android.refreshQueue();
    };
    li.addEventListener('pointerup', end);
    li.addEventListener('pointercancel', end);
    // The tap that ends a hold doesn't also play the row.
    li.addEventListener('click', (e) => { if (held) { e.stopImmediatePropagation(); e.preventDefault(); held = false; } }, true);
    li.addEventListener('contextmenu', (e) => e.preventDefault());
  }

  // The grip moves its row straight away, without a hold.
  function grip(li, index) {
    const g = el('span', 'grip');
    g.setAttribute('aria-label', 'Drag to reorder');
    g.appendChild(icon('grip'));
    g.addEventListener('click', (e) => e.stopPropagation());
    g.addEventListener('pointerdown', (e) => {
      if (drag || e.button > 0) return;
      e.preventDefault();
      e.stopPropagation();
      const id = e.pointerId;
      begin(li, index, { y: e.clientY, id }, null);
      const onMove = (ev) => { if (ev.pointerId === id && drag && drag.li === li) move(ev); };
      const onEnd = (ev) => {
        if (ev.pointerId !== id) return;
        li.removeEventListener('pointermove', onMove);
        li.removeEventListener('pointerup', onEnd);
        li.removeEventListener('pointercancel', onEnd);
        if (drag && drag.li === li) finish(ev.type === 'pointerup');
      };
      li.addEventListener('pointermove', onMove);
      li.addEventListener('pointerup', onEnd);
      li.addEventListener('pointercancel', onEnd);
    });
    return g;
  }

  function begin(li, from, start, menu) {
    pending = null;
    const rows = Array.from(document.querySelectorAll('#q-list .q'));
    const mids = rows.map((r) => r.offsetTop + r.offsetHeight / 2);
    drag = { li, from, to: from, startY: start.y, mids, h: li.offsetHeight, rows, moved: false, menu };
    li.classList.add('dragging');
    $('q-list').classList.add('sorting');
    try { li.setPointerCapture(start.id); } catch (e) { /* the finger is already up */ }
  }

  function move(e) {
    const dy = e.clientY - drag.startY;
    if (Math.abs(dy) > 6) drag.moved = true;
    drag.li.style.transform = 'translateY(' + dy + 'px)';
    // It lands past every row whose middle it has passed.
    const centre = drag.mids[drag.from] + dy;
    let to = 0;
    drag.mids.forEach((m, i) => { if (i !== drag.from && m < centre) to++; });
    drag.to = to;
    // The rows between make room for it.
    drag.rows.forEach((r, i) => {
      if (r === drag.li) return;
      let shift = 0;
      if (to > drag.from && i > drag.from && i <= to) shift = -drag.h;
      if (to < drag.from && i < drag.from && i >= to) shift = drag.h;
      r.style.transform = shift ? 'translateY(' + shift + 'px)' : '';
    });
    // Near the top or bottom edge, scroll the list.
    const body = document.querySelector('#s-queue .body');
    const box = body.getBoundingClientRect();
    if (e.clientY < box.top + 40) body.scrollTop -= 12;
    else if (e.clientY > box.bottom - 40) body.scrollTop += 12;
  }

  function finish(dropped) {
    const { from, to, rows, moved, menu } = drag;
    rows.forEach((r) => { r.style.transform = ''; r.classList.remove('dragging'); });
    $('q-list').classList.remove('sorting');
    drag = null;
    if (dropped && moved && to !== from) {
      Android.move(posAt(from), posAt(to));
    } else {
      if (stale) Android.refreshQueue();
      // Held and let go without moving: the row's menu.
      if (dropped && !moved && menu) menu();
    }
  }

  // Moving happens only with shuffle off, where the list's order is the queue's own.
  const posAt = (i) => (shown.items[i] && shown.items[i].i !== undefined ? shown.items[i].i : i);

  function init() {
    $('q-clear').addEventListener('click', () => Android.clearQueue());
    // While a row is being moved the list mustn't scroll under the finger.
    document.addEventListener('touchmove', (e) => { if (drag) e.preventDefault(); }, { passive: false });
    document.addEventListener('screen', (e) => { if (e.detail === 'queue') scrollToNow(); });
  }

  R.queue = { init, progress };
})(window.R = window.R || {});
