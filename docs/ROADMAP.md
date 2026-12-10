# Roadmap

The full specification is in [MVP_SPEC.md](MVP_SPEC.md). Items are removed once they're done and confirmed. M1 (library and playback) and M2 (queue and notification) are done and confirmed. M3 and M4 are built; Android Auto and Bluetooth haven't been tested in the car yet.

## M3: Android Auto
- [ ] Browse folders, play, and see now playing with artwork
- [ ] Full-screen presentation where the host supports it: content-style hints, large artwork, custom commands, search; the host-controlled limitation documented
- [ ] Shuffle and repeat, in the app and as Android Auto buttons
- [ ] Artwork for the browse lists (an artwork provider, `cover.jpg` fallback)
- [ ] Verify on the DHU and on at least one real head unit (USB and wireless)

## M4: Reliability
- [ ] Handle Bluetooth connections and disconnections gracefully (pause on disconnect, no auto-play on connect, a "Playing on" chip)
- [ ] Handle output route changes (speaker, BT, Android Auto) without unexpected interruptions
- [ ] Buffering safeguards (`DefaultLoadControl` durations, a target-bytes budget, wake mode)
- [ ] Test playback stability over Bluetooth (the matrix in spec section 6)
- [ ] Support M4A (AAC; ALAC where the device decodes it), with metadata and embedded artwork
- [ ] Handle unsupported codecs and files gracefully (skip, toast, mark unplayable)

## Next
- [ ] Edit a song's tags and artwork (title, artist, album, track number, picture), written into the file with jaudiotagger (LGPL; MP3, FLAC, M4A). Each save asks Android's permission to modify the file (`MediaStore.createWriteRequest`); afterwards ask Android to rescan it so the library updates. Also for a whole folder at once (artist, album, artwork for every song in it). The menu entry ("Edit tags & artwork", on hold or ⋮, for songs and folders) is already there and shows "coming soon"
- [ ] Change a song's artwork: pick a picture from the phone, or look one up online by artist and album (e.g. the Cover Art Archive via MusicBrainz; needs the INTERNET permission, used only when asked). Saved into the file with the tag editor above
- [ ] Equaliser in Settings: a few presets (Flat, Bass boost, Treble boost, Vocal, Rock, Pop, Jazz, Classical, Loudness) plus a custom curve with sliders per band and a preamp. Applied in the playback service, so it also works in the car and over Bluetooth; remembered between launches. Note: Android's built-in `Equalizer` effect has device-dependent bands (often 5), so a Media3 `AudioProcessor` with fixed bands (e.g. 10-band, Winamp-style) gives the same result on every phone
- [ ] Winamp-style shuffle extras: re-mix part of the order each time the queue loops (like the "shuffle morph rate"), and keep songs by the same artist or album from playing back to back
