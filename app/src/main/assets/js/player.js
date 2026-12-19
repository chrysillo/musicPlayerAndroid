// Now playing: the full screen (cover full width, a faint glow of it behind, controls, up next), the
// progress line in Library and Queue, the playback bar in Queue, and the tabs.
(function (R) {
  const { $ } = R.ui;
  let dur = 0;
  let dragging = false;
  let has = false;
  let artId = null;
  let track = null;

  const artUrl = (id) => R.ui.artUrl(id);

  // The cover, fetched again only when the track changes; a track without one gets the fallback
  // picture in the same place, so nothing moves.
  function setArt(id, force) {
    if (id === artId && !force) return;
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

  // The progress line shows only in Library and Queue, with the playback bar under it in Queue; the tabs under all but Now playing (which
  // closes with its down arrow, a swipe down or Back), the chooser, the tag editor and the equaliser.
  function layout() {
    const screen = R.ui.screen();
    $('mini').hidden = !has || !['library', 'queue'].includes(screen);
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
    track = s.id ? { id: s.id, name: artist ? artist + ' – ' + title : title } : null;
    $('s-playing').classList.toggle('buffering', s.buffering);
    // Shows the pause button while playback is wanted, so a moment of buffering doesn't flicker it.
    const icon = s.wants ? '#i-pause' : '#i-play';
    $('np-play-icon').setAttribute('href', icon);
    $('np-play').setAttribute('aria-label', s.wants ? 'Pause' : 'Play');
    $('mini-play-icon').setAttribute('href', icon);
    $('mini-play').setAttribute('aria-label', s.wants ? 'Pause' : 'Play');
    $('mini-next').disabled = !s.canNext;
    if (R.queue && R.queue.playing) R.queue.playing(s.wants);
    if (R.library && R.library.playing) R.library.playing(s.id, s.wants);
    $('np-next').disabled = !s.canNext;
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

  // ---- Sleep timer: counts down in the player, so it carries on with the app closed ----

  function sleepState() {
    try { return JSON.parse(Android.sleep()); } catch (e) { return { end: 0, finish: false }; }
  }

  function sleepLeft(st) {
    if (st.end === -1) return 'Stops after this song';
    const min = Math.max(1, Math.ceil((st.end - Date.now()) / 60000));
    return min + ' min left';
  }

  // A slider from 5 to 60 minutes in steps of 5, starting at the last time used.
  function openSleep() {
    const st = sleepState();
    const on = st.end !== 0;
    const { el } = R.ui;
    const items = [{ label: 'Start', icon: 'moon', run: () => { localStorage.sleepMin = slider.value; Android.setSleep(+slider.value); R.ui.snack('Sleep timer set for ' + slider.value + ' min'); } }];
    if (on) items.push({ label: 'Turn off', icon: 'close', run: () => { Android.setSleep(0); R.ui.snack('Sleep timer off'); } });
    // The sheet it was opened from may still be sliding away, so add to this one, not the first found.
    const box = R.ui.sheet(on ? 'Sleep timer · ' + sleepLeft(st) : 'Sleep timer', items);
    const first = box.querySelector('.sheet-item');

    const pick = el('div', 'sleep-pick');
    const value = el('b', 'sleep-value');
    const slider = el('input', 'seek');
    slider.type = 'range';
    slider.min = 5;
    slider.max = 60;
    slider.step = 5;
    slider.value = Math.min(+localStorage.sleepMin || 30, 60);
    slider.setAttribute('aria-label', 'Minutes');
    const paint = () => {
      const m = +slider.value;
      value.textContent = m < 60 ? m + ' min' : Math.floor(m / 60) + ' h' + (m % 60 ? ' ' + (m % 60) + ' min' : '');
      slider.style.setProperty('--p', ((m - 5) / 55 * 100) + '%');
    };
    slider.addEventListener('input', paint);
    paint();
    pick.appendChild(value);
    pick.appendChild(slider);
    box.insertBefore(pick, first);

    const row = el('label', 'sheet-item sheet-check');
    const check = el('input');
    check.type = 'checkbox';
    check.checked = st.finish;
    check.addEventListener('change', () => Android.setSleepFinish(check.checked));
    row.appendChild(check);
    row.appendChild(el('span', null, 'Play last song till the end'));
    box.insertBefore(row, first);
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
      // Coming back from the equaliser or the tag editor keeps where it was opened from.
      if (e.detail === 'playing' && last !== 'playing' && last !== 'eq' && last !== 'tags') from = last === 'chooser' || last === 'settings' ? 'library' : last;
      last = e.detail;
    });
    swipeDown();
    document.addEventListener('screen', layout);
    $('np-close').addEventListener('click', () => R.ui.show(from));
    $('np-more').addEventListener('click', () => {
      if (!track) return;
      const it = track;
      const preset = (R.eq && R.eq.preset()) || 'Original';
      R.ui.sheet(it.name, [
        { label: R.player.sleepLabel(), icon: 'moon', run: openSleep },
        { label: preset === 'Original' ? 'Equaliser' : 'Equaliser · ' + preset, icon: 'sliders', run: () => R.eq.open('playing') },
        { label: 'Add to playlist', icon: 'list', run: () => R.playlists.addTo(it.id, it.name) },
        { label: 'Edit tags & artwork', icon: 'edit', run: () => R.tags.edit({ id: it.id, name: it.name }) },
        { label: 'Rename file', icon: 'edit', run: () => R.library.renameFile(it) },
        { label: 'File details', icon: 'info', run: () => R.library.fileDetails(it) },
        { label: 'Delete file', icon: 'close', danger: true, run: () => R.tags.remove({ id: it.id, name: it.name }) }
      ]);
    });
    $('mini-row').addEventListener('click', (e) => { if (!e.target.closest('button')) R.ui.show('playing'); });
    $('mini-play').addEventListener('click', () => Android.toggle());
    $('mini-next').addEventListener('click', () => Android.next());
    $('np-upnext').addEventListener('click', () => R.ui.show('queue'));
    $('np-play').addEventListener('click', () => Android.toggle());
    $('np-next').addEventListener('click', () => Android.next());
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

  // After tags were saved: the cover shown is fetched again.
  function refreshArt() { if (artId) setArt(artId, true); }

  R.player = { init, refreshArt, upNext, from: () => from, openSleep, sleepLabel: () => { const st = sleepState(); return st.end !== 0 ? 'Sleep timer · ' + sleepLeft(st) : 'Sleep timer'; } };
})(window.R = window.R || {});
