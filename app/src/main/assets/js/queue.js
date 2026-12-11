// The queue screen, in play order (shuffled while shuffle is on): what's played, dimmed; what's playing,
// a row like the others in its own colours, its artwork darkened under pause (or play), and tapping it
// pauses or plays, never restarts (progress is on the playing bar); then what's next. Tap another row to
// play it, ✕ to remove it, hold it and drag to move it (shuffle off); holding without moving, or any hold
// with shuffle on, opens its menu.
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

  // The last list, for the time left.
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
      li.addEventListener('click', () => (i === nowAt ? Android.toggle() : Android.jump(at)));
      hold(li, i, () => sheet(artist ? artist + ' – ' + title : title, [
        { label: 'Play now', icon: 'play', run: () => Android.jump(at) },
        { label: 'Remove from queue', icon: 'close', run: () => Android.removeAt(at) },
        { label: 'Add to playlist', icon: 'list', run: () => R.playlists.addTo(it.id, title) },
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

  // From the player, every tick: the time left.
  let lastPos = 0;
  let lastDur = 0;
  function progress(pos, dur) {
    lastPos = pos;
    lastDur = dur;
    const { items, nowAt } = shown;
    let left = nowAt >= 0 ? Math.max(0, dur - pos) : 0;
    for (let i = Math.max(nowAt + 1, 0); i < items.length; i++) left += items[i].dur > 0 ? items[i].dur : 0;
    const mins = Math.round(left / 60000);
    $('q-sub').textContent = [items.length + (items.length === 1 ? ' track' : ' tracks'), mins + ' min left'].join(' · ');
  }

  // Opening the queue shows what's playing near the top, with the last played track above it.
  function scrollToNow() {
    const card = document.querySelector('#q-list .now');
    const body = document.querySelector('#s-queue .body');
    if (card) body.scrollTop = Math.max(0, card.offsetTop - body.offsetTop - 60);
  }

  // ---- Holding a row: to move it (shuffle off) or for its menu ----

  let stale = false;   // a list came while holding; ask again after
  const sort = R.sortable.make({
    list: () => $('q-list'),
    body: () => document.querySelector('#s-queue .body'),
    rows: '.q',
    locked: () => shown.shuffled,
    moved: (from, to) => Android.move(posAt(from), posAt(to)),
    idle: () => { if (stale) Android.refreshQueue(); }
  });
  const hold = sort.hold;
  const grip = sort.grip;

  // Moving happens only with shuffle off, where the list's order is the queue's own.
  const posAt = (i) => (shown.items[i] && shown.items[i].i !== undefined ? shown.items[i].i : i);

  // ---- Undo ----

  // From native, after a change it can take back: a tap replaced the queue ("replace", n songs before),
  // songs were added ("add", "next"), or it was cleared ("clear"). The snackbar offers Undo; a replaced
  // queue also gets a line at the top of the queue for a minute.
  const UNDO_TEXT = { replace: 'Queue replaced', add: 'Added to queue', next: 'Playing next', clear: 'Queue cleared' };
  let prevTimer = 0;
  window.onUndoable = function (kind, n) {
    hidePrevious();
    R.ui.snack(UNDO_TEXT[kind] || 'Queue changed', { label: 'Undo', run: () => { hidePrevious(); Android.undo(); } });
    if (kind !== 'replace') return;
    $('q-prev-text').textContent = 'Previous queue · ' + n + (n === 1 ? ' song' : ' songs');
    $('q-prev').hidden = false;
    prevTimer = setTimeout(hidePrevious, 60000);
  };

  function hidePrevious() {
    clearTimeout(prevTimer);
    $('q-prev').hidden = true;
  }

  function init() {
    $('q-clear').addEventListener('click', () => Android.clearQueue());
    $('q-prev-restore').addEventListener('click', () => { hidePrevious(); Android.undo(); });
    $('q-prev-close').addEventListener('click', () => { hidePrevious(); Android.forgetUndo(); });
    document.addEventListener('screen', (e) => { if (e.detail === 'queue') scrollToNow(); });
  }

  R.queue = { init, progress, playing };
})(window.R = window.R || {});
