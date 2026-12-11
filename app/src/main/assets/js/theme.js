// The colour theme (window.THEMES, generated from design/theme.json) and light or dark, set on <html>
// before the page draws. Settings changes them; the app keeps both, and colours its window to match.
(function (R) {
  const all = (window.THEMES && window.THEMES.list) || [];
  const fallback = window.THEMES && window.THEMES.default;
  const find = (id) => all.find((t) => t.id === id) || all.find((t) => t.id === fallback) || all[0];

  let palette = find(Android.palette());
  let mode = Android.theme();

  function apply() {
    const root = document.documentElement;
    if (palette) root.setAttribute('data-palette', palette.id);
    root.setAttribute('data-theme', mode);
    document.dispatchEvent(new CustomEvent('theme'));
  }

  function setPalette(id) {
    palette = find(id);
    if (!palette) return;
    Android.setPalette(palette.id, palette.dark.bg, palette.light ? palette.day.bg : '');
    apply();
  }

  function setMode(m) {
    mode = m === 'light' ? 'light' : 'dark';
    Android.setTheme(mode);
    apply();
  }

  apply();

  R.theme = {
    list: () => all,
    palette: () => palette && palette.id,
    mode: () => mode,
    // A theme without a light set stays dark whatever the mode.
    hasLight: () => !palette || palette.light,
    setPalette,
    setMode
  };
})(window.R = window.R || {});
