# Android Auto: design constraints

Read this before designing or mocking up anything for the car.

**The app does not draw any Android Auto screen.** It hands Android Auto (the host) a tree of folders and tracks, the now-playing state and a few buttons, and the host draws every screen in its own standard style. That style is the same for every media app, and it differs between head units and Android Auto versions. A mockup that shows anything outside what's listed below can't be built.

The phone app is different: it draws its own screens, so phone mockups can be built as designed.

In the code, everything the car is shown (rows, grid/list hints, Add to queue) is built in `CarScreens.kt`, with its decisions in `CarRows.kt`. `PlaybackService` hands any controller other than the app itself to `CarScreens`; the phone's page and its bridge in `MainActivity` never touch it, so phone changes can't change the car's layout.

## Settled: asked for, and the answer

These have each come up and been checked. Don't reopen one unless Android Auto itself changes.

| Asked for | Possible? | What we do instead |
|---|---|---|
| Fullscreen toggle, or forcing fullscreen | **No.** The head unit and Android Auto decide. | Supply full-resolution artwork; the user expands the media card from Android Auto's own controls. |
| Bigger now-playing artwork | **No.** Android Auto sets its size. | Full-resolution art; recent Android Auto versions also blur it into the background. |
| Tabs along the top, with icons (Library / Playlists / Albums / Folders) | **Yes, for browse screens** (seen in the car with another app: four tabs). Long names are cut off. | Each folder on the first screen becomes a tab, four at most. Ours: Music, Playlists (once one exists), Genres (once a song has one), with white vector icons. Two music folders get a tab each until a playlist exists; with a playlist, or with three or more folders, they share the Music tab. **No Albums or All songs tabs**: tried, and not wanted. To be confirmed in the car. |
| Text-only list rows, with a "Shuffle all" row on top | **Yes** (seen in the car with another app). | Shuffle all sits after Play all in folders, playlists and genres. It leaves the shuffle setting alone. To be confirmed in the car. |
| All songs or all albums on one screen | **No, when there are many.** Media3 cuts a list off at 256 KB, roughly 250 rows. | Neither is offered; browse by folder or genre. |
| Browse by genre | **Yes.** | A **Genres** tab: a grid of genre tiles, each opening a list with Play all and Shuffle all, then its songs. Spellings of one genre are merged; songs without one are left out. A very long genre is cut off in the list, but Play all has every song. To be confirmed in the car. |
| Queue or Now playing as a tab, side panels, "Up next" beside now playing | **No.** Android Auto owns navigation and layout. | Its own now-playing and queue screens. |
| Our colours and theme in the car | **No.** | Android Auto's own theme. |
| Remove (✕) or reorder buttons in the queue | **No, in any Android Auto version.** Its queue only lets you tap a track to play it. | Edit the queue on the phone. |
| A play button and a queue button on every row | **No.** No play button per row, and Add to queue (a custom browse action) doesn't show on Android Auto 18.1, even sent through Media3's own per-item command buttons. | Tap a track to play it; queue tracks on the phone. |
| "Play folder" / "Add folder to queue" button bar | **No.** No buttons outside rows. | A **Play all** row/tile at the top of each folder. |
| Playlists | **Browse and play: yes** (confirmed in the car with another app). **Create, edit, add to: no** (no text entry or row actions). | A **Playlists** tab beside Music on the first screen (Music unchanged): a grid of playlist tiles, each opening a list with Play all then its tracks. Layout confirmed in the car with mock playlists; now real (M3U files). The tab appears once a playlist exists. No song counts on tiles. Make and edit playlists on the phone. |
| Tiles with no artwork | **Yes, done.** | Folders and tracks without a picture get a grey folder or music note tile from the artwork provider, so none show up blank. Android Auto caches pictures and failures by URI, so artwork URIs carry a version (`v`) that's bumped whenever what's served changes; otherwise old blanks stick. Confirmed in the car. |
| Tapping a folder opens it, not plays it | **Yes, done.** | Folders are browsable only. |
| No › arrow on folder rows | **Only in a grid.** Lists always show it. | Folder screens are grids. |
| Folders as a grid everywhere | **Yes, with a catch.** A screen that mixes tiles and list rows turns the tiles into a horizontal strip (seen on 18.1). | Folder screens are all tiles; a folder's own tracks sit behind a **Songs** tile, one tap further in. |
| No bar of folders along the top | **Partly.** Android Auto turns the first screen's folders into tabs. | The car's first screen is the chosen music folder(s) themselves ("Music"), so there's one tab for them, not one per subfolder; the grid starts inside it. To be confirmed in the car. |
| EQ chip or other extras on now playing | **No.** Only a few custom buttons, placed by Android Auto. | Shuffle and repeat buttons; EQ on the phone. |

