// Now playing: the full screen (cover full width, a faint glow of it behind, controls, up next), the mini
// player and the tabs.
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

  // The mini player shows under every screen but Now playing; the tabs under all but Now playing (which
  // closes with its down arrow, a swipe down or Back), the chooser, the tag editor and the equaliser.
  function layout() {
    const screen = R.ui.screen();
    $('mini').hidden = !has || ['playing', 'tags', 'eq'].includes(screen);
    $('tab-playing').hidden = !has;
    $('tabs').hidden = ['playing', 'chooser', 'tags', 'eq'].includes(screen);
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
    if (R.queue && R.queue.playing) R.queue.playing(s.wants);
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
      paintSeek();
      $('np-pos').textContent = R.format.time(s.pos);
    }
    $('np-dur').textContent = R.format.time(dur);
    $('mini-progress').style.width = (frac * 100).toFixed(2) + '%';
    if (R.queue) R.queue.progress(s.pos, dur);
  };

  // The played part of the seek bar.
  function paintSeek() {
    const seek = $('seek');
    seek.style.setProperty('--p', (seek.value / 10) + '%');
  }

  // Where music is playing, named only when it's a Bluetooth device: the phone's own speaker and wired
  // headphones go without saying.
  window.onOutput = function (label, bluetooth) {
    $('np-output').hidden = !bluetooth;
    $('np-output-name').textContent = bluetooth ? label : '';
  };

  // The next track in play order, for the card at the bottom of Now playing; null hides it.
  function upNext(it) {
    $('np-upnext').hidden = !it;
    if (!it) return;
    const title = it.title || 'Track';
    const artist = it.artist && it.artist.toLowerCase() !== title.toLowerCase() ? it.artist : '';
    $('np-upnext-name').textContent = artist ? title + ' · ' + artist : title;
    const box = $('np-upnext-art');
    if (box.dataset.id === it.id) return;
    const fresh = R.ui.art(it.id, 'note');
    fresh.id = 'np-upnext-art';
    fresh.dataset.id = it.id;
    box.replaceWith(fresh);
  }

  // The equaliser button carries a dot while a preset other than Original is on.
  function eqDot() {
    const preset = R.eq ? R.eq.preset() : 'Original';
    $('np-eq-dot').hidden = !preset || preset === 'Original';
    $('np-eq').setAttribute('aria-label', 'Equaliser: ' + (preset || 'Original'));
  }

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
      // Coming back from the equaliser keeps where it was opened from.
      if (e.detail === 'playing' && last !== 'playing' && last !== 'eq') from = last === 'chooser' || last === 'settings' ? 'library' : last;
      last = e.detail;
    });
    swipeDown();
    document.addEventListener('screen', layout);
    document.addEventListener('eq', eqDot);
    eqDot();
    $('np-close').addEventListener('click', () => R.ui.show(from));
    $('np-eq').addEventListener('click', () => R.eq.open('playing'));
    $('np-upnext').addEventListener('click', () => R.ui.show('queue'));
    $('mini').addEventListener('click', (e) => {
      if (e.target.closest('button')) return;
      // From the library it opens the queue; elsewhere, Now playing.
      R.ui.show(miniTarget(R.ui.screen()));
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
      paintSeek();
      $('np-pos').textContent = R.format.time((seek.value / 1000) * dur);
    });
    seek.addEventListener('change', () => {
      dragging = false;
      if (dur > 0) Android.seek((seek.value / 1000) * dur);
    });
  }

  // Where tapping the mini player goes: the queue from the library, otherwise Now playing.
  function miniTarget(screen) { return screen === 'library' ? 'queue' : 'playing'; }

  R.player = { init, upNext, miniTarget, from: () => from };
})(window.R = window.R || {});
