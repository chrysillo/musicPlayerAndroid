// Time text for the player (pure; tested in app/src/test/js).
(function (R) {
  // 75_000 → "1:15"; an hour or more → "1:02:03". Negative, NaN or missing → "0:00".
  function time(ms) {
    const total = Math.floor((Number(ms) > 0 ? Number(ms) : 0) / 1000);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = String(total % 60).padStart(2, '0');
    return h > 0 ? h + ':' + String(m).padStart(2, '0') + ':' + s : m + ':' + s;
  }
  R.format = { time };
})(typeof module === 'object' ? module.exports : (window.R = window.R || {}));
