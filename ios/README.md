# Bansho for iPhone and iPad

One universal app: the same build runs on iPhone and iPad, and opens the same
notes as the Android app. It is at its very start: the project builds, the
document model reads and writes strokes exactly as Android does, and the
library screen is still empty.

## Layout

| Path | What lives there |
| --- | --- |
| `Bansho.xcodeproj` | The app project. Its `Bansho` folder is synchronised: any file added there is part of the app. |
| `Bansho` | The app: SwiftUI screens and the asset catalog (icon and accent colour). |
| `BanshoModel` | The document model as a Swift package: no UI, no rendering. It must match `android/core/model` byte for byte. |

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

## Matching Android

Every format in `docs/spec` is written first in `android/core/model`, which is
the reference. The Swift package ports it and is checked against the same
vectors as Android, in `docs/spec/fixtures`: when the two disagree, Swift is
wrong. Done so far:

- [x] strokes (`docs/spec/stroke-format.md`)
- [ ] stickers, text and pictures, shapes, web cards and tables
- [ ] the linked folder and sync

The ink itself is still to be chosen. Android draws strokes with Jetpack Ink,
whose geometry core is open-source C++; using that same core here would make a
stroke look the same on every device, which PencilKit cannot promise. See
`docs/architecture.md`.
