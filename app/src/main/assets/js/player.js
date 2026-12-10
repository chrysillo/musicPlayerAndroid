// Now playing: the full screen (cover as background, controls), the mini player and the tabs.
(function (R) {
  const { $ } = R.ui;
  let dur = 0;
  let dragging = false;
  let has = false;
  let artId = null;

  const artUrl = (id) => 'https://art.invalid/' + encodeURIComponent(id);

  // The cover, fetched again only when the track changes; a track without one gets the fallback
  // picture in the same place, so nothing moves.
  function setArt(id) {
    if (id === artId) return;
    artId = id;
    const show = (ok) => {
      $('np-art').classList.toggle('has', ok);
      $('mini-art').classList.toggle('has', ok);
      $('np-bg').style.backgroundImage = ok ? 'url("' + artUrl(id) + '")' : '';
      $('s-playing').classList.toggle('has-art', ok);
    };
    show(false);
    if (!id) return;
    const img = $('np-art-img');
    img.onload = () => { if (artId === id) show(true); };
    img.onerror = () => { if (artId === id) show(false); };
    img.src = artUrl(id);
    $('mini-art-img').src = artUrl(id);
  }

  // The mini player shows under every screen but Now playing; the tabs show everywhere but the chooser.
  function layout() {
    const screen = R.ui.screen();
    $('mini').hidden = !has || screen === 'playing' || screen === 'tags';
    $('tab-playing').hidden = !has;
    $('tabs').hidden = screen === 'chooser' || screen === 'tags';
    document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('on', t.dataset.tab === screen));
  }

  window.onState = function (s) {
    has = s.has;
    if (!has && R.ui.screen() === 'playing') R.ui.show('library');
    layout();
    const title = s.title || 'Track';
    // An artist tag that only repeats the title isn't shown twice.
    const artist = s.artist && s.artist.toLowerCase() !== title.toLowerCase() ? s.artist : '';
    $('np-title').textContent = title;
    $('np-sub').textContent = artist;
    $('mini-title').textContent = title;
    $('mini-sub').textContent = artist;
    setArt(s.id);
    $('s-playing').classList.toggle('buffering', s.buffering);
    // Shows the pause button while playback is wanted, so a moment of buffering doesn't flicker it.
    const icon = s.wants ? '#i-pause' : '#i-play';
    $('np-play-icon').setAttribute('href', icon);
    $('mini-play-icon').setAttribute('href', icon);
    $('np-play').setAttribute('aria-label', s.wants ? 'Pause' : 'Play');
    $('mini-play').setAttribute('aria-label', s.wants ? 'Pause' : 'Play');
    $('np-next').disabled = !s.canNext;
    $('mini-next').disabled = !s.canNext;
    $('np-shuffle').classList.toggle('on', s.shuffle);
    $('np-shuffle').setAttribute('aria-pressed', String(s.shuffle));
    $('np-shuffle').setAttribute('aria-label', s.shuffle ? 'Shuffle on' : 'Shuffle off');
    $('np-repeat').classList.toggle('on', s.repeat !== 'off');
    $('np-repeat').setAttribute('aria-pressed', String(s.repeat !== 'off'));
    $('np-repeat').setAttribute('aria-label', 'Repeat ' + s.repeat);
    $('np-repeat-one').hidden = s.repeat !== 'one';
    dur = s.dur;
    const frac = dur > 0 ? s.pos / dur : 0;
    if (!dragging) {
      $('seek').value = Math.round(frac * 1000);
      $('np-pos').textContent = R.format.time(s.pos);
    }
    $('np-dur').textContent = R.format.time(dur);
    $('mini-progress').style.width = (frac * 100).toFixed(2) + '%';
  };

  window.onOutput = function () {}; // the output name isn't shown

  // Where Now playing was opened from, so swiping it down goes back there.
  let from = 'library';

  // Swiping down anywhere but the seek bar and buttons slides the screen away.
  function swipeDown() {
    const scr = $('s-playing');
    let start = null;
    scr.addEventListener('pointerdown', (e) => {
      if (e.target.closest('button, input')) return;
      start = { x: e.clientX, y: e.clientY, id: e.pointerId };
      scr.style.transition = 'none';
    });
    scr.addEventListener('pointermove', (e) => {
      if (!start || e.pointerId !== start.id) return;
      const dy = e.clientY - start.y;
      if (dy > 0 && dy > Math.abs(e.clientX - start.x)) scr.style.transform = 'translateY(' + dy + 'px)';
    });
    const end = (e) => {
      if (!start || e.pointerId !== start.id) return;
      const dy = e.clientY - start.y;
      start = null;
      scr.style.transition = 'transform 180ms ease';
      if (e.type === 'pointerup' && dy > 120) {
        scr.style.transform = 'translateY(100%)';
        setTimeout(() => { R.ui.show(from); scr.style.transition = 'none'; scr.style.transform = ''; }, 180);
      } else {
        scr.style.transform = '';
      }
    };
    scr.addEventListener('pointerup', end);
    scr.addEventListener('pointercancel', end);
  }

  function init() {
    let last = 'library';
    document.addEventListener('screen', (e) => {
      if (e.detail === 'playing' && last !== 'playing') from = last === 'chooser' || last === 'settings' ? 'library' : last;
      last = e.detail;
    });
    swipeDown();
    document.addEventListener('screen', layout);
    $('mini').addEventListener('click', (e) => {
      if (e.target.closest('button')) return;
      R.ui.show('playing');
    });
    $('np-play').addEventListener('click', () => Android.toggle());
    $('mini-play').addEventListener('click', () => Android.toggle());
    $('np-next').addEventListener('click', () => Android.next());
    $('mini-next').addEventListener('click', () => Android.next());
    $('np-prev').addEventListener('click', () => Android.prev());
    $('np-shuffle').addEventListener('click', () => Android.shuffle());
    $('np-repeat').addEventListener('click', () => Android.repeat());
    const seek = $('seek');
    seek.addEventListener('input', () => {
      dragging = true;
      $('np-pos').textContent = R.format.time((seek.value / 1000) * dur);
    });
    seek.addEventListener('change', () => {
      dragging = false;
      if (dur > 0) Android.seek((seek.value / 1000) * dur);
    });
  }

  R.player = { init };
})(window.R = window.R || {});
