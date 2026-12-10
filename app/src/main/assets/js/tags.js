// Editing a song's tags and artwork. Not built yet: writing tags into MP3, FLAC and M4A files needs a tag library (see docs/ROADMAP.md).
(function (R) {
  // folder: true for a folder, whose tags (artist, album, artwork) apply to every song in it.
  function edit(folder) {
    R.ui.alert('Edit tags & artwork', folder === true
      ? 'Coming soon: setting the artist, album and artwork for every song in this folder at once, saved into the files themselves.'
      : 'Coming soon: editing the title, artist, album, track number and artwork, saved into the file itself.');
  }
  R.tags = { edit };
})(window.R = window.R || {});
