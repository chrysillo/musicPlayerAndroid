// Settings, and the music folder chooser: storage (phone, SD card) first, then folders that hold music.
(function (R) {
  const { $, el, icon, iconButton, show } = R.ui;

  // ---- Theme: a swatch per colour theme, then dark or light ----

  function renderTheme() {
    const box = $('set-palettes');
    if (!box.children.length) {
      R.theme.list().forEach((t) => {
        const b = el('button', 'swatch');
        b.setAttribute('role', 'radio');
        b.dataset.palette = t.id;
        b.setAttribute('aria-label', t.name + ' theme');
        const c = el('span', 'chip-c');
        // Shown in the colours of the mode in use, so the swatch looks like what it gives.
        c.appendChild(el('i', 'a'));
        c.appendChild(el('i', 'b'));
        b.appendChild(c);
        b.appendChild(el('span', null, t.name));
        b.addEventListener('click', () => R.theme.setPalette(t.id));
        box.appendChild(b);
      });
    }
    const light = R.theme.mode() === 'light';
    box.querySelectorAll('.swatch').forEach((b) => {
      const t = R.theme.list().find((x) => x.id === b.dataset.palette);
      const set = light && t.light ? t.day : t.dark;
      const c = b.querySelector('.chip-c');
      c.style.background = set.bg;
      c.querySelector('.a').style.background = set.acc;
      c.querySelector('.b').style.background = set.acc2;
      const on = t.id === R.theme.palette();
      b.classList.toggle('on', on);
      b.setAttribute('aria-checked', String(on));
    });
    const hasLight = R.theme.hasLight();
    const mode = hasLight ? R.theme.mode() : 'dark';
    document.querySelectorAll('[data-theme-mode]').forEach((b) => {
      const on = b.dataset.themeMode === mode;
      b.classList.toggle('on', on);
      b.setAttribute('aria-checked', String(on));
      b.disabled = !hasLight && b.dataset.themeMode === 'light';
    });
    const name = (R.theme.list().find((x) => x.id === R.theme.palette()) || {}).name;
    $('set-theme-note').textContent = hasLight ? 'Light and Dark follow the phone until you pick one.' : name + ' has no light version.';
  }
  document.querySelectorAll('[data-theme-mode]').forEach((b) => b.addEventListener('click', () => R.theme.setMode(b.dataset.themeMode)));
  document.addEventListener('theme', renderTheme);
  renderTheme();

  // ---- Crossfade: whole seconds, 0 is off; applies as the slider moves ----

  function showCrossfade() {
    const n = Number($('set-crossfade').value);
    const text = n === 0 ? 'Off' : n + ' s';
    $('set-crossfade-val').textContent = text;
    $('set-crossfade').setAttribute('aria-valuetext', n === 0 ? 'Off' : n === 1 ? '1 second' : n + ' seconds');
  }
  try { $('set-crossfade').value = Android.crossfade(); } catch (e) { $('set-crossfade').value = 0; }
  $('set-crossfade').addEventListener('input', () => {
    showCrossfade();
    Android.setCrossfade(Number($('set-crossfade').value));
  });
  showCrossfade();

  // ---- Music folders, the library and the equaliser ----


  function folders() {
    try { return JSON.parse(Android.folders()); } catch (e) { return []; }
  }

  function render() {
    const chosen = folders();
    const list = $('set-folders');
    list.textContent = '';
    chosen.forEach((f) => {
      const li = el('li', 'row');
      // On the phone's own storage or on a card (or USB drive).
      const tile = el('span', 'tile');
      tile.appendChild(icon(f.path.startsWith('/storage/emulated/') ? 'phone' : 'sd'));
      li.appendChild(tile);
      const name = el('span', 'name', f.name);
      name.appendChild(el('small', null, f.path));
      li.appendChild(name);
      li.appendChild(iconButton('close', 'Remove ' + f.name, () => Android.removeFolder(f.path)));
      list.appendChild(li);
    });
    $('set-none').hidden = chosen.length > 0;
    list.hidden = chosen.length === 0;
  }

  function eqPreset() {
  }
  document.addEventListener('eq', eqPreset);
  eqPreset();

  // The chooser's open folders, top first; "" is the list of storage volumes.
  let trail = [];
  const at = () => trail[trail.length - 1];

  // The screen the chooser returns to: settings, or the library when opened from its first screen.
  let from = 'settings';

  function openChooser(origin) {
    from = origin === 'library' ? 'library' : 'settings';
    trail = [{ path: '', name: 'Choose music folder' }];
    show('chooser');
    loadChooser();
  }

  function loadChooser() {
    const h = at();
    $('ch-title').textContent = h.name;
    let dirs = [];
    try { dirs = JSON.parse(Android.chooserFolders(h.path)); } catch (e) { dirs = []; }
    const list = $('ch-list');
    list.textContent = '';
    dirs.forEach((d) => {
      const li = el('li', 'row');
      li.appendChild(icon('folder'));
      li.appendChild(el('span', 'name', d.name));
      li.appendChild(el('span', 'count', d.count + (d.count === 1 ? ' track' : ' tracks')));
      li.addEventListener('click', () => { trail.push({ path: d.path, name: d.name }); loadChooser(); });
      list.appendChild(li);
    });
    $('ch-empty').hidden = dirs.length > 0;
    $('ch-empty').textContent = h.path === '' ? 'No music found. Allow access to music first.' : 'No folders inside; use this one.';
    // Any level can be used, a whole SD card included; only the list of volumes itself can't.
    $('ch-actions').hidden = h.path === '';
    $('ch-add').hidden = folders().length === 0;
  }

  function chooserBack() {
    if (trail.length > 1) { trail.pop(); loadChooser(); } else show(from);
    return true;
  }

  function use(replace) {
    Android.setFolder(at().path, replace);
    show('library');
  }

  $('set-choose').addEventListener('click', () => openChooser('settings'));
  try { $('set-version').textContent = 'Version ' + Android.version(); } catch (e) { /* not shown */ }
  $('ch-back').addEventListener('click', chooserBack);
  $('ch-use').addEventListener('click', () => use(true));
  $('ch-add').addEventListener('click', () => use(false));
  $('lib-more').addEventListener('click', () => {
    const preset = R.eq.preset() || 'Original';
    R.ui.sheet(null, [
      { label: R.player.sleepLabel(), icon: 'moon', run: R.player.openSleep },
      { label: preset === 'Original' ? 'Equaliser' : 'Equaliser · ' + preset, icon: 'sliders', run: () => R.eq.open('library') },
      { label: 'Refresh library', icon: 'refresh', run: () => { Android.refresh(); R.ui.snack('Refreshing the library'); } },
      { label: 'Settings', icon: 'gear', run: () => { R.ui.show('settings'); render(); } }
    ]);
  });

  R.settings = { render, chooserBack, openChooser };
})(window.R = window.R || {});
