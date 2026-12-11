// The equaliser screen, opened from Settings and from Now playing: presets (Original is no EQ), ten
// band sliders and a preamp, which make a Custom curve that's remembered. Changes apply as you go.
(function (R) {
  const { $, el } = R.ui;
  let cfg = null;
  let timer = 0;

  const label = (hz) => (hz >= 1000 ? hz / 1000 + 'k' : String(hz));
  const db = (v) => (v > 0 ? '+' : '') + (Math.round(v * 2) / 2) + ' dB';

  function send() {
    clearTimeout(timer);
    if (cfg.preset === 'Custom') {
      try { localStorage.setItem('eqCustom', JSON.stringify({ gains: cfg.gains, preamp: cfg.preamp })); } catch (e) { /* not kept */ }
    }
    timer = setTimeout(() => Android.setEq(true, cfg.preset, cfg.preamp, cfg.gains.join(',')), 60);
  }

  // The curve over the sliders: each band's gain, +max at the top, -max at the bottom.
  function curve() {
    const n = cfg.gains.length;
    const pts = cfg.gains.map((g, i) => {
      const x = n > 1 ? 12 + (i * 316) / (n - 1) : 170;
      const y = 60 - (g / cfg.max) * 54;
      return x.toFixed(1) + ',' + y.toFixed(1);
    });
    $('eq-line').setAttribute('points', pts.join(' '));
  }

  function render() {
    curve();
    document.dispatchEvent(new CustomEvent('eq'));
    document.querySelectorAll('#eq-presets button').forEach((b) => b.classList.toggle('on', b.dataset.name === cfg.preset));
    document.querySelectorAll('#eq-bands input').forEach((i, n) => {
      i.value = cfg.gains[n];
      i.parentElement.querySelector('.eq-val').textContent = (cfg.gains[n] > 0 ? '+' : '') + Math.round(cfg.gains[n]);
    });
    $('eq-preamp').value = cfg.preamp;
    $('eq-preamp-val').textContent = db(cfg.preamp);
  }

  function init() {
    try { cfg = JSON.parse(Android.eq()); } catch (e) { return; }
    const presets = $('eq-presets');
    cfg.presets.concat([{ name: 'Custom' }]).forEach((p) => {
      const b = el('button', 'chip', p.name);
      b.dataset.name = p.name;
      b.addEventListener('click', () => {
        if (p.gains) { cfg.gains = p.gains.slice(); cfg.preamp = p.preamp; }
        else {
          // Custom: the curve made last time, if there is one.
          try {
            const c = JSON.parse(localStorage.getItem('eqCustom'));
            if (c && c.gains && c.gains.length === cfg.gains.length) { cfg.gains = c.gains.slice(); cfg.preamp = c.preamp; }
          } catch (e) { /* keep the sliders as they are */ }
        }
        cfg.preset = p.name;
        render();
        send();
      });
      presets.appendChild(b);
    });
    const bands = $('eq-bands');
    cfg.bands.forEach((hz, n) => {
      const col = el('label', 'eq-band');
      col.appendChild(el('span', 'eq-val muted'));
      const input = document.createElement('input');
      input.type = 'range';
      input.min = -cfg.max;
      input.max = cfg.max;
      input.step = 0.5;
      input.setAttribute('aria-label', label(hz) + 'Hz');
      input.addEventListener('input', () => {
        cfg.gains[n] = Number(input.value);
        cfg.preset = 'Custom';
        render();
        send();
      });
      col.appendChild(input);
      col.appendChild(el('span', 'eq-hz muted', label(hz)));
      bands.appendChild(col);
    });
    $('eq-preamp').addEventListener('input', () => {
      cfg.preamp = Number($('eq-preamp').value);
      cfg.preset = 'Custom';
      render();
      send();
    });
    $('eq-reset').addEventListener('click', () => {
      cfg.gains = cfg.gains.map(() => 0);
      cfg.preamp = 0;
      cfg.preset = 'Original';
      render();
      send();
    });
    // Saved before this version with the switch off: that's Original now.
    if (!cfg.on) { cfg.gains = cfg.gains.map(() => 0); cfg.preamp = 0; cfg.preset = 'Original'; }
    // A preset that no longer exists keeps its curve, as Custom.
    if (!cfg.presets.some((p) => p.name === cfg.preset)) cfg.preset = 'Custom';
    render();
  }

  // Back returns where it was opened from.
  let from = 'settings';
  function open(origin) {
    from = origin || 'settings';
    R.ui.show('eq');
  }

  init();
  R.eq = { open, back: () => R.ui.show(from), preset: () => (cfg ? cfg.preset : 'Original') };
  if (cfg) document.dispatchEvent(new CustomEvent('eq'));
})(window.R = window.R || {});
