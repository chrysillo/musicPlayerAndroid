// Playlists: the list of them, then one open with Play all, Add to queue and its songs. Tap a song to
// play the playlist from it, ✕ to take it out, hold it for more. Songs and folders are added from
// their own menus elsewhere ("Add to playlist").
(function (R) {
  const { $, el, iconButton, sheet, onHold, art, confirm, ask, show } = R.ui;

  // The open playlist: { id, name }, or null for the list of them.
  let open = null;

  function list() {
    try { return JSON.parse(Android.playlists()); } catch (e) { return []; }
  }

  function render() {
    const rows = $('pl-list');
    rows.textContent = '';
    $('pl-new').hidden = !!open;
    $('pl-actions').hidden = true;
    if (!open) {
      $('pl-title').textContent = 'Playlists';
      const all = list();
      all.forEach((p) => rows.appendChild(playlistRow(p)));
      $('pl-empty').hidden = all.length > 0;
      return;
    }
    let p = {};
    try { p = JSON.parse(Android.playlist(open.id)); } catch (e) { /* shown empty */ }
    if (!p.name) { open = null; render(); return; }
    open.name = p.name;
    $('pl-title').textContent = p.name;
    open.device = !!p.device;
    p.songs.forEach((s) => rows.appendChild(songRow(s)));
    $('pl-actions').hidden = !p.songs.some((s) => s.id);
    $('pl-empty').hidden = true;
  }

  function playlistRow(p) {
    const li = el('li', 'row folder');
    li.appendChild(art(p.art || null, 'list'));
    li.appendChild(el('span', 'name', p.name));
    const items = [
      { label: 'Play', icon: 'play', run: () => Android.playPlaylist(p.id, 0) },
      { label: 'Add to queue', icon: 'addq', run: () => Android.enqueuePlaylist(p.id) }
    ];
    // Playlist files found on the phone are played as they are, not changed.
    if (!p.device) {
      items.push(
        { label: 'Rename', icon: 'edit', run: () => rename(p) },
        { label: 'Delete playlist', icon: 'close', danger: true, run: () => remove(p) }
      );
    }
    const menu = () => sheet(p.name, items);
    onHold(li, menu);
    li.addEventListener('click', () => { open = { id: p.id, name: p.name }; render(); body().scrollTop = 0; });
    return li;
  }

  // A song, laid out as in the queue: picture, title with the artist under it, length, grip and ✕.
  // Drag the grip to move it; hold it for its menu.
  function songRow(s) {
    const li = el('li', 'row q' + (s.bad || s.gone ? ' bad' : ''));
    li.appendChild(art(s.id || null, 'note'));
    const name = el('span', 'name', s.name);
    const sub = s.gone ? 'File not found' : (s.sub && s.sub.toLowerCase() !== s.name.toLowerCase() ? s.sub : '');
    if (sub) name.appendChild(el('small', null, sub));
    li.appendChild(name);
    li.appendChild(el('span', 'q-dur', s.dur > 0 ? R.format.time(s.dur) : ''));
    const id = open.id;
    const items = [];
    if (!open.device) {
      li.appendChild(sort.grip(li, s.i));
      const out = () => { Android.removeFromPlaylist(id, s.i); render(); };
      li.appendChild(iconButton('close', 'Remove ' + s.name + ' from playlist', out));
      items.push({ label: 'Remove from playlist', icon: 'close', run: out });
    }
    if (s.id) {
      items.unshift(
        { label: 'Play next', icon: 'playnext', run: () => Android.playNext(s.id) },
        { label: 'Add to queue', icon: 'addq', run: () => Android.enqueue(s.id) },
        { label: 'Add to playlist', icon: 'list', run: () => addTo(s.id, s.name) },
        { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: s.id, name: s.name }) },
        { label: 'Rename file', icon: 'edit', run: () => R.library.renameFile(s) },
        { label: 'File details', icon: 'info', run: () => R.library.fileDetails(s) }
      );
      li.addEventListener('click', () => Android.playPlaylist(id, s.i));
    }
    if (open.device) onHold(li, () => { if (items.length) sheet(s.name, items); });
    else sort.hold(li, s.i, () => sheet(s.name, items));
    return li;
  }

  const sort = R.sortable.make({
    list: () => $('pl-list'),
    body: () => body(),
    rows: '.q',
    moved: (from, to) => { if (open) { Android.movePlaylistItem(open.id, from, to); render(); } },
    idle: () => {}
  });

  function rename(p) {
    ask('Rename playlist', p.name, 'Rename', (name) => { Android.renamePlaylist(p.id, name); render(); });
  }

  function remove(p) {
    confirm('Delete ' + p.name + '?', 'The songs themselves stay on the phone.', 'Delete', () => {
      Android.deletePlaylist(p.id);
      if (open && open.id === p.id) open = null;
      render();
    });
  }

  // From any song or folder menu: pick a playlist for it, or make a new one with it in.
  function addTo(id, name) {
    const items = list().filter((p) => !p.device).map((p) => ({ label: p.name, icon: 'list', run: () => Android.addToPlaylist(p.id, id) }));
    items.push({ label: 'New playlist', icon: 'plus', run: () => create(id) });
    sheet('Add ' + name + ' to', items);
  }

  function create(addId) {
    ask('New playlist', '', 'Make', (name) => { Android.newPlaylist(name, addId || ''); render(); });
  }

  const body = () => document.querySelector('#s-playlists .body');

  // Back from an open playlist goes to the list of them.
  function back() {
    if (!open) return false;
    open = null;
    render();
    return true;
  }

  function init() {
    $('pl-new').addEventListener('click', () => create(''));
    $('pl-back').addEventListener('click', () => { if (!back()) show('library'); });
    $('pl-playall').addEventListener('click', () => { if (open) Android.playPlaylist(open.id, 0); });
    $('pl-addall').addEventListener('click', () => { if (open) Android.enqueuePlaylist(open.id); });
    document.addEventListener('screen', (e) => { if (e.detail === 'playlists') render(); });
  }

  R.playlists = { init, addTo, back, render };
})(window.R = window.R || {});
