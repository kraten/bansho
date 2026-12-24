# Architecture

## One document format, native apps

Bansho is a native app on each platform rather than one shared codebase,
because pen latency and feel are decided by how close the app sits to the
platform. What the apps share is the document format and the rules for
changing it. Those are specified in `docs/spec` and implemented first in
`android/core/model`, which is pure Kotlin with no Android in it, so the rules
are plain to read and port.

The iPhone and iPad app is one universal build in `ios`, with its document
model ported to a Swift package, `ios/BanshoModel`. The web client is a static
site in `web`, with its document model ported to TypeScript in `web/src/model`.
The ports are held together by shared vectors in `docs/spec/fixtures`: every
test suite reads the same files and must agree with them byte for byte, so a
format cannot drift on one platform without a test failing.

## A stroke is its samples

A stroke is stored as the raw samples the pen produced plus a brush
description. The visible outline is regenerated from those on every device.
Three constants pin that regeneration down so it cannot drift between zoom
levels, or between devices on the same platform:

- the page unit is one point, 1/72 inch
- the ink engine is told one unit is 1/72 inch long, whatever the screen
- samples are passed through the storage format before the first redraw, so
  what is on screen was generated from the same numbers that are on disk

On Android the outline is generated and drawn by Jetpack Ink
(`androidx.ink`).

On iPhone and iPad it is drawn by PencilKit, Apple's own pen library, by the
owner's choice: it gives the Apple Pencil its best feel and the least lag for
far less code. The file is the same on both. The saved samples are turned
into PencilKit strokes to be drawn, and a PencilKit stroke is turned back into
samples to be saved, so a note moves freely between the apps. What can differ
is the drawn line itself: its taper, smoothing and how pressure sets its width
are each engine's own, so the same stroke looks a little different on Android
and on an iPad. PencilKit draws only ink; shapes, text, pictures, stickers and
tables are drawn by the app in its own layer.

On the web the line is drawn on a canvas by the app itself, from the same
samples and brush: the pen narrows with lighter pressure as on an iPad, the
ballpoint keeps one width, and the highlighter is multiplied into the page.
Jetpack Ink's open source C++ core stays a route to the same line as Android,
should that be wanted later. The web port of the stroke format does its
arithmetic in 32-bit floats (`Math.fround`) and keeps samples in typed arrays,
so it writes the same bytes as Android.

## Local first, then synced

Everything is stored on the device in one SQLite database (Room), and the app
works fully without a network. Three things go online, each only on the
person's own action:

- a web preview is fetched once when a link is added, and kept
- a YouTube video is handed to the YouTube app (or the browser) when play is
  pressed; the app does not stream it
- once the person connects their Google Drive, the library syncs with it

Nothing on a page needs the network to show. The schema is what makes sync
work without conflicts:

- every row is keyed by a UUID version 7, so two offline devices never mint
  the same key
- every row carries a hybrid logical clock stamp and the device that made
  that version; the larger stamp wins, and of two equal stamps the larger
  device id
- deletions are tombstones, kept for as long as other devices may need them
- pages are ordered by keys that allow inserting between two neighbours
  without renumbering
- imported files are stored once, under the SHA-256 of their contents

Ink is append-mostly. Erasing part of a stroke removes that stroke and adds
the pieces left over, in one transaction. Moving a selection changes six
numbers per stroke, not its samples.

## The web client

`web` is plain TypeScript, built by Vite into static files for any static host
(live on Cloudflare, as a Worker serving static assets; see `web/README.md`).
It is local first: a
library of notebooks kept in the browser's IndexedDB (`web/src/store`), with
the linked folder's record fields and hybrid-clock stamps, no account and no
analytics. It goes online for exactly two things the person starts: Google
Drive sync, once they turn it on, and a YouTube video's title and picture,
fetched once when a YouTube address is added, as Android does. The deployed
site's content security policy lets the page reach Google's sign-in, Drive's
API and those two YouTube addresses, and no other server.

Sync on the web (`web/src/sync`) is Android's, ported: the same store in the
person's Drive app data folder, the same files (`records.ts`, `format.ts`,
gzip by `CompressionStream`), and `SyncEngine` step for step (`engine.ts`),
so a browser is one more device beside a tablet and an iPad. The IndexedDB
store is its `LibrarySync` side: each element on a page has a row of its own
with its own stamp (what is on a page is still kept as one page file),
deletions are kept as rows once the library has synced, and rows carry
Android's unsent mark and `by`. A save from the editor hands the store the
page as last read too, so only what the editor changed is written, element by
element, and another device's change on the same page survives; an undo lays
back only its own step. `drive.ts` speaks Drive's REST API with `fetch`, as
Android's `DriveStore`; `google.ts` signs in with Google Identity Services'
token model, loaded only once sync is on; `cloud.ts` syncs after changes, when
the tab returns and every minute, one tab at a time through Web Locks, as
Android's `CloudSync`. What arrives shows at once in the library and in an
open notebook, in this tab or another. Settings that sync are written in
Android's own values (`settings.ts`). Shared stores written by Android and the
iPad (`docs/spec/fixtures/sync`) prove the web reads them to the same library.

