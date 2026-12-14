// Start-up and navigation. R.app.back() is called by the Android back button.
(function (R) {
  const { $, show, closeTop, snack } = R.ui;

  function back() {
    if (closeTop()) return true;
    if (R.tags.closeCovers()) return true;
    if (R.ui.screen() === 'library' && R.library.closeSearch()) return true;
    if (R.ui.screen() === 'queue' && R.queue.closeSearch()) return true;
    if (R.ui.screen() === 'chooser') return R.settings.chooserBack();
    if (R.ui.screen() === 'tags') { show('library'); return true; }
    if (R.ui.screen() === 'eq') { R.eq.back(); return true; }
    if (R.ui.screen() === 'playing') { show(R.player.from()); return true; }
    if (R.ui.screen() === 'queue') { show(R.queue.from()); return true; }
    if (R.ui.screen() === 'playlists') { if (!R.playlists.back()) show('library'); return true; }
    if (R.ui.screen() !== 'library') { show('library'); return true; }
    return R.library.up();
  }

  window.onToast = snack;

  document.querySelectorAll('[data-tab]').forEach((b) => b.addEventListener('click', () => show(b.dataset.tab)));
  document.querySelectorAll('[data-go]').forEach((b) => b.addEventListener('click', () => show(b.dataset.go)));
  document.querySelectorAll('[data-back]').forEach((b) => b.addEventListener('click', back));
  // The search bars' own clear button, inside the field.
  document.querySelectorAll('[data-clear]').forEach((b) => {
    const input = b.previousElementSibling;
    const sync = () => { b.hidden = !input.value; };
    input.addEventListener('input', sync);
    input.addEventListener('focus', sync);
    b.addEventListener('click', () => {
      input.value = '';
      input.dispatchEvent(new Event('input'));
      input.focus();
    });
    sync();
  });
  R.library.init();
  R.queue.init();
  R.playlists.init();
  R.player.init();
  R.tags.init();
  R.app = { back };
  Android.ready();
})(window.R = window.R || {});
