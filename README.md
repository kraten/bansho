# Bansho

Handwritten notes for students. Free, with no ads, no tracking and no paywall.

*Bansho* (板書) is the Japanese word for what a teacher writes on the board and
what a student copies down. People already pay a lot for a tablet and a pen.
The app they study in should not cost them again every month.

## Status

Early. Android comes first, built natively for Samsung tablets and the S Pen.
iPhone and iPad follow as one native app on the same document format; it has
just started, in [`ios`](ios/README.md). The web app, in
[`web`](web/README.md), is the Android app in the browser: the library, and
notebooks of pages with the same tray, bars, selection and pages overview,
kept in the browser, and synced through your Google Drive with the other apps
if you turn sync on. Its homepage is [bansho.kraten.dev](https://bansho.kraten.dev),
with the app at [bansho.kraten.dev/app](https://bansho.kraten.dev/app/).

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
- Sync between your devices through your own Google Drive, free and without
  conflicts: notebooks, pictures, PDFs, pens and notebook settings. See
  [docs/spec/sync-format.md](docs/spec/sync-format.md)
- Palm rejection, S Pen button as eraser, pen hover preview, two-finger tap to undo

What does not exist yet: a usable iPhone and iPad app, audio.
See the [roadmap](docs/roadmap.md).

## Privacy

Your notes stay in the app's private storage on your device. The Android app
needs no account, and goes online only for things you start:

- When you add a web address with a preview, Bansho fetches that page once to
  read its title, description and picture, and keeps them with the note. A
  link added without a preview is never fetched. That request carries nothing
  about you or your notes: no account, no cookies, nothing from the notebook
  but the address you added.
- When you press play on a YouTube video in a note, Bansho hands it to the
  YouTube app, or to your browser where the app is not installed; it does not
  play it itself.
- **Sync, only if you turn it on.** Connecting Google Drive (library menu,
  Sync) signs in through Google Play services and asks for one thing: a
  hidden folder in your own Drive that only Bansho can see. Your notebooks,
  pages, ink, pictures, PDFs, and the pens and notebook settings you chose
  are kept there, so your other devices can read them. They are not
  encrypted by Bansho: they are as private as your Google Drive. Nothing goes
  to anyone else, and Bansho has no server. Disconnecting stops syncing and
  gives back Bansho's access; what is in Drive stays there until you delete
  it (Google Drive settings, Manage apps).
- **Writing to type, only if you turn it on.** On the text tool's card,
  Write to type lets you write beside a box of words with the pen and have
  your writing typed into it. The first time you write beside a box, Bansho
  asks once whether to turn it on. It is read on your tablet by Google's ML Kit,
  which Bansho starts only after you turn this on and accept a notice. Turning
  it on fetches ML Kit's handwriting reader for your language once, about
  20 MB. While it is on, ML Kit sends Google usage diagnostics: the device
  model, the app's version, an identifier for this install, the language and
  timings. Your writing is not sent. It is set on each device and does not
  sync; turning it off stops ML Kit.
- **Removing a picture's background, only if you ask.** A picture selected
  on its own has Remove background. Google's subject finder, part of ML Kit
  run through Google Play services, finds what the picture is of on your
  tablet, and the rest is made clear. The first time, Bansho tells you what
  it uses and asks; Play services then fetches the finder once. While it
  runs, ML Kit sends Google usage diagnostics like those above. Your picture
  is not sent. The original is kept, so Undo brings it back.

Nothing else goes online: not storage, not the camera, not the microphone
are asked for, and Bansho has no analytics of its own (the diagnostics above
are ML Kit's, and only while writing to type is on or a background is being
removed).

The web client keeps its notebooks in your browser's own storage and needs no
account. It goes online for exactly two things you start:

- **Sync, only if you turn it on.** Until you do, it never loads anything from
  Google. Turning sync on (library menu, Sync) signs in with Google in a
  window of Google's own and asks for the same one thing as on Android, the
  hidden app data folder in your Drive; the library then syncs with that
  folder exactly as the Android app does, and the same words above about what
  is kept there apply. Google's access lasts an hour at a time and is kept in
  your browser, sent only to Google; the browser's id for sync is made in the
  browser and kept there. Disconnecting gives the access back.
- **A YouTube video's title and picture.** When you add a YouTube address, it
  asks YouTube for the video's title, channel and picture, once, as the
  Android app does.

Its content security policy lets the page reach Google's sign-in
(`accounts.google.com`), Drive's API (`www.googleapis.com`) and those two
YouTube addresses, and no other server, so it fetches no previews of other web
pages. Otherwise a notebook leaves the browser only as a PDF you share
yourself.

The other way out is one you open yourself: a linked folder. Bansho then
keeps a copy of your notebooks in a folder you picked, which Android lets it
write to and nothing more. What happens to that folder next (a sync app,
Claude) is up to you.

The packaged app lists these permissions, all granted without asking:

- `INTERNET`, for the three things above
- `ACCESS_NETWORK_STATE`, to tell Wi-Fi from mobile data, so pictures and
  PDFs wait for Wi-Fi
- `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE`, which
  Android's background scheduler (WorkManager) needs to finish a sync after
  the app is closed and to keep it scheduled after a restart; they are used
  only while an account is connected
- `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which AndroidX adds to every
  app. It is the app's own and only keeps its internal messages private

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
| `ios/Bansho` | The iPhone and iPad app, one universal build. Just started: see [ios/README.md](ios/README.md). |
| `ios/BanshoModel` | The document model as a Swift package, matched to `android/core/model`. |
| `web` | The web client, a static site in TypeScript: the library and the editor as on Android, the document formats, and the notebooks kept in the browser. See [web/README.md](web/README.md). |
| `docs/spec` | The formats every platform must read and write identically: strokes, stickers, text, pictures, the linked folder. |
| `docs/spec/fixtures` | Shared vectors that the Android, the iPhone and iPad, and the web apps all check themselves against. |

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