The screens follow Android's. `src/main.ts` shows the library or a notebook,
as the address says. A notebook open on the editor is a `NotebookSession`
(`src/app/notebook.ts`, Android's `EditorSession`): its pages in memory, one
undo history for ink and for pages added, moved, re-papered and deleted, and
a queue of writes to the store, what is on a page written once the pen
pauses. The pages are laid out and viewed by ports of `PageLayout` and
`Camera` (`src/app/layout.ts`), and drawn and touched by `src/app/surface.ts`,
the web's `InkCanvasView`: down the screen or across, fit width at 100%,
picking things up with any tool, the selection's frame and handles, typing,
links. Round it stand the chrome (`src/editor`) and the tray (`src/tray`),
ports of Android's Compose screens, kept in step by `src/app/editorScreen.ts`.

Pages hold every element Android writes (strokes, shapes, typed words,
pictures, stickers, web cards and tables) and draw them, and keep kinds from
newer apps whole, with any record field the web does not use, so a page that
passes through the web comes out with everything it went in with. Shapes are
drawn by a port of `Sketcher.kt` that matches Android to the bit, and the
precise eraser by a port of `Eraser.kt`. A moved, turned or sized selection
changes a stroke's transform, but a shape's box or a box of words' letters,
as Android does, so outlines keep their width.

## The Android app

```
android/
  core/model   document model, geometry, formats        (JVM, no Android)
  core/data    Room database, blob store, PDF import,
               linked folder, sync engine, Google Drive  (Android library)
  app          canvas, editor, library, export,
               Google sign-in, background sync           (application)
  mcp          connector for Claude                      (JVM application)
```

### The canvas

`InkCanvasView` stacks two layers:

- **Dry layer.** Finished content. Each page is three recorded display lists:
  background, base ink, and a short tail of the newest strokes. Panning and
  zooming replay the lists without walking the strokes again; writing a stroke
  re-records only the tail.
- **Wet layer.** Jetpack Ink's low-latency view. It shows a stroke while it is
  being written, with motion prediction, and hands it to the dry layer the
  moment the pen lifts.

Touch input is handled as raw `MotionEvent`s, unbuffered, in the view itself:
a stylus writes, fingers move the page once a stylus has been seen, the S Pen
button and the eraser end erase, and a touch the system flags as a resting palm
cancels whatever it started.

### State and saving

`EditorSession` owns the open notebook. A change is applied to memory at once,
recorded for undo, and queued for the database. The queue is drained in order
on an application-wide scope, so leaving the notebook never drops a write.

### Dependencies are wired by hand

`AppContainer` builds the handful of long-lived objects. There is no
dependency injection framework to learn, generate or audit.

## The linked folder

A user can link a folder (Android's document picker grants the app that one
folder and nothing else). `FolderSync` then keeps a copy of the library there
in the format of `docs/spec/folder-format.md`: the app writes the copy, a
moment after each change, and anything else adds sets of changes to the
folder's inbox, which the app applies while it is open, newest stamp winning,
before removing them. No file has two writers, so the folder can pass through
any sync tool. An open notebook takes in what arrives at once, waiting while
the user is in the middle of a stroke, a selection or typing.

The rows' stamps and tombstones are what make this merge work: the linked
folder is sync through files, for tools on a computer. Rows that arrive from
another device through sync are copied there too.

`android/mcp` is the connector for Claude, a Model Context Protocol server
that runs on a computer next to the synced folder. It shares `core/model`
with the app, so it reads and writes exactly what the app does, draws pages
for Claude to look at, and turns Claude's drawings into the same strokes and
text boxes the app's own tools make.

## Sync

Sync is in `core/data/.../sync`, to the format of
`docs/spec/sync-format.md`. The store is a flat set of files in the person's
own Google Drive, in the app data folder only Bansho can see; Bansho runs no
server. Each device writes only its own files: numbered sets of changes, a
note about itself, and now and then a snapshot of the whole library, after
which its older sets are removed. Pictures and PDFs are stored under their
SHA-256, so any device may write them.

- `SyncEngine` does one sync: it brings in every other device's new sets of
  changes, row by row, the newest version winning, fetches and sends stored
  files, sends the rows marked dirty here, and keeps the store compact. It
  talks to a `RemoteStore`, an interface of five calls; `DriveStore` is
  Google Drive's, a test keeps one in memory.
- Two database triggers keep every writer honest: a row once synced stays
  marked so, and a change made here always becomes this device's version.
  Sending compares the stamp, so a row changed while it was on its way is
  sent again.
- `CloudSync` decides when: a few seconds after the library changes, every
  minute while the app is on screen, on request, and from the background
  through WorkManager. Pictures and PDFs wait for an unmetered connection
  unless the person asks.
- Settings that sync are stamped rows too (`settings`); `SettingsStore`
  records what the person changes and takes in what other devices changed.
- What arrives reaches an open notebook and the linked folder as it comes: the
  rows first, then each picture or PDF as its file lands, also from a sync that
  then fails. A page, thumbnail or cover drawn without a file is drawn again
  when that file is here.

The app signs in through Google Play services and asks for one scope, the
app data folder (`docs/google-drive-setup.md`). `SyncEngineTest` runs several
simulated devices against one store, editing the same rows at once and in
random order, and checks they end up with the same library.

## Testing

- `core/model`: unit tests for the stroke format (including the vectors in the
  spec and the shared vectors in `docs/spec/fixtures`), eraser and lasso
  geometry, ordering keys, the clock, layout.
- `ios/BanshoModel`: `swift test` checks the Swift port against the same shared
  vectors. The iOS workflow runs it, and builds the app for the simulators and
  for devices, whenever `ios` or `docs/spec` changes.
- `web`: `npm test` checks the TypeScript port against the same shared vectors,
  with the page file, the library store, the open notebook and its history,
  the page layout, the eraser and the editor's chrome. The web workflow
  runs it, and builds the site, whenever `web` or `docs/spec` changes.
- `core/data`: the database, the file store, the linked folder, sync between
  simulated devices and the Drive transport against a stand-in for Drive,
  run under Robolectric.
- `app`: every screen is rendered and every control clicked, under Robolectric
  with real graphics. The same tests write a picture of each state.

The ink engine's native code does not run on a desktop JVM, so those screen
tests stand a picture of a page in for the canvas. The canvas itself has to be
checked on a device.
