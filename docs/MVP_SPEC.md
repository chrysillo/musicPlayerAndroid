# Music Player — MVP specification

An offline music player for Android that plays local files organised by folder, with a play queue, a notification, Bluetooth controls and Android Auto.

## 1. Scope

In scope:
- Playing local audio files in **MP3, FLAC and M4A**.
- A library browsed **by folder**, starting from one or more folders the user picks.
- A play queue.
- Playback in the background, with a media notification and lock-screen controls.
- Bluetooth output and controls (AVRCP).
- Android Auto browsing and playback.

Out of scope for the MVP:
- Playlist files other than the app's own M3U playlists (PLS, importing others). "M4A" always means audio files.
- Streaming and network sources.
- Tag editing.
- An equaliser.

## 2. Architecture

- **Build:** Kotlin 2.5.0, Gradle 9.9.4, Android Gradle plugin 9.5.3, compileSdk and targetSdk 37, minSdk 26, JVM 17 (built with JDK 21). These are the latest stable versions, so the app keeps up with new Android releases.
- **UI:** a WebView page (`app/src/main/assets`) with a JS bridge, the same pattern as the other projects. Colours are defined only in `design/theme.json`, which `:app:generateTheme` turns into `theme.css` and `colors.xml`.
- **Playback:** AndroidX Media3 (`media3-exoplayer` and `media3-session`) is the only third-party dependency.
  - `PlaybackService` is a `MediaLibraryService` that owns **one** `ExoPlayer` and one `MediaLibrarySession`.
  - The phone UI (through a `MediaController`), the notification, Bluetooth AVRCP and Android Auto all control that same player.
  - So the queue, position and play/pause state don't change when audio moves between outputs.
- **Library:**
  - The library comes from Android's media library (MediaStore) with the Music and audio permission, so there's no system folder picker. The user chooses the music folder in Settings with the app's own chooser, which starts at the storage volumes (phone, SD card). (Changed from the Storage Access Framework after testing: its picker can't use the top of a volume and was awkward to use.)
  - `LibraryTree` (pure Kotlin) builds the browse tree that the phone UI and Android Auto both use.
- **Queue:**
  - The queue is the player's playlist.
  - `QueueStore` saves the queue (URIs, current index and position) to app storage, so it can be restored after the process is killed. Restoring it never starts playback.
- **Pure, unit-tested code:** `LibraryTree`, `Formats` (file type and codec support), and the queue's serialisation.

## 3. Milestones

| Milestone | Contents |
|---|---|
| M1 | Folder picker, folder browsing, playing a single file, play/pause/seek |
| M2 | Queue (play folder, play next, add to queue, reorder, remove), restoring the queue, notification and lock screen |
| M3 | Android Auto: browse tree, now playing, artwork |
| M4 | Bluetooth and output routing, buffering safeguards, format hardening (sections 5–7) |

## 4. Android Auto presentation

**Feasibility finding.** A media app on Android Auto doesn't draw its own screens. The host (the Android Auto app on the phone and the head unit) renders the browse lists and the now-playing screen from the app's `MediaLibrarySession`.

The app can't decide whether it appears full screen or in a smaller card. On wide or split-screen head units, that's up to the host's layout and the head unit's display. The user can usually expand the media card from the host's own UI.

Because of that, the app **can't offer its own toggle between a standard and a full-screen view**. This limitation is recorded in the README under Known debt.

The closest supported options, all of which make the most of the space the host gives:
- **Content-style hints** (`DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE_HINT` / `_PLAYABLE_HINT`): screens of folders are grids, screens of tracks are lists; a folder's own tracks sit behind a "Songs" tile so no screen mixes the two (see ANDROID_AUTO_DESIGN.md).
- **Large artwork.** Artwork is served at full resolution through a ContentProvider. The provider isn't exported, and Android Auto gets access through per-URI grants.
- **Custom now-playing commands** (`CommandButton` / custom layout), for example shuffle and repeat.
- **Search** (`onSearch`), so the user can find tracks without scrolling deep lists.
- **Folders open when tapped.** Folders are browsable but not playable. Each folder starts with a "Play all" row, and every folder and track row has an **Add to queue** custom browse action.

Also host-controlled, so not possible: removing the arrow on folder rows, per-item buttons (such as remove) in Android Auto's queue view, and the mockups' side-by-side layout with Folders / Queue / Now playing tabs.

Design constraints for car mockups are in [ANDROID_AUTO_DESIGN.md](ANDROID_AUTO_DESIGN.md).

All of these are templated. Android Auto's driver-distraction limits on list length, browse depth and text apply automatically.

**Future investigation, not MVP:** the Car App Library media templates. They give more control over layout, but they're restricted to approved apps.

**Testing:**
- The Desktop Head Unit (DHU), in its default and wide or multi-display configurations.
- At least one real head unit, with both a USB and a wireless connection.

## 5. Bluetooth and output routing

Bluetooth is treated as part of the playback experience, not only as an audio output.

