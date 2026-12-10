# Bansho

Handwritten notes for students. Free, with no ads, no tracking and no paywall.

*Bansho* (板書) is the Japanese word for what a teacher writes on the board and
what a student copies down. People already pay a lot for a tablet and a pen.
The app they study in should not cost them again every month.

## Status

Early. Android comes first, built natively for Samsung tablets and the S Pen.
iPad, iPhone and web follow, each as a native app on the same document format.

The Android app builds, and its document logic, storage and every screen are
covered by automated tests. The writing surface itself still needs its pass on
real tablets, which is the first item on the [roadmap](docs/roadmap.md).

What is built on Android:

- Notebooks with ruled, grid, dotted, Cornell or blank paper, in four paper colours
- A fountain pen that responds to pressure, a ballpoint, and a highlighter that sits behind your ink
- Stroke eraser and precise eraser
- Lasso select: move, resize, rotate, recolour, arrange (bring to front, send to back), duplicate, delete
- Rectangles, diamonds, ellipses, triangles, lines and arrows that look like
  a whiteboard's: hand-drawn or ruled, with backgrounds, dashed or dotted
  lines, round edges and opacity. Arrows stretch and bend and keep their heads
  the same size
- Unlimited undo and redo within a session
- Import a PDF and write on it
- Pages panel: add, duplicate, reorder, delete, change paper
- Folders, favourites, search, and a trash that empties itself after 30 days
- Share a notebook as a PDF
- Typed text and pictures on the page, stickers, and a dark theme
- A linked folder that keeps an open copy of your library, so Claude can read
  your notes, answer questions about them and draw in them: see
  [docs/connecting-claude.md](docs/connecting-claude.md)
- Palm rejection, S Pen button as eraser, pen hover preview, two-finger tap to undo

What does not exist yet: sync, accounts, audio. See the
[roadmap](docs/roadmap.md).

## Privacy

Your notes stay in the app's private storage on your device. The Android app
asks for one system permission, the internet, and uses it for one thing only,
started by you:

- When you add a web address with a preview, Bansho fetches that page once to
  read its title, description and picture, and keeps them with the note. A
  link added without a preview is never fetched.

That request carries nothing about you or your notes: no account, no cookies,
nothing from the notebook but the address you added. Nothing else goes online:
not storage, not the camera, not the microphone are asked for, and there is no
analytics. When sync arrives it will be opt-in.

When you press play on a YouTube video in a note, Bansho hands it to the
YouTube app, or to your browser where the app is not installed; it does not
play it itself.

The one way out is one you open yourself: a linked folder. Bansho then keeps a
copy of your notebooks in a folder you picked, which Android lets it write to
and nothing more. What happens to that folder next (a sync app, Claude) is up
to you.

(The packaged app lists one permission, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
AndroidX adds it to every app. It is the app's own and only keeps its internal
messages private.)

## Building

You need JDK 17 and the Android SDK (platform 37.2).

```bash
cd android
```

```bash
./gradlew :app:assembleDebug
```

The debug build installs alongside a release build, under the id
`app.bansho.debug`.

Run every test, including the ones that render and click through each screen:

```bash
./gradlew :core:model:test :core:data:testDebugUnitTest :app:testDebugUnitTest
```

Screen captures from those tests land in `android/app/build/outputs/roborazzi`
when you add `-Proborazzi.test.record=true`.

## How it is put together

| Path | What lives there |
| --- | --- |
| `android/core/model` | The document model in pure Kotlin: stroke format, eraser and lasso geometry, page layout, ordering keys. No Android. |
| `android/core/data` | Room database, content-addressed file store, PDF import. |
| `android/app` | The ink canvas, the editor and library screens, export. |
| `android/mcp` | The connector for Claude: reads and adds to the notebooks in a linked folder. Runs on a computer. |
| `docs/spec` | The formats every platform must read and write identically: strokes, stickers, text, pictures, the linked folder. |

More in [docs/architecture.md](docs/architecture.md).

## Contributing

Bug reports, fixes and translations are welcome. Start with
[CONTRIBUTING.md](CONTRIBUTING.md). Security problems go through
[SECURITY.md](SECURITY.md), not public issues.

## Licence

[GNU Affero General Public License v3.0](LICENSE). You may use, study, change
and share Bansho. If you distribute a changed version, or run one as a service,
you must share your changes under the same licence. That is what keeps it free
for the next student.

Third-party components are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
