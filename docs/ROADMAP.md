# Roadmap

The full specification is in [MVP_SPEC.md](MVP_SPEC.md). Items are removed once they're done and confirmed. M1 (library and playback), M2 (queue and notification), M3 (Android Auto) and M4 (reliability) are built.

## To test
- [ ] Android Auto in the car: the Albums and All songs tabs, the tab icons, the letter rows, and Shuffle all
- [ ] Android Auto on the DHU and on at least one real head unit (USB and wireless): browsing, artwork, now playing, shuffle and repeat buttons, search
- [ ] Bluetooth playback stability (the matrix in spec section 6), including pause on disconnect and no auto-play on connect
- [ ] Output route changes (speaker, Bluetooth, Android Auto) without unexpected interruptions
- [ ] Tag editor: a FLAC and an M4A file, saving a cover taken from an online match, and a lookup on a song tagged "Track 01"
- [ ] Equaliser: the Bass, Vocal and Metal presets by ear

## Next
- [ ] Crossfade between songs, 0 (off) to 12 seconds, set in Settings: built. To confirm by ear on the phone and in the car, with songs on the SD card
- [ ] Winamp-style shuffle extras: re-mix part of the order each time the queue loops (like the "shuffle morph rate"), and keep songs by the same artist or album from playing back to back
- [ ] The equaliser's own screen, opened from Settings and from Now playing: built on branch `ux`. To confirm on the phone that dragging a band moves it without scrolling
- [ ] Colour themes after editor themes (Ayu Mirage, Signal, Gruvbox, Nord, Rosé Pine, Dracula), dark and light, picked in Settings, and the restyled screens from the Round 3 mockups: built on branch `ux`. To confirm on the phone
