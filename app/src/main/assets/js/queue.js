// The queue screen: what's playing and what's next, in play order (shuffled while shuffle is on).
// Tap to jump, drag the grip to reorder (shuffle off), ✕ to remove.
(function (R) {
  const { $, el, icon, iconButton, sheet, onHold } = R.ui;

  window.onQueue = function (items, current, shuffled) {
    if (drag) return; // a fresh list mid-drag would pull the row from under the finger; the drop asks again
    const list = $('q-list');
    list.textContent = '';
    items.forEach((it, i) => {
      // While shuffled the list is in play order; each item's own position, it.i, is what the player uses.
      const at = it.i === undefined ? i : it.i;
      const li = el('li', 'row' + (at === current ? ' current' : ''));
      const grip = el('span', 'grip');
      grip.setAttribute('aria-label', 'Drag to reorder');
      grip.appendChild(icon('grip'));
      grip.addEventListener('pointerdown', (e) => startDrag(e, li, i));
      grip.addEventListener('click', (e) => e.stopPropagation());
      // "Artist – Song"; an artist tag that only repeats the title is left out.
      const title = it.title || 'Track';
      const artist = it.artist && it.artist.toLowerCase() !== title.toLowerCase() ? it.artist : '';
      const name = el('span', 'name', (artist ? artist + ' – ' : '') + title);
      li.appendChild(name);
      if (it.dur > 0) li.appendChild(el('span', 'dur', R.format.time(it.dur)));
      // Reordering is by the queue's own order, so it's offered only with shuffle off.
      if (!shuffled) li.appendChild(grip);
      li.appendChild(iconButton('close', 'Remove', () => Android.removeAt(at)));
      li.addEventListener('click', () => Android.jump(at));
      onHold(li, () => sheet((artist ? artist + ' – ' : '') + title, [
        { label: 'Play now', icon: 'play', run: () => Android.jump(i) },
        { label: 'Remove from queue', icon: 'close', run: () => Android.removeAt(i) },
        { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: title }) },
        { label: 'Delete file', icon: 'trash', run: () => R.tags.remove({ id: it.id, name: title }) }
      ]));
      list.appendChild(li);
    });
    $('q-empty').hidden = items.length > 0;
    $('q-clear').hidden = items.length === 0;
  };

  // The row being dragged: where it started, its height, and where it would land.
  let drag = null;

  function startDrag(e, li, from) {
    e.preventDefault();
    const rows = Array.from($('q-list').children);
    drag = { li, from, to: from, startY: e.clientY, h: li.offsetHeight, rows, id: e.pointerId };
    li.classList.add('dragging');
    $('q-list').classList.add('sorting');
    e.target.setPointerCapture(e.pointerId);
    e.target.addEventListener('pointermove', moveDrag);
    e.target.addEventListener('pointerup', endDrag);
    e.target.addEventListener('pointercancel', endDrag);
  }

  function moveDrag(e) {
    if (!drag || e.pointerId !== drag.id) return;
    const dy = e.clientY - drag.startY;
    drag.li.style.transform = 'translateY(' + dy + 'px)';
    drag.to = Math.max(0, Math.min(drag.rows.length - 1, drag.from + Math.round(dy / drag.h)));
    // The rows between make room for it.
    drag.rows.forEach((r, i) => {
      if (r === drag.li) return;
      let shift = 0;
      if (drag.to > drag.from && i > drag.from && i <= drag.to) shift = -drag.h;
      if (drag.to < drag.from && i < drag.from && i >= drag.to) shift = drag.h;
      r.style.transform = shift ? 'translateY(' + shift + 'px)' : '';
    });
    // Near the top or bottom edge, scroll the list.
    const body = document.querySelector('#s-queue .body');
    const box = body.getBoundingClientRect();
    if (e.clientY < box.top + 40) body.scrollTop -= 12;
    else if (e.clientY > box.bottom - 40) body.scrollTop += 12;
  }

  function endDrag(e) {
    if (!drag) return;
    e.target.removeEventListener('pointermove', moveDrag);
    e.target.removeEventListener('pointerup', endDrag);
    e.target.removeEventListener('pointercancel', endDrag);
    const { from, to, rows } = drag;
    rows.forEach((r) => { r.style.transform = ''; r.classList.remove('dragging'); });
    $('q-list').classList.remove('sorting');
    drag = null;
    if (e.type === 'pointerup' && to !== from) Android.move(from, to);
    else Android.refreshQueue();
  }

  function init() {
    $('q-clear').addEventListener('click', () => Android.clearQueue());
  }

  R.queue = { init };
})(window.R = window.R || {});
