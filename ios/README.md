# Bansho for iPhone and iPad

One universal app: the same build runs on iPhone and iPad (iOS 18 or later),
opens the same notes as the Android app, and looks and behaves as it does,
screen for screen. Android (`android/`) is the reference: its Compose code
gives the measurements, colours, wording and motion, and its Roborazzi renders
are what the iOS screens are set beside.

## Layout

| Path | What lives there |
| --- | --- |
| `Bansho.xcodeproj` | The app project. Its `Bansho` folder is synchronised: any file added there is part of the app. It also bundles Android's fonts (`android/app/src/main/res/font`) and sticker packs (`android/app/src/main/assets/stickers`) straight from their folders, so both apps carry the same files. |
| `Bansho/App` | The app's entry, its root (the library, then a notebook's editor) and the snapshot runner. |
| `Bansho/UI` | Android's tokens (`Theme`), controls (`Controls`), popups and dialogs (`Overlays`), icons (`Icons`), the tray's art and the strings, generated from Android's `strings.xml` by `tools/make_ios_strings.py`. |
| `Bansho/Library` | The home page: the library of notebooks and folders. |
| `Bansho/Editor` | The editor: its bars, the tool tray (`Tray`), the cards that open from them (`Panels`), the selection bar, the session (pages, undo, saving) and the canvas (`Canvas`). |
| `Bansho/Stickers` | The sticker shelf: AFFiNE's four packs, read from their SVG files. |
| `BanshoModel` | A Swift package. Its `BanshoModel` library is the document model, with no UI and no rendering, and must match `android/core/model` byte for byte. Its `BanshoPencil` library turns Bansho strokes into PencilKit strokes and back. Both are tested on the Mac. |

## Building

You need Xcode 16 or later (the project uses the Xcode 16 format).

Run the model tests on the Mac, no simulator needed:

```bash
cd ios/BanshoModel
```

```bash
swift test
```

Run the tests of the editor's logic (the session's undo and live edits,
the selection's frame, the shape tools, restyling, what lies over the ink),
whose sources are linked in from `Bansho`:

```bash
cd ios/EditorTests
```

```bash
swift test
```

Build the app without signing, to check it compiles:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

To run it on your own iPhone or iPad, open `ios/Bansho.xcodeproj` in Xcode,
choose your team under Signing & Capabilities, plug the device in and press
Run. With a free Apple ID the app stops opening after seven days; TestFlight
and the App Store need the paid Apple Developer Program.

## Seeing a screen without a device

Debug builds also run on the Mac through Mac Catalyst, which needs no
simulator. A run can be asked to open in a named state (a scene), write the
window to a PNG and quit, so a screen can be set beside Android's render of
the same state:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -configuration Debug -destination 'generic/platform=macOS,variant=Mac Catalyst' CODE_SIGN_IDENTITY=- CODE_SIGNING_REQUIRED=NO -derivedDataPath /tmp/bansho-dd build
```

```bash
BANSHO_SCENE=editor-tool BANSHO_SNAPSHOT=/tmp/editor.png BANSHO_WINDOW=1280x800 /tmp/bansho-dd/Build/Products/Debug-maccatalyst/Bansho.app/Contents/MacOS/Bansho
```

The library's scenes are named after Android's renders and staged in
`Bansho/Library/LibrarySeed.swift` (`library-sync-mark`, `library-sync-offer`
and the rest of sync among them); `BANSHO_SCENE=library-checks` tries the
library's rules and `library-sync-clicks` and `library-sync-offer-clicks`
press the sync controls, each printing a line per check, with no window to save.
The canvas's scenes are listed in `Bansho/Editor/Canvas/CanvasScenes.swift`;
`BANSHO_SCENE=canvas-web-cards` (or `canvas-vector-items`, `canvas-selection-upright`
and the like) draws one of the canvas's pieces alone, at the size of Android's
render of it, and `BANSHO_GALLERY=<png>` writes it at Android's pixel size.
`BANSHO_DARK=1` puts the dark palette in force. Android's renders are 1280 by
800 dp at twice the scale, the same as this window. See `Bansho/App/Snapshot.swift`
for the rest. The Mac window keeps a strip at its top for the title bar,
which a tablet does not have.

## Ink

Ink is drawn with PencilKit, Apple's own pen library, for the Apple Pencil's
best feel and lag: one PencilKit canvas spans the whole notebook, laid out and
zoomed as Android lays out and zooms its pages. Bansho still saves its own
samples, not PencilKit's drawing: they are turned into PencilKit strokes to be
drawn and back to be saved, so notes open on Android too. A line may look a
little different there, since each platform's engine shapes it its own way.
PencilKit draws only ink, all of it on one layer; shapes, words, pictures,
stickers, web cards and tables are the app's own drawing (`Bansho/Editor/Canvas`),
in their order on the page among themselves. Android stacks ink among them
too; here a thing lies beneath the ink unless it was put over ink already
written, with none written over it since, and goes beneath the ink as soon as
the pen writes on it.

## Matching Android

Every format in `docs/spec` is written first in `android/core/model`, which is
the reference. The Swift package ports it and is checked against the same
vectors as Android, in `docs/spec/fixtures`, and against Android's own tests:
when the two disagree, Swift is wrong.

Not yet on iPhone and iPad: Google Drive sync, writing to type and taking a
picture's background out (Android does both with Google's ML Kit).
