# Bansho for iPhone and iPad

One universal app: the same build runs on iPhone and iPad (iOS 18 or later),
and opens the same notes as the Android app. It is at its very start: the
document model reads and writes strokes exactly as Android does, and the
library holds one scratch page to write on with PencilKit.

## Layout

| Path | What lives there |
| --- | --- |
| `Bansho.xcodeproj` | The app project. Its `Bansho` folder is synchronised: any file added there is part of the app. |
| `Bansho` | The app: SwiftUI screens and the asset catalog (icon and accent colour). |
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

Build the app without signing, to check it compiles:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

To run it on your own iPhone or iPad, open `ios/Bansho.xcodeproj` in Xcode,
choose your team under Signing & Capabilities, plug the device in and press
Run. With a free Apple ID the app stops opening after seven days; TestFlight
and the App Store need the paid Apple Developer Program.

## The scratch page

Library, then Scratch page: a page of A4 fitted to the width of the screen,
zoomable to four times that. Apple's tool picker holds what Bansho can save:
its pen (PencilKit's pen), ballpoint (monoline) and highlighter (marker) in
Android's starting colours and widths, the stroke eraser, the lasso and the
ruler. On an iPhone a finger writes; an iPad follows its own Apple Pencil
setting.

Every stroke the pen finishes is turned into Bansho samples (place, time and,
for the Apple Pencil, pressure, tilt and orientation), saved, and drawn again
from what was saved, so the page on screen is the page on disk. It is kept in
the app's own storage as a page file whose elements use the linked folder's
field names (`PageFile` in `BanshoModel`), until the app has notebooks.

Not yet checked on a device: this Mac has no iOS simulator. Things to look at
there first:

- the pen's line may narrow or widen a little as it lifts, when it is drawn
  again with Bansho's own width for each pressure;
- undo and redo after a stroke has been drawn again;
- that a pen's orientation lines up with Android's on the same note.

The pixel eraser is left out of the picker: what it leaves of a stroke cannot
be saved as samples yet.

## Matching Android

Every format in `docs/spec` is written first in `android/core/model`, which is
the reference. The Swift package ports it and is checked against the same
vectors as Android, in `docs/spec/fixtures`: when the two disagree, Swift is
wrong. Done so far:

- [x] strokes (`docs/spec/stroke-format.md`)
- [ ] stickers, text and pictures, shapes, web cards and tables
- [ ] the linked folder and sync

Ink is drawn with PencilKit, Apple's own pen library, for the Apple Pencil's
best feel and lag. Bansho still saves its own samples, not PencilKit's
drawing: they are turned into PencilKit strokes to be drawn and back to be
saved, so notes open on Android too. A line may look a little different there,
since each platform's engine shapes it its own way. PencilKit draws only ink;
shapes, text, pictures, stickers and tables are the app's own layer. See
`docs/architecture.md`.
