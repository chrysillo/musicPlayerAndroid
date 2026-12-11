# Music Player (Android)

Plays the music on your phone and SD card by folder: choose your music folder in Settings, browse it, and build a play queue. Playback continues in the background with a notification and lock-screen controls, over Bluetooth and on Android Auto. Supports MP3, FLAC and M4A. The full specification is in [docs/MVP_SPEC.md](docs/MVP_SPEC.md).

## Running it
1. Open this folder in Android Studio and let Gradle sync.
2. Set **Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK** to JDK 21 (e.g. `jbr-21`).
3. Turn on USB debugging on the phone, plug it in, and press ▶.

From a terminal: `./gradlew assembleDebug lint test`, with `JAVA_HOME` pointing at a JDK 21. `test` runs the Kotlin unit tests and, when Node is installed, the JS tests in `app/src/test/js`.

Android Auto: in the Android Auto app, turn on developer mode and start the head unit server, then run `desktop-head-unit` from the SDK's `extras/google/auto` folder.

## How it's built
Built with the latest stable tools: Gradle 9.9.4, Android Gradle plugin 9.5.3 (which compiles Kotlin itself, at Kotlin 2.5.0), compile and target SDK 37 (Android 17), min SDK 26. These are newer than the other projects because Media3 1.11 needs Kotlin 2.2 or later.

The third-party dependencies are AndroidX Media3 1.11.1 (`media3-exoplayer` and `media3-session`), needed for the Android Auto, Bluetooth (AVRCP) and notification controls, which all go through one media session; and jaudiotagger 3.0.1 (LGPL), for writing tags and artwork into MP3, FLAC and M4A files. Its desktop-only parts are excluded in `app/proguard-rules.pro`. JUnit is used for tests. The UI is a WebView page, and all audio and file work is native.

