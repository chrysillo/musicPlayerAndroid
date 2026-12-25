// The queue screen, in play order (shuffled while shuffle is on): what's played, dimmed; what's playing,
// a row like the others in its own colours, its artwork darkened under pause (or play), and tapping it
// pauses or plays, never restarts (progress is on the playing bar); then what's next. Tap another row to
// play it, ✕ to remove it, hold it for its menu, drag its grip to move it (shuffle off).
(function (R) {
  const { $, el, icon, iconButton, sheet, art } = R.ui;

  // Whether playback is wanted: the playing row shows pause, otherwise play.
  let wants = false;
  function playing(on) {
    wants = !!on;
    const li = document.querySelector('#q-list .now');
    if (!li || !li.querySelector('.mark use')) return;
    li.querySelector('.mark use').setAttribute('href', wants ? '#i-pause' : '#i-play');
    li.setAttribute('aria-label', (wants ? 'Pause ' : 'Play ') + li.dataset.title);
  }

  // The last list, for the time to go and the search; rest is how long everything after the playing song lasts.
  let shown = { items: [], nowAt: -1, shuffled: false, rest: 0 };
  // Its rows, and whether they're the list's own: with the queue closed, they wait until it's opened.
  let rows = [];
  let drawn = true;
  const isOpen = () => R.ui.screen() === 'queue';
  const scroller = () => document.querySelector('#s-queue .body');

  const titleOf = (it) => it.title || 'Track';
  const artistOf = (it) => {
    const t = titleOf(it);
    return it.artist && it.artist.toLowerCase() !== t.toLowerCase() ? it.artist : '';
  };
  // While shuffled the list is in play order; each item's own position, it.i, is what the player uses.
  const posOf = (it, i) => (it.i === undefined ? i : it.i);

  // From native: the queue changed.
  window.onQueue = function (items, current, shuffled) {
    if (sort.busy()) { stale = true; return; } // a fresh list mid-hold would pull the row from under the finger
    stale = false;
    shown = { items, nowAt: -1, shuffled, rest: 0 };
    drawn = false;
    moveTo(current);
    if (isOpen()) draw();
  };

  // From native: the same queue, on another song. Only the rows from the one to the other look different.
  window.onQueueAt = function (current) {
    if (sort.busy()) { stale = true; return; }
    const was = shown.nowAt;
    moveTo(current);
    const now = shown.nowAt;
    if (!drawn || now === was) return;
    for (let i = Math.max(0, Math.min(was, now)); i <= Math.max(was, now); i++) {
      const li = shell(i);
      rows[i].replaceWith(li);
      rows[i] = li;
    }
    if (isOpen()) { if (query) filter(); else fillVisible(); }
  };

  // Everything but the rows follows the playing song, whether or not the queue is open.
  function moveTo(current) {
    const { items } = shown;
    const nowAt = items.findIndex((it, i) => posOf(it, i) === current);
    shown.nowAt = nowAt;
    shown.rest = 0;
    for (let i = nowAt + 1; i < items.length; i++) shown.rest += items[i].dur > 0 ? items[i].dur : 0;
    $('q-empty').hidden = items.length > 0;
    $('q-more').hidden = items.length === 0;
    $('q-sub').hidden = items.length === 0;
    $('q-search').hidden = items.length === 0;
    $('q-clear').hidden = items.length === 0;
    if (R.player) R.player.upNext(nowAt >= 0 && nowAt < items.length - 1 ? items[nowAt + 1] : null);
    progress(lastPos, lastDur);
  }

  function draw() {
    const list = $('q-list');
    const first = rows.length === 0;
    drawn = true;
    list.textContent = '';
    list.classList.toggle('filtering', !!query);
    rows = shown.items.map((_, i) => shell(i));
    rows.forEach((li) => list.appendChild(li));
    filter();
    if (first) scrollToNow();
  }

  // Pictures changed: the rows are made again, now or when the queue is next opened.
  function refresh() {
    drawn = false;
    if (isOpen()) draw();
  }

  // An empty row, as tall as a full one: a long queue only gets the contents of the rows near the screen.
  function shell(i) {
    const { nowAt } = shown;
    const li = el('li', 'row q' + (i === nowAt ? ' now' : nowAt >= 0 && i < nowAt ? ' played' : ''));
    li.dataset.pos = String(i);
    return li;
  }

  // Fills in the rows on screen, and a screenful and a half above and below, before they scroll into view.
  function fillVisible() {
    const body = scroller();
    const list = query ? rows.filter((li) => !li.hidden) : rows;
    const spare = body.clientHeight * 1.5;
    const top = body.scrollTop + body.offsetTop - spare;
    const bottom = body.scrollTop + body.offsetTop + body.clientHeight + spare;
    let from = 0;
    for (let to = list.length; from < to;) {
      const mid = (from + to) >> 1;
      if (list[mid].offsetTop + list[mid].offsetHeight < top) from = mid + 1; else to = mid;
    }
    // Measured first and filled after, so the page is laid out once.
    let end = from;
    while (end < list.length && !(list[end].offsetTop > bottom)) end++;
    for (let i = from; i < end; i++) fill(list[i]);
  }

  function fill(li) {
    if (li.dataset.full) return;
    li.dataset.full = '1';
    const i = Number(li.dataset.pos);
    const it = shown.items[i];
    const { shuffled } = shown;
    const at = posOf(it, i);
    const title = titleOf(it);
    const artist = artistOf(it);
    const pic = art(it.id, 'note');
    li.appendChild(pic);
    const name = el('span', 'name', title);
    if (li.classList.contains('played')) {
      if (artist) name.appendChild(el('span', 'muted', ' · ' + artist));
      li.appendChild(name);
    } else {
      if (li.classList.contains('now')) {
        // Its artwork with pause or play over it: the whole row is the button.
        const mark = icon(wants ? 'pause' : 'play');
        mark.classList.add('mark');
        pic.appendChild(mark);
        li.dataset.title = title;
        li.setAttribute('aria-label', (wants ? 'Pause ' : 'Play ') + title);
      }
      if (artist) name.appendChild(el('small', null, artist));
      li.appendChild(name);
      li.appendChild(el('span', 'q-dur', it.dur > 0 ? R.format.time(it.dur) : ''));
    }
    // Every row keeps its grip (shuffle off) and its ✕.
    if (!shuffled) li.appendChild(grip(li, i));
    li.appendChild(iconButton('close', 'Remove ' + title, () => Android.removeAt(at)));
    // The playing row pauses or plays; any other plays from there.
    li.addEventListener('click', () => {
      if (i === shown.nowAt) Android.toggle(); else Android.jump(at);
      closeSearch();
    });
    hold(li, i, () => sheet(artist ? artist + ' – ' + title : title, [
      { label: 'Play now', icon: 'play', run: () => Android.jump(at) },
      { label: 'Remove from queue', icon: 'close', run: () => Android.removeAt(at) },
      { label: 'Add to playlist', icon: 'list', run: () => R.playlists.addTo(it.id, title) },
      { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: title }) },
      { label: 'Rename file', icon: 'edit', run: () => R.library.renameFile({ id: it.id, name: title }) },
      { label: 'File details', icon: 'info', run: () => R.library.fileDetails({ id: it.id, name: title }) },
      { label: 'Delete file', icon: 'close', danger: true, run: () => R.tags.remove({ id: it.id, name: title }) }
    ]));
  }

  // From the player, every tick: the time to go.
  let lastPos = 0;
  let lastDur = 0;
  function progress(pos, dur) {
    lastPos = pos;
    lastDur = dur;
    const { items, nowAt, rest } = shown;
    const mins = Math.round((rest + (nowAt >= 0 ? Math.max(0, dur - pos) : 0)) / 60000);
    $('q-sub').textContent = [items.length + (items.length === 1 ? ' track' : ' tracks'), mins + ' min'].join(' · ');
  }

  // Opening the queue shows what's playing near the top, with the last played track above it.
  function scrollToNow() {
    const card = document.querySelector('#q-list .now');
    const body = scroller();
    if (card) body.scrollTop = Math.max(0, card.offsetTop - body.offsetTop - 60);
    fillVisible();
  }

  // ---- Holding a row for its menu; its grip moves it (shuffle off) ----

  let stale = false;   // a list came while holding; ask again after
  const sort = R.sortable.make({
    list: () => $('q-list'),
    body: scroller,
    rows: '.q',
    moved: (from, to) => Android.move(posAt(from), posAt(to)),
    idle: () => { if (stale) Android.refreshQueue(); }
  });
  const hold = sort.hold;
  const grip = sort.grip;

  // Moving happens only with shuffle off, where the list's order is the queue's own.
  const posAt = (i) => (shown.items[i] && shown.items[i].i !== undefined ? shown.items[i].i : i);

  // ---- Undo ----

  // From native, after a change it can take back: a tap replaced the queue ("replace", n songs before),
  // songs were added ("add", "next"), or it was cleared ("clear"). Adding gets a snackbar with Undo; a
  // replaced or cleared queue gets no snackbar, only a line at the top of the queue for a few seconds.
  let prevTimer = 0;
  window.onUndoable = function (kind, n) {
    hidePrevious();
    if (kind !== 'replace' && kind !== 'clear') return;   // their snackbar comes with the count, below
    $('q-prev-text').textContent = n + (n === 1 ? ' track ' : ' tracks ') + (kind === 'clear' ? 'cleared' : 'replaced');
    const box = $('q-prev');
    box.classList.remove('out');
    box.hidden = false;
    prevTimer = setTimeout(() => {
      box.classList.add('out');
      prevTimer = setTimeout(hidePrevious, 250);
    }, 8000);
  };

  // From native, once the queue shows how many songs a change added.
  window.onSongsAdded = function (kind, n) {
    const songs = n + (n === 1 ? ' song' : ' songs');
    if (kind === 'replace') { R.ui.snack(songs + ' added to new queue'); return; }
    const text = kind === 'next' ? songs + ' playing next' : songs + ' added to the queue';
    R.ui.snack(text, { label: 'Undo', run: () => { hidePrevious(); Android.undo(); } });
  };

  function hidePrevious() {
    clearTimeout(prevTimer);
    $('q-prev').classList.remove('out');
    $('q-prev').hidden = true;
  }

  // ---- Search: within the queue, by title, artist, album, genre and file name ----

  let query = '';
  let searching = false;

  // The file name from a track id: the last part of its document path.
  const fileOf = (id) => {
    let s = id || '';
    try { s = decodeURIComponent(s); } catch (e) { /* keep it as it came */ }
    return s.slice(s.lastIndexOf('/') + 1);
  };
  const haystack = (it) => [it.title, it.artist, it.albumArtist, it.album, it.genre, fileOf(it.id)]
    .filter(Boolean).join('\n').toLowerCase();

  function filter() {
    if (!drawn) return;   // done when the rows are
    const words = query.toLowerCase().split(/\s+/).filter(Boolean);
    let hits = 0;
    shown.items.forEach((it, i) => {
      const text = words.length ? haystack(it) : '';
      const ok = words.every((w) => text.includes(w));
      if (rows[i]) rows[i].hidden = !ok;
      if (ok) hits++;
    });
    $('q-noresults').hidden = !words.length || hits > 0;
    fillVisible();
  }

  function openSearch() {
    searching = true;
    $('q-searchbar').hidden = false;
    $('q-bar').hidden = true;
    $('q-q').value = '';
    $('q-q').focus();
  }

  function closeSearch() {
    if (!searching) return false;
    searching = false;
    query = '';
    $('q-q').blur();
    $('q-searchbar').hidden = true;
    $('q-bar').hidden = false;
    $('q-list').classList.remove('filtering');
    filter();
    return true;
  }

  function init() {
    $('q-search').addEventListener('click', openSearch);
    $('q-search-close').addEventListener('click', closeSearch);
    $('q-q').addEventListener('input', () => {
      query = $('q-q').value.trim();
      $('q-list').classList.toggle('filtering', !!query);
      filter();
    });
    $('q-more').addEventListener('click', () => R.ui.sheet(null, [
      { label: 'Save as playlist', icon: 'list', run: () => R.ui.ask('Save as playlist', '', 'Save', (name) => Android.saveQueue(name)) }
    ]));
    $('q-clear').addEventListener('click', () => Android.clearQueue());
    $('q-prev-restore').addEventListener('click', () => { hidePrevious(); Android.undo(); });
    $('q-prev-close').addEventListener('click', () => { hidePrevious(); Android.forgetUndo(); });
    scroller().addEventListener('scroll', fillVisible, { passive: true });
    window.addEventListener('resize', () => { if (isOpen()) fillVisible(); });
    let last = 'library';
    document.addEventListener('screen', (e) => {
      if (e.detail === 'queue') {
        if (last !== 'queue' && last !== 'tags') from = last === 'playing' ? 'playing' : 'library';
        if (!drawn) draw();
        scrollToNow();
      }
      last = e.detail;
    });
    swipeDown();
  }

  // Slide the queue down to close it, from the header or the empty space under the list.
  // Rows, buttons and the search field keep their own gestures, and a scrolled list scrolls.
  let from = 'library';
  function swipeDown() {
    const scr = $('s-queue');
    const body = scr.querySelector('.body');
    let start = null;
    let pulling = false;
    scr.addEventListener('touchstart', (e) => {
      start = null;
      if (e.touches.length !== 1) return;
      const t = e.target;
      if (t.closest('button, input, li, .q-prev, #q-searchbar')) return;
      if (!t.closest('#q-bar') && body.scrollTop > 0) return;
      start = { x: e.touches[0].clientX, y: e.touches[0].clientY };
      pulling = false;
      scr.style.transition = 'none';
    }, { passive: true });
    scr.addEventListener('touchmove', (e) => {
      if (!start) return;
      const dx = e.touches[0].clientX - start.x;
      const dy = e.touches[0].clientY - start.y;
      if (!pulling) {
        if (Math.abs(dy) < 8 && Math.abs(dx) < 8) return;
        if (dy <= 0 || Math.abs(dx) > dy) { start = null; return; }
        pulling = true;
      }
      e.preventDefault();
      scr.style.transform = 'translateY(' + Math.max(0, dy) + 'px)';
    }, { passive: false });
    const end = (e) => {
      if (!start) return;
      const dy = (e.changedTouches[0] ? e.changedTouches[0].clientY : start.y) - start.y;
      const done = pulling && e.type === 'touchend' && dy > 120;
      start = null;
      pulling = false;
      scr.style.transition = 'transform 180ms ease';
      if (done) {
        scr.style.transform = 'translateY(100%)';
        setTimeout(() => { R.ui.show(from); scr.style.transition = 'none'; scr.style.transform = ''; }, 180);
      } else {
        scr.style.transform = '';
      }
    };
    scr.addEventListener('touchend', end);
    scr.addEventListener('touchcancel', end);
  }

  R.queue = { init, progress, playing, refresh, closeSearch, from: () => from };
})(window.R = window.R || {});
