// The queue screen, in play order (shuffled while shuffle is on): what's played, dimmed; what's playing,
// a row like the others with a play symbol for its picture and its own colours (progress is on the
// playing bar); then what's next. Tap a row to play it, ✕ to remove it, hold it and drag
// to move it (shuffle off); holding without moving, or any hold with shuffle on, opens its menu.
(function (R) {
  const { $, el, icon, iconButton, sheet, art } = R.ui;

  // Whether playback is wanted: the playing row shows pause, otherwise play.
  let wants = false;
  function playing(on) {
    wants = !!on;
    const b = document.querySelector('#q-list .now .q-toggle');
    if (!b) return;
    b.querySelector('use').setAttribute('href', wants ? '#i-pause' : '#i-play');
    b.setAttribute('aria-label', wants ? 'Pause' : 'Play');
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
        // A plain play or pause button where the artwork goes, as on the playing bar.
        const toggle = iconButton(wants ? 'pause' : 'play', wants ? 'Pause' : 'Play', () => Android.toggle());
        toggle.classList.add('q-toggle');
        li.appendChild(toggle);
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
      li.addEventListener('click', () => Android.jump(at));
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

  function init() {
    $('q-clear').addEventListener('click', () => Android.clearQueue());
    document.addEventListener('screen', (e) => { if (e.detail === 'queue') scrollToNow(); });
  }

  R.queue = { init, progress, playing };
})(window.R = window.R || {});
