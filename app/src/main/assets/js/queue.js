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
    if (!li) return;
    li.querySelector('.mark use').setAttribute('href', wants ? '#i-pause' : '#i-play');
    li.setAttribute('aria-label', (wants ? 'Pause ' : 'Play ') + li.dataset.title);
  }

  // The last list, for the time to go and the search.
  let shown = { items: [], nowAt: -1, shuffled: false };

  const titleOf = (it) => it.title || 'Track';
  const artistOf = (it) => {
    const t = titleOf(it);
    return it.artist && it.artist.toLowerCase() !== t.toLowerCase() ? it.artist : '';
  };

  window.onQueue = function (items, current, shuffled) {
    if (sort.busy()) { stale = true; return; } // a fresh list mid-hold would pull the row from under the finger
    stale = false;
    const list = $('q-list');
    const first = list.children.length === 0;
    list.textContent = '';
    // While shuffled the list is in play order; each item's own position, it.i, is what the player uses.
    const posOf = (it, i) => (it.i === undefined ? i : it.i);
    const nowAt = items.findIndex((it, i) => posOf(it, i) === current);
    shown = { items, nowAt, shuffled };
    list.classList.toggle('filtering', !!query);
    items.forEach((it, i) => {
      const at = posOf(it, i);
      const title = titleOf(it);
      const artist = artistOf(it);
      let li;
      if (i === nowAt) {
        li = el('li', 'row now');
        // Its artwork with pause or play over it: the whole row is the button.
        const pic = art(it.id, 'note');
        const mark = icon(wants ? 'pause' : 'play');
        mark.classList.add('mark');
        pic.appendChild(mark);
        li.appendChild(pic);
        li.dataset.title = title;
        li.setAttribute('aria-label', (wants ? 'Pause ' : 'Play ') + title);
        const name = el('span', 'name', title);
        if (artist) name.appendChild(el('small', null, artist));
        li.appendChild(name);
        li.appendChild(el('span', 'q-dur', it.dur > 0 ? R.format.time(it.dur) : ''));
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
        if (artist) name.appendChild(el('small', null, artist));
        li.appendChild(name);
        li.appendChild(el('span', 'q-dur', it.dur > 0 ? R.format.time(it.dur) : ''));
      }
      // Every row keeps its grip (shuffle off) and its ✕.
      if (!shuffled) li.appendChild(grip(li, i));
      li.appendChild(iconButton('close', 'Remove ' + title, () => Android.removeAt(at)));
      list.appendChild(li);
      li.classList.add('q');
      li.dataset.pos = String(i);
      // The playing row pauses or plays; any other plays from there.
      li.addEventListener('click', () => {
        if (i === nowAt) Android.toggle(); else Android.jump(at);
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
    });
    $('q-empty').hidden = items.length > 0;
    $('q-more').hidden = items.length === 0;
    $('q-sub').hidden = items.length === 0;
    $('q-search').hidden = items.length === 0;
    $('q-clear').hidden = items.length === 0;
    filter();
    if (R.player) R.player.upNext(nowAt >= 0 && nowAt < items.length - 1 ? items[nowAt + 1] : null);
    progress(lastPos, lastDur);
    if (first) scrollToNow();
  };

  // From the player, every tick: the time to go.
  let lastPos = 0;
  let lastDur = 0;
  function progress(pos, dur) {
    lastPos = pos;
    lastDur = dur;
    const { items, nowAt } = shown;
    let left = nowAt >= 0 ? Math.max(0, dur - pos) : 0;
    for (let i = Math.max(nowAt + 1, 0); i < items.length; i++) left += items[i].dur > 0 ? items[i].dur : 0;
    const mins = Math.round(left / 60000);
    $('q-sub').textContent = [items.length + (items.length === 1 ? ' track' : ' tracks'), mins + ' min'].join(' · ');
  }

  // Opening the queue shows what's playing near the top, with the last played track above it.
  function scrollToNow() {
    const card = document.querySelector('#q-list .now');
    const body = document.querySelector('#s-queue .body');
    if (card) body.scrollTop = Math.max(0, card.offsetTop - body.offsetTop - 60);
  }

  // ---- Holding a row for its menu; its grip moves it (shuffle off) ----

  let stale = false;   // a list came while holding; ask again after
  const sort = R.sortable.make({
    list: () => $('q-list'),
    body: () => document.querySelector('#s-queue .body'),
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
    const words = query.toLowerCase().split(/\s+/).filter(Boolean);
    const rows = $('q-list').children;
    let hits = 0;
    shown.items.forEach((it, i) => {
      const text = words.length ? haystack(it) : '';
      const ok = words.every((w) => text.includes(w));
      if (rows[i]) rows[i].hidden = !ok;
      if (ok) hits++;
    });
    $('q-noresults').hidden = !words.length || hits > 0;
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
    let last = 'library';
    document.addEventListener('screen', (e) => {
      if (e.detail === 'queue') {
        if (last !== 'queue' && last !== 'tags') from = last === 'playing' ? 'playing' : 'library';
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

  R.queue = { init, progress, playing, closeSearch, from: () => from };
})(window.R = window.R || {});