## What the host shows

There are three kinds of screen, and the host owns the navigation between them (its own tabs and back button).

### 1. Browse lists

A screen is **all tiles or all list rows, never both** (mixed, Android Auto squeezes the tiles into a horizontal strip above the list, seen on 18.1):
- **A folder with subfolders** is a **grid**: "Play all" and "Shuffle all" tiles, a tile per subfolder, and, if the folder also holds tracks, a **"Songs"** tile that opens them.
- **A folder of tracks only** (and a "Songs" screen) is a **list**: "Play all" and "Shuffle all" (not on "Songs"), then the tracks.

Each tile or row can have:

| Element | Notes |
|---|---|
| Title | One line, truncated by the host |
| Subtitle | One line (artist, track count, folder info) |
| Artwork | Square, from the app's artwork provider |
| Action icons | **None in practice.** Custom browse actions are in the API, but Add to queue never showed on 18.1. Don't design rows that need them. |

A row is either:
- **Browsable** (a folder): tapping opens it. In a list the host shows a chevron (›) on these; grid tiles have none.
- **Playable** (a track, or the **Play all** and **Shuffle all** rows at the top of each folder): tapping plays it.

The app can set:
- List or grid layout, for folders and tracks separately (content-style hints). Set per screen, as above. Never design a screen that mixes tiles and list rows.
- The rows themselves, including extra rows such as "Play all".

The app **can't** set:
- Colours, fonts, spacing, row height, tile size or theme. The host decides.
- Fullscreen, or the size of the now-playing artwork. The app only supplies full-resolution art.
- Buttons placed anywhere other than the host's action slots: no "Play folder" / "Add folder to queue" button bar, no play button on each row.
- Headers, chips, toolbars or split panes.
- List length and depth. The host limits these for driver distraction, and it can cut lists short while driving.

### 2. Now playing

The host's standard screen: artwork, title, artist, album, progress bar, play/pause, previous, next.

The app can add a **few custom buttons** (currently shuffle and repeat). The host decides where they go and may put them in an overflow menu. Icons should be standard media icons.

The app can't change the layout, show an "Up next" list beside it, or add chips (such as EQ) or extra text.

### 3. Queue

A plain list of the queued tracks, opened from the host's queue button. Tapping a track plays it.

**No per-row actions**: no remove, reorder or "played" styling. Android Auto's media API has no way to add them, at any version. Editing the queue is done on the phone.

## Host-controlled, never the app's

- Fullscreen versus a card or split screen: decided by the head unit and the host's layout.
- The side rail (clock, navigation, phone, apps) and anything outside the media area.
- Search UI and voice: the host's own. The app only answers the queries.
- Text limits while driving, and when lists are locked.

## Mocking up for the car

- Draw only the three screens above, in a neutral generic style. Real colours come from the host.
- Annotate each row as **browsable** or **playable**. No row action icons.
- Put anything richer (queue editing, EQ, tag editing, themes) in the phone app.
- The Car App Library's media templates give somewhat more control, but they're limited to approved apps and still templated. They are out of scope (see [MVP_SPEC.md](MVP_SPEC.md) section 4).