| Event | Behaviour |
|---|---|
| A BT device connects | No automatic playback. The UI shows a "Playing on <device>" chip once audio goes to it. |
| A BT device disconnects | Playback **pauses** (`setHandleAudioBecomingNoisy(true)`), and the queue and position are kept. |
| A BT device reconnects after a drop | Playback stays paused until the user, or the car, sends play. |
| Play, next or previous from the car or headset (AVRCP) | Carried out. These are explicit commands. |
| Android Auto connects | Android Auto may send play itself (host behaviour). The app doesn't start playback on its own. |
| Output moves (speaker, BT, Android Auto) | The same player continues, so the queue, position and state stay the same. |
| Another app takes audio focus | Handled through Media3 audio focus (`setAudioAttributes(USAGE_MEDIA, handleAudioFocus = true)`): pause or duck, as Media3 decides. |

- `OutputRoutes` uses `AudioManager.registerAudioDeviceCallback` **only to show feedback in the UI**. It never starts, stops or seeks playback.
- Permissions: the device name comes from `AudioDeviceInfo.productName`, so `BLUETOOTH_CONNECT` isn't needed. Add it only if a later feature needs Bluetooth APIs.

## 6. Buffering and playback reliability

- **Buffer sizes:** `DefaultLoadControl.Builder().setBufferDurationsMs(min = 60_000, max = 180_000, bufferForPlayback = 1_000, bufferForPlaybackAfterRebuffer = 5_000)`.
  - The files are local, but an SD card can stall for seconds, so these keep starting and seeking fast while holding one to three minutes of audio ahead.
  - Tune the values on real devices.
  - Memory budget: about 40 MB for the target buffer (`setTargetBufferBytes`), because FLAC at high resolution is large.
- **Preloading and gaps:** the whole queue is in the player's playlist, so ExoPlayer prepares the next item ahead of time and plays MP3 and AAC gaplessly where the encoder delay and padding are tagged.
- **Next song:** once the current song has enough, the first 10 s of the next are read too (`PreloadConfiguration`), so Next doesn't wait for the card.
- **SD card contention:** covers, tags and file details are read, and tags saved, one file at a time, and wait while the player is short of audio (`CardReads`).
- **Crossfade:** off by default. It blends inside the same player from audio already read ahead, rather than with a second player, which would read two files from the card at once. Up to 8 s of silence at the end of a song is skipped, so the blend is heard. While it's on, everything plays at 44.1 kHz stereo, since a change of sample rate would close and reopen the audio output mid-blend. With it off, each song plays at its own rate.
- **Equaliser:** last in the audio path, after the crossfade, which takes audio in several times faster than it plays near the end of a song.
- **Build:** judge playback on the `daily` build. Android runs a debug build's audio work several times slower.
- **Screen off:** `setWakeMode(C.WAKE_MODE_LOCAL)`. The player runs in the foreground service, so it isn't throttled.
- **Main thread:** no library scanning or artwork decoding on the player's thread or the main thread while playing.
- **What the app can't fix:** stutter in the Bluetooth link itself (radio interference, codec bitrate, the head unit's own buffer) happens after the audio leaves the app. The spec records this as Known debt and tests for it, rather than claiming to fix it.

**Test matrix:**

| Output | Scenario |
|---|---|
| Car BT | Several hours of driving playback; another device's Bluetooth nearby; a phone call interrupting playback |
| Android Auto (USB and wireless) | The same |
| Earbuds | Walking out of range and back in; screen off for over 1 hour |
| Phone speaker | Seeking, skipping quickly, large FLAC files |

## 7. Audio formats

| Format | Support |
|---|---|
| MP3 | Media3 `Mp3Extractor` with the platform decoder |
| FLAC | Media3 `FlacExtractor` with the platform FLAC decoder |
| M4A (AAC) | Media3 `Mp4Extractor` with the platform AAC decoder: AAC-LC, HE-AAC and HE-AACv2 |
| M4A (ALAC) | Plays where the device has an ALAC decoder (most devices on API 29+); otherwise treated as unsupported |

- **Metadata and artwork:** read through Media3 `MetadataRetriever` (ID3, Vorbis comments, MP4 `ilst`), including embedded pictures. If there are no tags, fall back to the file name. If there's no artwork, use `cover.jpg` or `folder.jpg` from the same folder.
- **Unsupported or corrupt files:**
  - On a `PlaybackException`, the player skips to the next track and shows a toast through the bridge ("Can't play <name>: unsupported format").
  - The track is marked unplayable in the library.
  - If every track in the queue fails, playback stops in a paused state. It never loops through errors.

## 8. Acceptance criteria

- [ ] Pick a music folder; it's remembered after a restart.
- [ ] Browse folders and play a track.
- [ ] Play, pause, seek, next and previous from the app, the notification and the lock screen.
- [ ] Queue: play a folder, play next, add to queue, reorder, remove.
- [ ] The queue and position are restored after the process is killed, without auto-playing.
- [ ] Android Auto: browse folders, play, and see now playing with artwork.
- [ ] Investigate and implement full-screen Android Auto presentation where the host supports it, with the limitation documented (section 4).
- [ ] Verify Android Auto behaviour on compatible head units.
- [ ] Handle Bluetooth connections and disconnections gracefully.
- [ ] Handle audio output route changes without unexpected playback interruptions.
- [ ] Implement appropriate audio buffering safeguards.
- [ ] Test playback stability over Bluetooth.
- [ ] Support M4A audio files.
- [ ] Handle unsupported audio codecs and files gracefully.

## 9. Open questions

- Whether the Car App Library media templates become available to this app.
