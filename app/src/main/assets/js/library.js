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
    // Browsing from the folder left in view under an empty search ends the search.
    if (searching) { closeSearch(); return; }
    const h = here();
    const top = path.length <= 1;
    if (top) {
      try { folders = JSON.parse(Android.folders()); } catch (e) { folders = []; }
      h.name = folders.length === 1 ? folders[0].name : 'Music';
    }
    $('lib-title').textContent = h.name;
    $('lib-back').hidden = top;
    // Up sits beside the path on the line that stays at the top; its label names the folder above.
    if (!top) $('lib-up').setAttribute('aria-label', 'Up to ' + path[path.length - 2].name);
    $('lib-search').hidden = folders.length === 0;
    $('lib-playlists').hidden = folders.length === 0;
    crumbs();
    Android.browse(h.id);
  }

  // Where the open folder is: the folders above it, then its own name.
  function crumbs() {
    const nav = $('lib-crumbs');
    nav.textContent = '';
    $('lib-line').hidden = path.length <= 1 || searching;
    if ($('lib-line').hidden) return;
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
    $('lib-q').value = '';
    showFolder(true);
    $('lib-q').focus();
  }

  // With nothing typed the open folder stays in view; typing swaps it for the results.
  function showFolder(on) {
    $('lib-line').hidden = !on || path.length <= 1;
    $('lib-list').hidden = !on;
    $('lib-empty').hidden = !on || $('lib-list').children.length > 0;
    $('lib-results').hidden = on;
    if (on) { $('lib-results').textContent = ''; $('lib-noresults').hidden = true; }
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
    showFolder(false);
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

  // From native: tags were saved. The open folder is shown again where it was, with the new tags.
  window.onTagsChanged = function () {
    R.ui.artChanged();
    if (R.player) R.player.refreshArt();
    if (R.queue) R.queue.refresh();
    if (searching) { const q = $('lib-q').value.trim(); if (q) Android.search(q); } else load();
  };

  // From native: a folder was renamed. The open folders inside it follow, and the list is shown again.
  window.onFolderRenamed = function (from, to, name) {
    path.forEach((p) => {
      if (p.id === from) { p.id = to; p.name = name; } else if (p.id.startsWith(from + '/')) p.id = to + p.id.slice(from.length);
    });
    if (searching) { const q = $('lib-q').value.trim(); if (q) Android.search(q); } else load();
  };

  // A folder: its artwork, its name, a play button and an add-to-queue button; tapping goes in. Hold it for more.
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
      Android.folderAlbums(it.id) > 1
        ? { label: 'Change cover image', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) }
        : { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) },
      { label: 'Rename folder', icon: 'edit', run: () => R.ui.ask('Rename folder', it.name, 'Rename', (name) => Android.renameFolder(it.id, name)) }
    ]);
    // Plays the whole folder, or adds it to the queue, in one tap.
    li.appendChild(iconButton('play', 'Play ' + it.name, () => Android.play(it.id)));
    li.appendChild(iconButton('addq', 'Add ' + it.name + ' to queue', () => Android.enqueue(it.id)));
    onHold(li, menu);
    li.addEventListener('click', onOpen || (() => open(it.id, it.name)));
    return li;
  }

  // Asks for a song's new file name; the extension stays as it is.
  function renameFile(it) {
    let name = '';
    try { name = (JSON.parse(Android.tagsOf(it.id)).file || '').replace(/\.[^.]+$/, ''); } catch (e) { /* asked blank */ }
    R.ui.ask('Rename file', name || it.name, 'Rename', (n) => Android.renameFile(it.id, n));
  }

  // Everything known about the song's file: where it is, its size, bitrate and so on. The dialog opens at
  // once and fills in when native has read the file, as a card can take a moment.
  let asked = null;
  function fileDetails(it) {
    R.ui.alert(it.name, 'Reading the file…');
    asked = { id: it.id, box: document.querySelector('.scrim.center .dialog') };
    Android.fileInfo(it.id);
  }

  window.onFileInfo = function (id, rows) {
    if (!asked || asked.id !== id) return;
    const { box } = asked;
    asked = null;
    const note = box.querySelector('.dialog-text');
    if (!rows.length) { note.textContent = "Couldn't read this file"; return; }
    // The name and path are long, so they get a line each; the rest sit in a two-column table.
    const list = el('div', 'file-info');
    const table = el('table', 'file-table');
    let short = 0;
    rows.forEach(([k, v]) => {
      if (k === 'File name' || k === 'Path') {
        list.appendChild(el('div', 'fi-label', k));
        list.appendChild(el('div', 'fi-value', v));
      } else {
        const tr = el('tr');
        tr.appendChild(el('th', null, k));
        tr.appendChild(el('td', 'fi-value', v));
        table.appendChild(tr);
        short++;
      }
    });
    if (short) list.appendChild(table);
    note.replaceWith(list);
  };

  // The song that's playing, and whether playback is wanted: its row shows pause (or play) over its
  // artwork, like the queue's, and tapping it pauses or plays rather than restarting.
  let nowId = '';
  let wants = false;
  function mark(li) {
    const on = !!nowId && li.dataset.id === nowId;
    li.classList.toggle('now', on);
    let m = li.querySelector('.art svg.mark');
    if (!on) { if (m) m.remove(); return; }
    if (!m) { m = icon('pause'); m.classList.add('mark'); li.querySelector('.art').appendChild(m); }
    m.querySelector('use').setAttribute('href', wants ? '#i-pause' : '#i-play');
  }
  function playing(id, on) {
    // Called every tick; rows added since mark themselves.
    if ((id || '') === nowId && !!on === wants) return;
    nowId = id || '';
    wants = !!on;
    document.querySelectorAll('li.track').forEach(mark);
  }

  // folderId: the folder it plays from when tapped (the open one, unless it's a search result).
  function trackRow(it, folderId) {
    const li = el('li', 'row track' + (it.bad ? ' bad' : ''));
    li.dataset.id = it.id;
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
      { label: 'Rename file', icon: 'edit', run: () => renameFile(it) },
      { label: 'File details', icon: 'info', run: () => fileDetails(it) },
      { label: 'Delete file', icon: 'close', danger: true, run: () => R.tags.remove({ id: it.id, name: it.name }) }
    ]);
    li.appendChild(iconButton('addq', 'Add ' + it.name + ' to queue', () => Android.enqueue(it.id)));
    onHold(li, menu);
    // Tapping a track plays its folder from there, like an album.
    // The playing one pauses or plays instead.
    li.addEventListener('click', () => {
      if (nowId && it.id === nowId) Android.toggle(); else Android.playFrom(folderId || here().id, it.id);
    });
    mark(li);
    return li;
  }

  function init() {
    $('lib-search').addEventListener('click', openSearch);
    $('lib-search-close').addEventListener('click', closeSearch);
    $('lib-q').addEventListener('input', () => {
      clearTimeout(timer);
      const q = $('lib-q').value.trim();
      if (!q) { showFolder(true); return; }
      timer = setTimeout(() => Android.search(q), 150);
    });
    $('lib-back').addEventListener('click', up);
    $('lib-up').addEventListener('click', up);
    $('lib-allow').addEventListener('click', () => Android.requestAccess());
    $('lib-choose').addEventListener('click', () => R.settings.openChooser('library'));
    load();
  }

  R.library = { init, up, closeSearch, fileDetails, renameFile, playing };
})(window.R = window.R || {});
