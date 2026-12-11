// Reordering a list by dragging, shared by the queue and playlists: hold a row (or press its grip
// straight away) and drag it; holding without moving opens the row's menu instead. opts:
//   list()   the <ul>;  body()  the element that scrolls;  rows  selector for the movable rows
//   locked() true while rows can't move (a hold then just opens the menu)
//   moved(from, to)  a row was dropped elsewhere (list positions);  idle()  a hold ended without a move
(function (R) {
  const { el, icon } = R.ui;

  function make(opts) {
    let drag = null;     // the row being moved: { li, from, to, startY, mids, h, rows, moved, menu }
    let pending = null;  // a row being held, not yet long enough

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
          if (opts.locked()) { pending = null; menu(); return; }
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
        else opts.idle();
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
      const rows = Array.from(opts.list().querySelectorAll(opts.rows));
      const mids = rows.map((r) => r.offsetTop + r.offsetHeight / 2);
      drag = { li, from, to: from, startY: start.y, mids, h: li.offsetHeight, rows, moved: false, menu };
      li.classList.add('dragging');
      opts.list().classList.add('sorting');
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
      const body = opts.body();
      const box = body.getBoundingClientRect();
      if (e.clientY < box.top + 40) body.scrollTop -= 12;
      else if (e.clientY > box.bottom - 40) body.scrollTop += 12;
    }

    function finish(dropped) {
      const { from, to, rows, moved, menu } = drag;
      rows.forEach((r) => { r.style.transform = ''; r.classList.remove('dragging'); });
      opts.list().classList.remove('sorting');
      drag = null;
      if (dropped && moved && to !== from) {
        opts.moved(from, to);
      } else {
        opts.idle();
        // Held and let go without moving: the row's menu.
        if (dropped && !moved && menu) menu();
      }
    }

    // While a row is being moved the list mustn't scroll under the finger.
    document.addEventListener('touchmove', (e) => { if (drag) e.preventDefault(); }, { passive: false });

    return { hold, grip, busy: () => !!(drag || pending) };
  }

  R.sortable = { make };
})(window.R = window.R || {});
