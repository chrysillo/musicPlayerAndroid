// The music library by folder: the chosen music folder's contents at the top, then deeper as the user goes in.
(function (R) {
  const { $, el, icon, iconButton, sheet, onHold, art } = R.ui;
  const ROOT = 'root';
  // The open folders, top first: { id, name, scroll }.
  let path = [{ id: ROOT, name: 'Music', scroll: 0 }];
  // The chosen music folders; with none, the first screen only offers to choose one.
  let folders = [];

  const here = () => path[path.length - 1];
  const body = () => document.querySelector('#s-library .body');

  // Each open folder remembers how far down it was scrolled, for when Back returns to it.
  function open(id, name) {
    here().scroll = body().scrollTop;
    path.push({ id, name, scroll: 0 });
    load();
  }

  function up() {
    if (path.length <= 1) return false;
    path.pop();
    load();
    return true;
  }

  // Jumps straight back to an open folder further up, as from its crumb.
  function upTo(i) {
    if (i < 0 || i >= path.length - 1) return;
    path.length = i + 1;
    load();
  }

  function load() {
    const h = here();
    const top = path.length <= 1;
    if (top) {
      try { folders = JSON.parse(Android.folders()); } catch (e) { folders = []; }
      h.name = folders.length === 1 ? folders[0].name : 'Music';
    }
    $('lib-title').textContent = h.name;
    $('lib-back').hidden = top;
    // Up, beside Play all and Add to queue, is within thumb reach; its label names the folder above.
    $('lib-up').hidden = top;
    if (!top) $('lib-up').setAttribute('aria-label', 'Up to ' + path[path.length - 2].name);
    $('lib-search').hidden = folders.length === 0;
    $('lib-playlists').hidden = folders.length === 0;
    crumbs();
    // The open folder can be played or queued whole; at the top only when it's the one music folder.
    playable = top ? (folders.length === 1 ? folders[0].id : null) : h.id;
    $('lib-actions').hidden = true;
    Android.browse(h.id);
  }

  // The folder id that Play all and Add to queue act on, if any.
  let playable = null;

  // Where the open folder is: the folders above it, then its own name.
  function crumbs() {
    const nav = $('lib-crumbs');
    nav.textContent = '';
    nav.hidden = path.length <= 1 || searching;
    if (nav.hidden) return;
    nav.appendChild(icon('folder'));
    path.forEach((p, i) => {
      if (i > 0) nav.appendChild(el('span', 'sep', '›'));
      if (i === path.length - 1) { nav.appendChild(el('span', 'here', p.name)); return; }
      const b = el('button', 'crumb', p.name);
      b.type = 'button';
      b.addEventListener('click', () => upTo(i));
      nav.appendChild(b);
    });
  }

  // From native: a folder's contents. Answers for a folder no longer open are ignored.
  window.onBrowse = function (id, items, ok, isRoot) {
    if (id !== here().id || searching) return;
    const access = Android.access();
    const blocked = isRoot && access !== 'granted';
    const unchosen = isRoot && !blocked && folders.length === 0;
    if (unchosen) items = [];
    const list = $('lib-list');
    list.textContent = '';
    const dirs = items.filter((it) => it.folder);
    const tracks = items.filter((it) => !it.folder);
    dirs.forEach((it) => list.appendChild(folderRow(it)));
    tracks.forEach((it) => list.appendChild(trackRow(it)));
    // Play all and Add to queue need something to play; Up is there in any folder below the top.
    const canPlay = !!playable && items.length > 0;
    $('lib-playall').hidden = !canPlay;
    $('lib-addall').hidden = !canPlay;
    $('lib-actions').hidden = !canPlay && path.length <= 1;
    body().scrollTop = here().scroll || 0;
    $('lib-empty').hidden = items.length > 0;
    $('lib-allow').hidden = !blocked;
    $('lib-choose').hidden = !unchosen;
    $('lib-empty-text').textContent = blocked
      ? 'Music Player needs access to your music to show it.' + (access === 'settings' ? ' Turn on "Music and audio" in its settings.' : '')
      : unchosen ? 'Choose the folder your music is in.'
      : isRoot ? 'No MP3, FLAC or M4A files found in your music folder.' : 'No music here.';
    $('lib-allow').textContent = access === 'settings' ? 'Open settings' : 'Allow access to music';
  };

  // From native: access or the music folders changed, or a refresh was asked for.
  // ---- Searching for folders ----

  let searching = false;
  let timer = 0;

  function openSearch() {
    searching = true;
    $('lib-searchbar').hidden = false;
    $('lib-bar').hidden = true;
    $('lib-crumbs').hidden = true;
    $('lib-actions').hidden = true;
    $('lib-list').hidden = true;
    $('lib-empty').hidden = true;
    $('lib-q').value = '';
    showResults([]);
    $('lib-q').focus();
  }

  function closeSearch() {
    if (!searching) return false;
    searching = false;
    $('lib-q').blur();
    $('lib-searchbar').hidden = true;
    $('lib-bar').hidden = false;
    $('lib-results').hidden = true;
    $('lib-noresults').hidden = true;
    $('lib-list').hidden = false;
    load();
    return true;
  }

  function showResults(items, songs) {
    songs = songs || [];
    const list = $('lib-results');
    list.textContent = '';
    // The same rows as browsing, folders then songs, with no headings between them.
    items.forEach((it) => list.appendChild(folderRow(it, () => {
      // Opens it as if browsed to, so Back walks up through its parent folders.
      path = [path[0]].concat(it.chain.map((c) => ({ id: c.id, name: c.name, scroll: 0 })));
      closeSearch();
    })));
    // A song plays its own folder from there, like tapping it while browsing.
    songs.forEach((it) => list.appendChild(trackRow(it, it.folder)));
    list.hidden = false;
    $('lib-noresults').hidden = items.length + songs.length > 0 || !$('lib-q').value.trim();
    body().scrollTop = 0;
  }

  // From native: a song went to the trash. The open folder, or the search, is shown again without it.
  window.onDeleted = function () {
    if (searching) { const q = $('lib-q').value.trim(); if (q) Android.search(q); } else load();
  };

  window.onSearch = function (query, items, songs) {
    if (searching && query === $('lib-q').value.trim().slice(0, 200)) showResults(items, songs);
  };

  window.onFolders = function () {
    if (R.settings) R.settings.render();
    path = [path[0]];
    path[0].scroll = 0;
    load();
  };

  // A folder: its artwork, its name and an add-to-queue button; tapping goes in. Hold it for more.
  // No labels, badges or counts saying it's a folder. onOpen: what tapping does (browsing by default).
  function folderRow(it, onOpen) {
    const li = el('li', 'row folder');
    li.appendChild(art(it.id, 'folder'));
    const name = el('span', 'name', it.name);
    if (it.where) name.appendChild(el('small', 'where', it.where));
    li.appendChild(name);
    const menu = () => sheet(it.name, [
      { label: 'Play all in this folder', icon: 'play', run: () => Android.play(it.id) },
      { label: 'Play next', icon: 'playnext', run: () => Android.playNext(it.id) },
      { label: 'Add to queue', icon: 'addq', run: () => Android.enqueue(it.id) },
      { label: 'Add to playlist', icon: 'list', run: () => R.playlists.addTo(it.id, it.name) },
      { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) }
    ]);
    // Adds the whole folder to the queue in one tap, as Android Auto offers beside each folder.
    li.appendChild(iconButton('addq', 'Add ' + it.name + ' to queue', () => Android.enqueue(it.id)));
    onHold(li, menu);
    li.addEventListener('click', onOpen || (() => open(it.id, it.name)));
    return li;
  }

  // folderId: the folder it plays from when tapped (the open one, unless it's a search result).
  function trackRow(it, folderId) {
    const li = el('li', 'row track' + (it.bad ? ' bad' : ''));
    li.appendChild(art(it.id, 'note'));
    const name = el('span', 'name', it.name);
    const sub = [it.sub && it.sub.toLowerCase() !== it.name.toLowerCase() ? it.sub : '', it.where || ''].filter(Boolean).join(' · ');
    if (sub) name.appendChild(el('small', null, sub));
    li.appendChild(name);
    const menu = () => sheet(it.name, [
      { label: 'Play next', icon: 'playnext', run: () => Android.playNext(it.id) },
      { label: 'Add to queue', icon: 'addq', run: () => Android.enqueue(it.id) },
      { label: 'Add to playlist', icon: 'list', run: () => R.playlists.addTo(it.id, it.name) },
      { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) },
      { label: 'Delete file', icon: 'trash', danger: true, run: () => R.tags.remove({ id: it.id, name: it.name }) }
    ]);
    li.appendChild(iconButton('addq', 'Add ' + it.name + ' to queue', () => Android.enqueue(it.id)));
    onHold(li, menu);
    // Tapping a track plays its folder from there, like an album.
    li.addEventListener('click', () => Android.playFrom(folderId || here().id, it.id));
    return li;
  }

  function init() {
    $('lib-search').addEventListener('click', openSearch);
    $('lib-search-close').addEventListener('click', closeSearch);
    $('lib-q').addEventListener('input', () => {
      clearTimeout(timer);
      const q = $('lib-q').value.trim();
      if (!q) { showResults([]); return; }
      timer = setTimeout(() => Android.search(q), 150);
    });
    $('lib-back').addEventListener('click', up);
    $('lib-up').addEventListener('click', up);
    $('lib-allow').addEventListener('click', () => Android.requestAccess());
    $('lib-choose').addEventListener('click', () => R.settings.openChooser('library'));
    $('lib-playall').addEventListener('click', () => { if (playable) Android.play(playable); });
    $('lib-addall').addEventListener('click', () => { if (playable) Android.enqueue(playable); });
    load();
  }

  R.library = { init, up, closeSearch };
})(window.R = window.R || {});
