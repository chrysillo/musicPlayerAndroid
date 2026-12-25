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
- [ ] Crossfade between songs, 0 (off) to 12 seconds, set in Settings: built. To confirm by ear on the phone and in the car, with songs on the SD card
- [ ] Edit a song's tags and artwork (title, artist, album, year, genre, picture from the phone), or a whole folder's at once, written into the files with jaudiotagger. Built; saving a song checked on the phone. Folder edits checked on the phone too. Tags can be looked up online too (iTunes and MusicBrainz, from the tags or the file name): picking a match fills the form and replaces the cover, each changed field and the cover showing what it was so it can be put back. Genre is editable, with suggestions (its current genre, the picked lookup match's, and those of the other songs in its folder). To confirm: a FLAC and an M4A file, saving a cover taken from a match, and a lookup on a song tagged "Track 01"
- [ ] Equaliser: presets Original (no EQ), Bass, Vocal, Metal and a remembered Custom curve, 10 band sliders (31 Hz to 16 kHz, ±12 dB), a preamp and Reset to original; applied in the playback service (phone, car, Bluetooth). To confirm the new presets by ear
- [ ] Winamp-style shuffle extras: re-mix part of the order each time the queue loops (like the "shuffle morph rate"), and keep songs by the same artist or album from playing back to back
- [ ] The equaliser's own screen, opened from Settings and from Now playing: built (branch `ux`). To confirm on the phone that dragging a band moves it without scrolling
- [ ] Colour themes after editor themes (Ayu Mirage, Signal, Gruvbox, Nord, Rosé Pine, Dracula), dark and light, picked in Settings, and the restyled screens from the Round 3 mockups: built (branch `ux`). To confirm on the phone