| File | Role |
|---|---|
| `app/src/main/assets/index.html`, `css/app.css`, `fonts/` | Library, queue, settings, equaliser and Now playing screens, the mini player and tabs. Inter Tight is bundled (`fonts/OFL.txt`, SIL Open Font License), since the page loads only the app's own files |
| `assets/js/library.js`, `queue.js`, `player.js`, `ui.js`, `app.js` | Folder browsing (with no music folder chosen, a Choose music folder button that opens the same chooser as Settings; a path under the title, and Play all and Add to queue for the open folder; folders (artwork with a folder badge, tap to go in) and tracks in labelled sections; tap a track to play its folder from there; a track's ⋮, or holding any row, for play all, play next, add to queue and edit tags (a folder means everything in it and its subfolders); 🔍 searches inside the music folder: folders by name (a result opens with Back walking up through its parents), then songs by title, artist, album or file name (tap plays its folder from there); ⚙ opens Settings); the queue (in play order, so shuffled while shuffle is on; played tracks dimmed, the playing one on a card with its progress, then the rest with artist and length; tracks and time left; tap to jump, ✕ to remove on every row, drag the grip beside ✕ or hold and drag to move (shuffle off), hold and let go for a menu (play now, remove, edit tags, delete file)); Now playing (the cover full width with a faint glow of it behind; over it a down arrow, the Bluetooth device's name only while playing on Bluetooth, an equaliser button with a dot while a preset is on, and the queue; title, seek bar, controls, and an Up next card that opens the queue; closes with the arrow, Back or a swipe down), the mini player under Library and Queue (tap it for Now playing) and the Library / Playing / Queue tabs; DOM helpers, sheet, alert, hold-to-open and snackbar; start-up and Back |
| `assets/js/theme.js`, `assets/js/settings.js` | The colour theme and light or dark, set on `<html>` before the page draws. Settings: the music folders, Refresh library, the equaliser row, the theme picker (a swatch per theme, then Dark / Light), and the app's own folder chooser: Phone and SD card first, then folders that hold music, with track counts. Any level can be used, a whole SD card included |
| Artwork in the page | Images at `https://art.invalid/<media id>` are answered in `MainActivity.shouldInterceptRequest` from `ArtworkProvider`; nothing goes to the network |
| `assets/js/tags.js`, `TagEditor.kt`, `TagSession.kt`, `ArtSize.kt` | The tag editor: title, artist, album, album artist, year, genre and the picture for a song, or the shared ones for every song in a folder. jaudiotagger edits a copy in the cache, which is written back through MediaStore after Android's "Allow … to modify" prompt (`createWriteRequest`), then the files are rescanned. `TagSession` does this work on its own thread; an edit or deletion waiting on Android's prompt survives the activity being recreated. Pictures are scaled to fit 1000 px, as JPEG. Genres are written as words. A folder edit shows "Saving n of total" and takes a few seconds per large file, as each is copied, edited and written back whole; closing the app mid-save leaves the rest unchanged. "Find online" (`OnlineArt.kt`, `CoverQuery.kt`) works only on Wi-Fi: it searches MusicBrainz by album and artist (or the song title when there's no album), shows the Cover Art Archive's covers, previews one, and puts it in the editor; it's written only on Save. Only the searched artist, album or title is sent, with a generic user agent |
| `assets/js/format.js` | Pure, tested: time text |
| `Eq.kt`, `EqProcessor.kt`, `assets/js/eq.js` | The equaliser: 10 peaking filters an octave wide (31 Hz to 16 kHz, ±12 dB) and a preamp, with presets: Original (no EQ), Bass, Vocal and Metal, plus a Custom curve kept on the page, and Reset to original (pure, tested). `EqProcessor` runs it in the player's audio path (16-bit or float PCM, never clipping), so it applies on the phone, in the car and over Bluetooth. The equaliser has its own screen, opened from Settings or Now playing (the curve over ten vertical sliders). It writes the "eq" preferences and the service follows them straight away |
| `design/theme.json` | The only place colours are defined: six themes after editor themes (Ayu Mirage, Signal, Gruvbox, Nord, Rosé Pine, Dracula), each with a dark set and, except Dracula, a light one, all with the same tokens. `:app:generateTheme` turns it into `theme.css` (one block per theme and mode, picked by `data-palette` and `data-theme` on `<html>`), `themes.js` (the picker's list) and `colors.xml` (the default theme's, for the window before the page loads and the accent Android Auto shows; Android Auto can't follow a theme picked in the app). The theme and mode are kept in the "ui" preferences, mode following the phone until chosen; the page sends the theme's backgrounds so the window and system bars match |
| `MainActivity.kt` | Hosts the WebView (navigation limited to bundled assets), the JS bridge and the folder picker. Connects to the service through a `MediaBrowser`, so the page browses the same tree as Android Auto |
| `PlaybackService.kt` | `MediaLibraryService`: one `ExoPlayer` (buffering, wake mode, pause on disconnect, audio focus) and the session used by the app, the notification, Bluetooth and Android Auto. Serves the browse tree and search, turns ids into playable items (a folder becomes its tracks), skips files that fail (to the next track in play order, stopping at the end unless repeating; `Skip.kt`, pure and tested) and marks them "Can't play this file" until a refresh, adds shuffle and repeat buttons to the notification and Android Auto, saves and restores the queue |
| `Library.kt` | The music library from Android's media library (MediaStore): reads every MP3, FLAC and M4A once per run (or Refresh) into a `LibraryIndex`, and turns it into media items with tags. Keeps the chosen music folders (paths). The top level, in the app and on Android Auto, is the chosen folder's contents; several folders, or none chosen, list them or the storage volumes |
| `LibraryIndex.kt` | Pure, unit-tested: tracks by volume and folder, all tracks below a folder in browsing order, folder track counts, search by title, artist, album or file name |
| `ArtworkProvider.kt`, `Covers.kt` | Artwork for Android Auto's lists: a track's picture (its own or its album's, from Android's thumbnail), and for a folder its first track's (cached in `cache/art`). Not exported; each connecting controller gets a read grant |
| `QueueStore.kt` | Saves the queue to `files/queue.txt` (written beside and renamed). The service gathers saves up and writes them off the main thread; on start it restores the queue from the saved titles at once and fills in tags from the library in the background |
| `OutputRoutes.kt` | Audio device callback: the current output; Now playing names it only when it's Bluetooth |
| `SearchPaths.kt` | Pure, unit-tested: where a search result sits (the folders to open to reach it, and the path shown) |
| `MediaIds.kt`, `Formats.kt`, `QueueState.kt`, `Outputs.kt`, `Modes.kt`, `Shuffle.kt`, `Buffering.kt` | Pure Kotlin, unit-tested: media ids and natural sort; which files are tracks; the saved queue's format; the output label; the repeat cycle; a fresh shuffle order (playing track first) each time shuffle is switched on (shuffle and repeat are kept between launches); the buffer settings |

### Bridge
- JS to native: `ready()`, `access()` (`granted`, `ask` or `settings`), `requestAccess()`, `folders()` (returns `[{ id, path, name }]`), `chooserFolders(path)` (`""` for the volumes; returns `[{ path, name, count }]`), `setFolder(path, replace)`, `removeFolder(path)`, `refresh()`, `browse(id)`, `playFrom(folderId, trackId)`, `play(id)`, `playNext(id)`, `enqueue(id)`, `jump(i)`, `move(from, to)`, `removeAt(i)`, `search(query)` (answers `onSearch(query, [{ id, name, where, count, chain }], [{ id, name, sub, folder, where, bad }])`), `refreshQueue()`, `tagsOf(id)`, `pickArtwork()` (answers `onArtPicked(preview)`), `saveTags(id, json)` (answers `onTagsSaved(ok)`), `deleteFile(id)` (answers `onDeleted(id)`; the file goes to Android's trash), `eq()`, `setEq(on, preset, preamp, gains)`, `theme()`, `setTheme(mode)`, `palette()` (`""` for the default), `setPalette(id, bgDark, bgLight)` (`bgLight` `""` for a dark-only theme), `onWifi()`, `findArtwork(artist, album, title)` (answers `onArtResults(list, message)`), `useOnlineArtwork(id)` (answers `onArtPicked(preview)`), `clearQueue()`, `toggle()`, `shuffle()`, `repeat()` (off → all → one), `next()`, `prev()`, `seek(ms)`.
- Native to JS: `onBrowse(id, [{ id, name, sub, folder, bad }], ok, isRoot)` (`sub`: the artist) (`bad`: failed to play this run), `onFolders()`, `onState({ has, playing, wants, buffering, title, artist, pos, dur, index, canNext, shuffle, repeat })` (`repeat` is `off`, `all` or `one`), `onQueue([{ i, id, title, artist, dur }], index, shuffled)` (in play order; `i` is the real position), `onOutput(label, bluetooth)`, `onToast(message)`.
- Ids are `root`, `d:<folder path>` or `t:<MediaStore URI>`. Every id, path and index is checked before use.

### Permissions
`READ_MEDIA_AUDIO` (`READ_EXTERNAL_STORAGE` on Android 12 and lower), asked for from the library's first screen; without it the app shows a button to allow it, or to open its settings once Android won't ask again. `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `WAKE_LOCK`. `INTERNET` and `ACCESS_NETWORK_STATE`, only for finding covers online when asked, and only on Wi-Fi. Media notifications need no `POST_NOTIFICATIONS`, and the device name comes from `AudioDeviceInfo`, so there's no `BLUETOOTH_CONNECT`.

- Only the launcher activity and `PlaybackService` are exported; `ArtworkProvider` is reached through grants (Android Auto and Bluetooth controllers need the service). Only this app, the system's controllers (notification, Bluetooth, Android Auto) and apps that may read audio themselves can list the library, add to the queue by id or search, and get artwork; any other app gets the playback controls only.
- Nothing is backed up: the chosen folders and saved queue are paths and media ids on this phone.
- Release builds are shrunk with R8.

## Priorities
These are held to the highest bar:
- Playback continuity (`PlaybackService`, the buffering settings, output routing).
- The queue and its restore (`QueueStore`).
- The Android Auto browse tree (`Library.children` and `PlaybackService.Callback`).
- Never starting playback unexpectedly.

## Known debt
- Android Auto decides whether the app is shown full screen or in a smaller card, so the app can't offer a full-screen toggle (spec section 4).
- Stutter in the Bluetooth link itself (radio, codec, the head unit's buffer) is outside the app's control. It's covered by testing, not code.
- ALAC in M4A plays only where the device has a decoder.
- Only files in Android's media library show up: a folder with a `.nomedia` file is skipped, and a newly copied file appears once Android has scanned it (Refresh picks it up).
- Folder cover images (`cover.jpg`) aren't used: reading images would need another permission, so a folder shows its first track's picture.
- Nothing has been tested on a phone, the DHU or a car yet.

## Status
**v0.1:** folder library, playback, queue (saved and restored), shuffle and repeat, notification, Bluetooth handling, Android Auto browse and search. Not yet tried on a device. See [docs/ROADMAP.md](docs/ROADMAP.md).
