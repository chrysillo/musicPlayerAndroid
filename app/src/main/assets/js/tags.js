// Editing tags and artwork for a song, or for every song in a folder at once.
(function (R) {
  const { $, el } = R.ui;
  const LABELS = {
    title: 'Title', artist: 'Artist', album: 'Album', year: 'Year', genre: 'Genre'
  };
  // For a folder, the fields that make sense for every song in it.
  const FOLDER_FIELDS = ['artist', 'album', 'year', 'genre'];
  const NUMERIC = ['year'];

  let target = null; // { id, name }
  let info = null;   // what tagsOf() answered, then onTagFields() too
  let request = 0;   // the latest readTags() asked for
  let unread = false; // its answer hasn't come yet
  let art = 'keep';  // 'keep' | 'new' | 'remove'
  let saving = false;
  let loadingArt = false; // a picture from the phone or online is still being loaded
  let from = 'library';
  // A folder of several albums: its cover is one of theirs, chosen here, never written into the files.
  let albums = false;


  function setArt(src) {
    const img = $('tg-art-img');
    // "Remove picture" only shows while there is a picture to remove.
    const has = (on) => { $('tg-art').classList.toggle('has', on); $('tg-remove').hidden = !on || albums; };
    has(false);
    if (!src) { img.removeAttribute('src'); return; }
    img.onload = () => has(true);
    img.onerror = () => has(false);
    img.src = src;
  }

  // While saving: nothing in the editor can be changed or saved again until native answers.
  function setSaving(on) {
    saving = on;
    const save = $('tg-save');
    save.disabled = on;
    save.textContent = on ? 'Saving…' : 'Save';
    ['tg-pick', 'tg-remove', 'tg-lookup', 'tg-art-undo'].forEach((id) => { $(id).disabled = on; });
    document.querySelectorAll('#tg-form input, #tg-form button').forEach((e) => {
      if (e.tagName === 'INPUT') e.readOnly = on; else e.disabled = on;
    });
    $('s-tags').classList.toggle('saving', on);
    showLoading();
  }

  // Save waits for a picture still loading, so the cover the user chose is the one written.
  function setLoading(on) {
    loadingArt = on;
    $('tg-lookup').disabled = on || saving;
    $('tg-pick').disabled = on || saving;
    showLoading();
  }

  function showLoading() {
    if (saving) return;
    $('tg-save').disabled = loadingArt;
    $('tg-save').textContent = loadingArt ? 'Loading cover…' : 'Save';
  }

  const busy = () => saving || (typeof Android.tagsBusy === 'function' && Android.tagsBusy());

  // it: { id, name } of a song or folder.
  function edit(it) {
    if (!it || !it.id) return;
    if (busy()) { R.ui.snack('Still saving the last edit…'); return; }
    from = R.ui.screen();
    target = it;
    art = 'keep';
    try { info = JSON.parse(Android.tagsOf(it.id)); } catch (e) { info = null; }
    if (!info || !info.count) { R.ui.snack('Nothing to edit here'); return; }
    const folder = info.folder;
    albums = !!(folder && info.covers && info.covers.length > 1);
    // Those albums' covers stand in for the single cover and its buttons.
    // Only the cover is chosen there: no fields, lookup or note.
    document.querySelector('#s-tags .tg-art-wrap').hidden = albums;
    ['tg-lookup', 'tg-note', 'tg-form', 'tg-save'].forEach((id) => { $(id).hidden = albums; });
    showCovers();
    $('tg-title').textContent = albums ? 'Change cover image' : folder ? 'Edit folder' : 'Edit tags';
    showNote();
    const form = $('tg-form');
    form.textContent = '';
    (albums ? [] : folder ? FOLDER_FIELDS : Object.keys(LABELS)).forEach((k) => {
      const label = el('label', 'tg-field');
      label.appendChild(el('span', 'muted', LABELS[k]));
      const input = document.createElement('input');
      input.name = k;
      if (NUMERIC.includes(k)) input.inputMode = 'numeric';
      input.enterKeyHint = 'done';
      input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); save(); } });
      input.addEventListener('input', () => markChanged(input));
      if (folder) input.placeholder = '—';
      if (k === 'genre') {
        // An editable dropdown: type any genre, or open the list of suggestions.
        const wrap = el('span', 'tg-combo');
        wrap.appendChild(input);
        const arrow = el('button', 'icon tg-arrow');
        arrow.type = 'button';
        arrow.setAttribute('aria-label', 'Genre suggestions');
        arrow.appendChild(R.ui.icon('down'));
        arrow.addEventListener('pointerdown', (e) => e.preventDefault());
        arrow.addEventListener('click', () => { if (saving) return; if (ddOpen()) closeDd(); else { input.focus(); openDd(true); } });
        wrap.appendChild(arrow);
        const dd = el('div', 'tg-dd');
        dd.id = 'tg-dd';
        dd.hidden = true;
        wrap.appendChild(dd);
        label.appendChild(wrap);
        input.addEventListener('focus', () => openDd(true));
        input.addEventListener('input', () => openDd(false));
        input.addEventListener('blur', closeDd);
      } else {
        label.appendChild(input);
      }
      form.appendChild(label);
    });
    genreBase = [];
    genreOnline = [];
    closeDd();
    if (!albums && typeof Android.genreOptions === 'function') Android.genreOptions(it.id);
    setArt(R.ui.artUrl(it.id));
    hideArtUndo();
    loadingArt = false;
    setSaving(false);
    setLoading(false);
    R.ui.show('tags');
    // The screen is up already; the fields fill in once the files, perhaps many on a slow card, are read.
    unread = false;
    request++;
    if (!albums) readTags();
  }

  function readTags() {
    unread = true;
    Android.readTags(target.id, ++request);
  }

  function showNote() {
    $('tg-note').textContent = info.folder
      ? 'Changes apply to all ' + info.count + ' songs in "' + target.name + '" and its subfolders. Empty fields are left as they are.'
      : (info.readError ? "Couldn't read this file's tags; saving may not work. " : '') + (info.file || '');
  }

  // From native: the tags the open editor asked for. A field already typed in keeps what was typed.
  window.onTagFields = function (n, read) {
    if (n !== request || !unread) return;
    unread = false;
    info.readError = read.readError;
    if (read.guess) info.guess = read.guess;
    showNote();
    document.querySelectorAll('#tg-form input').forEach((i) => {
      const v = (read.fields && read.fields[i.name]) || '';
      const typed = i.value !== i.defaultValue;
      const value = i.value;
      i.defaultValue = v;
      i.value = typed ? value : v;
      markChanged(i);
    });
  };

  function save() {
    if (!target || busy()) return;
    if (loadingArt) { R.ui.snack('Wait for the cover to finish loading'); return; }
    const fields = {};
    document.querySelectorAll('#tg-form input').forEach((i) => {
      // A song keeps every field as typed (empty clears it); a folder changes only what was filled in.
      if (info.folder ? i.value.trim() !== '' : i.value !== i.defaultValue) fields[i.name] = i.value;
    });
    if (!Object.keys(fields).length && art === 'keep') { close(); return; }
    setSaving(true);
    document.activeElement && document.activeElement.blur();
    Android.saveTags(target.id, JSON.stringify({ fields, art }));
  }

  function close() {
    if (R.ui.screen() === 'tags') R.ui.show(from === 'tags' ? 'library' : from);
  }

  // From native: the chosen picture, as a data URL for the preview; null if it couldn't be had.
  window.onArtPicked = function (preview) {
    if (saving) return;
    setLoading(false);
    if (!preview) { artBefore = null; return; }
    art = 'new';
    setArt(preview);
    if (artBefore) showArtUndo();
  };

  // ---- Genre suggestions: what the other songs here have, the library's own spellings, and online picks ----

  const gkey = (g) => g.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
  let genreBase = [];   // from native: the genres of the other songs in the folder
  let genreOnline = []; // genres of the matches picked online, newest first

  window.onGenreOptions = function (id, list) {
    if (!target || target.id !== id) return;
    genreBase = list || [];
    if (ddOpen()) openDd(true);
  };

  // The song's current genre, then those from lookups, then the folder's; each once.
  function genreOptions() {
    const cur = document.querySelector('#tg-form input[name="genre"]');
    const seen = {};
    return [cur ? cur.defaultValue.trim() : ''].concat(genreOnline, genreBase).filter((g) => {
      const k = gkey(g || '');
      if (!k || seen[k]) return false;
      seen[k] = true;
      return true;
    });
  }

  const ddOpen = () => { const d = $('tg-dd'); return d && !d.hidden; };

  function closeDd() {
    const d = $('tg-dd');
    if (!d || d.hidden) return;
    d.classList.remove('open');
    d.parentNode.classList.remove('dd');
    setTimeout(() => { if (!d.classList.contains('open')) d.hidden = true; }, 120);
  }

  // all: every suggestion (opened from the arrow or on focus); otherwise those containing what's typed.
  function openDd(all) {
    const d = $('tg-dd');
    if (!d || saving) return;
    const typed = gkey(field('genre'));
    const list = genreOptions().filter((g) => all || !typed || gkey(g).includes(typed));
    d.textContent = '';
    list.forEach((g) => {
      const row = el('button', 'tg-opt' + (gkey(g) === typed ? ' on' : ''), g);
      row.type = 'button';
      // Keeps the field focused, so picking doesn't first close the list.
      row.addEventListener('pointerdown', (e) => e.preventDefault());
      row.addEventListener('click', () => { setField('genre', g); closeDd(); });
      d.appendChild(row);
    });
    if (!list.length) { closeDd(); return; }
    d.hidden = false;
    d.parentNode.classList.add('dd');
    requestAnimationFrame(() => d.classList.add('open'));
  }

  // Sets a field (from a lookup or a genre picked) and flashes it.
  function setField(k, v) {
    const input = document.querySelector('#tg-form input[name="' + k + '"]');
    if (!input || input.value === v) return false;
    input.value = v;
    const label = input.closest('label');
    label.classList.remove('flash');
    void label.offsetWidth; // restarts the highlight
    label.classList.add('flash');
    markChanged(input);
    return true;
  }

  // A field that differs from what it was when the editor opened gets, beside its name, an undo
  // showing that value (unless it was empty); back to it, by undo or by typing, and the undo goes.
  function markChanged(input) {
    const label = input.closest('label');
    const was = input.defaultValue;
    let b = label.querySelector('.tg-was');
    const changed = input.value !== was;
    label.classList.toggle('changed', changed);
    if (!changed) { if (b) b.remove(); label.classList.remove('flash'); return; }
    // A field that started empty has nothing to go back to.
    if (b || !was) return;
    b = el('button', 'tg-was');
    b.type = 'button';
    b.setAttribute('aria-label', 'Undo');
    b.appendChild(R.ui.icon('refresh'));
    b.appendChild(el('s', null, was));
    b.addEventListener('pointerdown', (e) => e.preventDefault());
    b.addEventListener('click', (e) => {
      e.preventDefault();
      if (saving) return;
      input.value = was;
      markChanged(input);
    });
    label.insertBefore(b, label.children[1]);
  }


  // ---- Tags online (Wi-Fi only): the matches from iTunes and MusicBrainz; picking one fills the form ----

  let lookup = null;  // the open lookup panel's parts
  let searches = 0;   // searches asked of native and not answered yet

  function openLookup() {
    if (saving || loadingArt) return;
    if (!Android.onWifi()) { R.ui.snack('Connect to Wi-Fi to look up tags'); return; }
    const folder = info.folder;
    const g = info.guess || {};
    const title = field('title');
    const box = el('div', 'sheet lk');
    const head = el('div', 'lk-head');
    head.appendChild(el('p', 'lk-title', 'Look up'));
    const q = el('form', 'lk-q');
    q.autocomplete = 'off';
    const input = (name, value, placeholder) => {
      const i = document.createElement('input');
      i.name = name; i.value = value; i.placeholder = placeholder; i.enterKeyHint = 'search';
      q.appendChild(i);
      return i;
    };
    const qa = input('artist', field('artist') || g.artist || '', 'Artist');
    const qt = folder
      ? input('album', field('album') || target.name, 'Album')
      : input('title', title && !/^track\s*\d+$/i.test(title) ? title : (g.title || title), 'Title');
    const go = el('button', 'icon');
    go.setAttribute('aria-label', 'Search');
    go.appendChild(R.ui.icon('search'));
    q.appendChild(go);
    head.appendChild(q);
    box.appendChild(head);
    const status = el('p', 'muted lk-status');
    const list = el('div', 'lk-list');
    box.appendChild(status);
    box.appendChild(list);
    lookup = { status, list, folder };
    const search = () => {
      const artist = qa.value.trim();
      const name = qt.value.trim();
      if (!artist && !name) { status.textContent = ''; list.textContent = ''; return; }
      status.textContent = 'Searching…';
      list.classList.add('stale');
      searches++;
      Android.lookupTags(artist, folder ? '' : name, folder ? name : field('album'), folder);
    };
    q.addEventListener('submit', (e) => { e.preventDefault(); document.activeElement && document.activeElement.blur(); search(); });
    R.ui.panel(box, '.lk-list', () => { lookup = null; });
    search();
  }

  window.onTagResults = function (results, message) {
    if (searches > 0) searches--;
    if (!lookup || searches > 0) return;
    const { status, list, folder } = lookup;
    list.textContent = '';
    list.classList.remove('stale');
    if (!results) { status.textContent = message; return; }
    status.textContent = results.length ? '' : message || 'Nothing found. Try fewer words.';
    results.forEach((r) => {
      const card = el('button', 'lk-card');
      card.type = 'button';
      const th = el('span', 'lk-thumb');
      th.appendChild(R.ui.icon('note'));
      if (r.thumb) {
        const img = new Image();
        img.alt = '';
        img.onload = () => th.classList.add('has');
        img.src = r.thumb;
        th.appendChild(img);
      }
      card.appendChild(th);
      card.appendChild(el('b', null, folder ? r.album : r.title));
      card.appendChild(el('small', 'muted', r.artist));
      const bits = folder ? [r.year, r.genre] : [r.album, r.year, r.genre];
      card.appendChild(el('small', 'muted', bits.filter(Boolean).join(' · ')));
      card.appendChild(el('small', 'muted lk-src', r.source));
      card.addEventListener('click', () => { R.ui.closeTop(); use(r); });
      list.appendChild(card);
    });
  };

  // Fills the form from a match: every field the match has a value for is replaced, each with its
  // undo back to what it was. Nothing is saved yet.
  function use(r) {
    const keys = info.folder ? FOLDER_FIELDS : Object.keys(LABELS);
    let n = 0;
    keys.forEach((k) => {
      const v = (r[k] || '').trim();
      if (!v) return;
      if (setField(k, v)) n++;
    });
    if (r.genre) {
      genreOnline = [r.genre].concat(genreOnline.filter((g) => gkey(g) !== gkey(r.genre)));
    }
    if (r.cover && !albums) {
      // The cover before the first one taken from a match, for its undo.
      if ($('tg-art-undo').hidden) artBefore = { mode: art, src: $('tg-art').classList.contains('has') ? $('tg-art-img').src : null };
      loadOnline(r.cover);
    } else if (!n) R.ui.snack('Already matches');
  }

  // ---- A folder of several albums: one cover per album to choose from ----

  function showCovers() {
    const box = $('tg-covers');
    box.textContent = '';
    box.hidden = !albums;
    if (!albums) return;
    info.covers.forEach((c) => {
      const b = el('button', 'tg-cover' + (c.on ? ' on' : ''));
      b.type = 'button';
      b.setAttribute('aria-label', c.album || 'Album');
      const img = new Image();
      img.alt = '';
      // Up to a hundred covers: only those in view are read from the card.
      img.loading = 'lazy';
      // The album's next song is tried when one has no picture; an album with none isn't offered.
      let n = 0;
      img.onerror = () => { if (++n < c.ids.length) img.src = R.ui.artUrl(c.ids[n]); else b.remove(); };
      img.src = R.ui.artUrl(c.ids[0]);
      b.appendChild(img);
      b.addEventListener('click', () => {
        if (saving) return;
        // The cover already in use: nothing to change.
        if (b.classList.contains('on')) { close(); return; }
        box.querySelectorAll('.tg-cover.on').forEach((o) => o.classList.remove('on'));
        b.classList.add('on');
        // Saved at once and closed: nothing in the files changes, so there's nothing to confirm.
        Android.setFolderCover(target.id, c.ids[n]);
        window.onTagsChanged && onTagsChanged();
        // The ring settles on the choice before the screen goes.
        setTimeout(close, 180);
      });
      box.appendChild(b);
    });
  }

  // ---- Covers online (Wi-Fi only) ----

  const field = (k) => { const i = document.querySelector('#tg-form input[name="' + k + '"]'); return i ? i.value.trim() : ''; };
  // ---- Undo for a cover taken from a match: back to the one before ----

  let artBefore = null; // { mode, src }

  function showArtUndo() {
    const b = $('tg-art-undo');
    const th = $('tg-art-was');
    th.textContent = '';
    if (artBefore.src) { const img = new Image(); img.alt = ''; img.src = artBefore.src; th.appendChild(img); }
    else th.appendChild(el('s', null, 'none'));
    b.hidden = false;
  }

  function hideArtUndo() { $('tg-art-undo').hidden = true; artBefore = null; }

  // A picture chosen from the phone before can't be had back from native, so that undoes to the file's own.
  function undoArt() {
    if (saving || loadingArt || !artBefore) return;
    const { mode, src } = artBefore;
    if (mode === 'new') { art = 'keep'; setArt(R.ui.artUrl(target.id)); }
    else { art = mode; setArt(src); }
    hideArtUndo();
  }

  function loadOnline(id) {
    if (saving || loadingArt) return;
    setLoading(true);
    Android.useOnlineArtwork(id);
  }

  // From native: saving a folder, song n of total. Saving keeps going if the screen is left.
  window.onTagsProgress = function (n, total) {
    R.ui.snack('Saving ' + n + ' of ' + total + '…');
  };

  // From native: saved (true), or cancelled or refused (false).
  window.onTagsSaved = function (ok) {
    if (!saving) return;
    setSaving(false);
    if (ok) close();
    // A save stops the reading; the editor stays open, so its fields are still wanted.
    else if (unread) readTags();
  };

  function init() {
    $('tg-save').addEventListener('click', save);
    $('tg-pick').addEventListener('click', () => { if (saving || loadingArt) return; hideArtUndo(); setLoading(true); Android.pickArtwork(); });
    $('tg-lookup').addEventListener('click', openLookup);
    $('tg-art-undo').addEventListener('click', undoArt);
    $('tg-remove').addEventListener('click', () => { if (saving) return; hideArtUndo(); art = 'remove'; setArt(null); });
    $('tg-form').addEventListener('submit', (e) => { e.preventDefault(); save(); });
  }

    // Moving a song's file to the trash, after asking.
  function remove(it) {
    if (busy()) { R.ui.snack('Wait for the tags to finish saving'); return; }
    R.ui.confirm('Delete "' + it.name + '"?',
      'The file goes to the trash: you can restore it from the Files app for 30 days.',
      'Delete', () => Android.deleteFile(it.id));
  }

  R.tags = { edit, init, remove, close };
})(window.R = window.R || {});
