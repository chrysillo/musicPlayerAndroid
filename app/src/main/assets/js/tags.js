// Editing tags and artwork for a song, or for every song in a folder at once.
(function (R) {
  const { $, el } = R.ui;
  const LABELS = {
    title: 'Title', artist: 'Artist', album: 'Album', albumArtist: 'Album artist',
    year: 'Year', genre: 'Genre'
  };
  // For a folder, the fields that make sense for every song in it.
  const FOLDER_FIELDS = ['artist', 'album', 'albumArtist', 'year', 'genre'];

  let target = null; // { id, name }
  let info = null;   // what tagsOf() answered
  let art = 'keep';  // 'keep' | 'new' | 'remove'
  let saving = false;
  let loadingArt = false; // a picture from the phone or online is still being loaded
  let from = 'library';

  const artUrl = (id) => 'https://art.invalid/' + encodeURIComponent(id);

  function setArt(src) {
    const img = $('tg-art-img');
    $('tg-art').classList.remove('has');
    if (!src) { img.removeAttribute('src'); return; }
    img.onload = () => $('tg-art').classList.add('has');
    img.onerror = () => $('tg-art').classList.remove('has');
    img.src = src;
  }

  // While saving: nothing in the editor can be changed or saved again until native answers.
  function setSaving(on) {
    saving = on;
    const save = $('tg-save');
    save.disabled = on;
    save.textContent = on ? 'Saving…' : 'Save';
    ['tg-pick', 'tg-online', 'tg-remove'].forEach((id) => { $(id).disabled = on; });
    document.querySelectorAll('#tg-form input, #tg-form button').forEach((e) => {
      if (e.tagName === 'INPUT') e.readOnly = on; else e.disabled = on;
    });
    $('s-tags').classList.toggle('saving', on);
    showLoading();
  }

  // Save waits for a picture still loading, so the cover the user chose is the one written.
  function setLoading(on) {
    loadingArt = on;
    $('tg-online').disabled = on || saving;
    $('tg-pick').disabled = on || saving;
    showLoading();
  }

  function showLoading() {
    if (saving) return;
    $('tg-save').disabled = loadingArt;
    $('tg-save').textContent = loadingArt ? 'Loading cover…' : 'Save';
    $('tg-online').textContent = loadingArt && $('tg-online').dataset.loading ? 'Downloading…' : 'Find online';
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
    $('tg-title').textContent = folder ? 'Edit folder' : 'Edit tags';
    $('tg-note').textContent = folder
      ? 'Changes apply to all ' + info.count + ' songs in "' + it.name + '" and its subfolders. Empty fields are left as they are.'
      : (info.readError ? "Couldn't read this file's tags; saving may not work. " : '') + (info.file || '');
    const form = $('tg-form');
    form.textContent = '';
    (folder ? FOLDER_FIELDS : Object.keys(LABELS)).forEach((k) => {
      const label = el('label', 'tg-field');
      label.appendChild(el('span', 'muted', LABELS[k]));
      const input = document.createElement('input');
      input.name = k;
      input.value = (info.fields && info.fields[k]) || '';
      input.defaultValue = input.value;
      if (k === 'year') input.inputMode = 'numeric';
      if (folder) input.placeholder = 'Leave as is';
      label.appendChild(input);
      form.appendChild(label);
    });
    const submit = el('button', 'btn', 'Save');
    submit.type = 'submit';
    form.appendChild(submit);
    setArt(artUrl(it.id));
    $('tg-remove').hidden = false;
    loadingArt = false;
    setSaving(false);
    setLoading(false);
    R.ui.show('tags');
  }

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
    delete $('tg-online').dataset.loading;
    setLoading(false);
    if (!preview) return;
    art = 'new';
    setArt(preview);
  };

  // ---- Covers online (Wi-Fi only) ----

  const field = (k) => { const i = document.querySelector('#tg-form input[name="' + k + '"]'); return i ? i.value.trim() : ''; };
  let chosen = null;

  function findOnline() {
    if (saving) return;
    if (!Android.onWifi()) { R.ui.snack('Connect to Wi-Fi to look up covers'); return; }
    const artist = field('artist') || field('albumArtist');
    // A folder without a shared album is usually named after it.
    const album = field('album') || (info.folder ? target.name : '');
    const title = info.folder ? '' : field('title');
    $('cv-grid').textContent = '';
    $('cv-preview').hidden = true;
    $('cv-status').textContent = 'Searching for ' + [artist, album || title].filter(Boolean).join(' – ') + '…';
    $('covers').hidden = false;
    Android.findArtwork(artist, album, title);
  }

  window.onArtResults = function (list, message) {
    if ($('covers').hidden) return;
    const grid = $('cv-grid');
    grid.textContent = '';
    if (!list) { $('cv-status').textContent = message; return; }
    let shown = 0;
    list.forEach((r) => {
      const card = el('button', 'cv-card');
      const img = new Image();
      img.alt = '';
      img.src = r.thumb;
      // Albums the archive has no cover for are dropped.
      img.onload = () => { card.hidden = false; shown++; $('cv-status').textContent = 'Tap a cover to see it larger.'; };
      img.onerror = () => { card.remove(); if (!grid.children.length) $('cv-status').textContent = 'No covers found.'; };
      card.hidden = true;
      card.appendChild(img);
      card.appendChild(el('span', 'cv-name', r.title));
      card.appendChild(el('span', 'cv-sub muted', [r.artist, r.year, r.type].filter(Boolean).join(' · ')));
      card.addEventListener('click', () => preview(r));
      grid.appendChild(card);
    });
    $('cv-status').textContent = list.length ? 'Loading covers…' : 'No albums found. Check the artist and album fields.';
  };

  function preview(r) {
    chosen = r;
    $('cv-big').src = r.thumb.replace('front-250', 'front-500');
    $('cv-caption').textContent = [r.artist, r.title, r.year].filter(Boolean).join(' · ');
    $('cv-preview').hidden = false;
  }

  function closeCovers() {
    if ($('covers').hidden) return false;
    if (!$('cv-preview').hidden) { $('cv-preview').hidden = true; return true; }
    $('covers').hidden = true;
    return true;
  }

  function useChosen() {
    if (!chosen || saving || loadingArt) return;
    $('covers').hidden = true;
    $('cv-preview').hidden = true;
    $('tg-online').dataset.loading = '1';
    setLoading(true);
    Android.useOnlineArtwork(chosen.id);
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
  };

  function init() {
    $('tg-save').addEventListener('click', save);
    $('tg-pick').addEventListener('click', () => { if (saving || loadingArt) return; setLoading(true); Android.pickArtwork(); });
    $('tg-online').addEventListener('click', findOnline);
    $('cv-close').addEventListener('click', () => { $('covers').hidden = true; });
    $('cv-back').addEventListener('click', () => { $('cv-preview').hidden = true; });
    $('cv-use').addEventListener('click', useChosen);
    $('tg-remove').addEventListener('click', () => { if (saving) return; art = 'remove'; setArt(null); });
    $('tg-form').addEventListener('submit', (e) => { e.preventDefault(); save(); });
  }

    // Moving a song's file to the trash, after asking.
  function remove(it) {
    if (busy()) { R.ui.snack('Wait for the tags to finish saving'); return; }
    R.ui.confirm('Delete "' + it.name + '"?',
      'The file goes to the trash: you can restore it from the Files app for 30 days.',
      'Delete', () => Android.deleteFile(it.id));
  }

  R.tags = { edit, init, closeCovers, remove };
})(window.R = window.R || {});
