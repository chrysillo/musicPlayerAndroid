// Settings, and the music folder chooser: storage (phone, SD card) first, then folders that hold music.
(function (R) {
  // The theme: follows the phone, or always light or dark.
  function setTheme(mode) {
    if (mode === 'system') document.documentElement.removeAttribute('data-theme');
    else document.documentElement.setAttribute('data-theme', mode);
    document.querySelectorAll('[data-theme-mode]').forEach((b) => {
      const on = b.dataset.themeMode === mode;
      b.classList.toggle('on', on);
      b.setAttribute('aria-checked', String(on));
    });
  }
  setTheme(Android.theme());
  document.querySelectorAll('[data-theme-mode]').forEach((b) => b.addEventListener('click', () => {
    Android.setTheme(b.dataset.themeMode);
    setTheme(b.dataset.themeMode);
  }));

  const { $, el, icon, iconButton, show } = R.ui;

  function folders() {
    try { return JSON.parse(Android.folders()); } catch (e) { return []; }
  }

  function render() {
    const chosen = folders();
    const list = $('set-folders');
    list.textContent = '';
    chosen.forEach((f) => {
      const li = el('li', 'row');
      li.appendChild(icon('folder'));
      const name = el('span', 'name', f.name);
      name.appendChild(el('small', null, f.path));
      li.appendChild(name);
      li.appendChild(iconButton('close', 'Remove ' + f.name, () => Android.removeFolder(f.path)));
      list.appendChild(li);
    });
    $('set-none').hidden = chosen.length > 0;
  }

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
  $('ch-back').addEventListener('click', chooserBack);
  $('ch-use').addEventListener('click', () => use(true));
  $('ch-add').addEventListener('click', () => use(false));
  document.querySelector('[data-go="settings"]').addEventListener('click', render);

  R.settings = { render, chooserBack, openChooser };
})(window.R = window.R || {});
