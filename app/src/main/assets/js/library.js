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

  function load() {
    const h = here();
    const top = path.length <= 1;
    if (top) {
      try { folders = JSON.parse(Android.folders()); } catch (e) { folders = []; }
      h.name = folders.length === 1 ? folders[0].name : 'Music';
    }
    $('lib-title').textContent = h.name;
    $('lib-back').hidden = top;
    $('lib-search').hidden = folders.length === 0;
    Android.browse(h.id);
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
    items.forEach((it) => list.appendChild(it.folder ? folderRow(it) : trackRow(it)));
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
    document.querySelector('#s-library > .bar:not(.search-bar)').hidden = true;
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
    document.querySelector('#s-library > .bar:not(.search-bar)').hidden = false;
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
    if (items.length && songs.length) list.appendChild(el('li', 'section', 'Folders'));
    items.forEach((it) => {
      const li = el('li', 'row');
      li.appendChild(art(it.id, 'folder'));
      const name = el('span', 'name', it.name);
      if (it.where) name.appendChild(el('small', 'where', it.where));
      li.appendChild(name);
      li.appendChild(el('span', 'count', String(it.count)));
      li.addEventListener('click', () => {
        // Opens it as if browsed to, so Back walks up through its parent folders.
        path = [path[0]].concat(it.chain.map((c) => ({ id: c.id, name: c.name, scroll: 0 })));
        closeSearch();
      });
      list.appendChild(li);
    });
    if (songs.length) list.appendChild(el('li', 'section', 'Songs'));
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

  function menuButton(name, run) {
    const b = iconButton('more', 'More for ' + name, run);
    b.classList.add('menu-btn');
    return b;
  }

  function folderRow(it) {
    const li = el('li', 'row');
    li.appendChild(art(it.id, 'folder'));
    li.appendChild(el('span', 'name', it.name));
    const menu = () => sheet(it.name, [
      { label: 'Play all in this folder', icon: 'play', run: () => Android.play(it.id) },
      { label: 'Play next', icon: 'next', run: () => Android.playNext(it.id) },
      { label: 'Add to queue', icon: 'queue', run: () => Android.enqueue(it.id) },
      { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) }
    ]);
    li.appendChild(menuButton(it.name, menu));
    onHold(li, menu);
    li.addEventListener('click', () => open(it.id, it.name));
    return li;
  }

  // folderId: the folder it plays from when tapped (the open one, unless it's a search result).
  function trackRow(it, folderId) {
    const li = el('li', 'row' + (it.bad ? ' bad' : ''));
    li.appendChild(art(it.id, 'note'));
    const name = el('span', 'name', it.name);
    const sub = [it.sub && it.sub.toLowerCase() !== it.name.toLowerCase() ? it.sub : '', it.where || ''].filter(Boolean).join(' · ');
    if (sub) name.appendChild(el('small', null, sub));
    li.appendChild(name);
    const menu = () => sheet(it.name, [
      { label: 'Play next', icon: 'next', run: () => Android.playNext(it.id) },
      { label: 'Add to queue', icon: 'queue', run: () => Android.enqueue(it.id) },
      { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) },
      { label: 'Delete file', icon: 'trash', run: () => R.tags.remove({ id: it.id, name: it.name }) }
    ]);
    li.appendChild(menuButton(it.name, menu));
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
    $('lib-allow').addEventListener('click', () => Android.requestAccess());
    $('lib-choose').addEventListener('click', () => R.settings.openChooser('library'));
    $('lib-refresh').addEventListener('click', () => Android.refresh());
    load();
  }

  R.library = { init, up, closeSearch };
})(window.R = window.R || {});
