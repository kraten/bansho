# Bansho on the web

The site at https://bansho.kraten.dev has three pages:

- `/`, the homepage (`index.html`, `src/site/`): white paper, with a painted
  landscape ruled like a notebook at its head, in the clouds and at its foot.
  No painting ends in an edge: each thins out into the page. The app stands in
  the first of them. Further down the app's own editor runs in a tablet's
  frame, on a notebook kept in memory only (`library.ts`, `book.ts`): it is
  fetched as the visitor comes near, a mouse or a pen writes at once, and on a
  touch screen it sleeps until "Tap to write" is pressed, so that it never
  holds the page still. The papers, shapes and stickers on the cards are drawn
  by the app's own painters, and the cards move one after the other, never two
  at once (`turns.ts`); one the visitor has used stays as they left it. What
  moves once, the ticks on the shopping list (`sync.ts`) and the name in the
  foot (`kanji.ts`), is whole until the visitor is known to be on the way to
  it (`arrive.ts`), and so is what rises out of the folder at the foot of the
  page: one of the app's own, in one of its colours, with a screen in it for
  each place to get Bansho.
  - Installing: Bansho is in neither app store, so its download buttons open
    a folder of steps over the page (`ways.ts`, the two `<dialog>`s in
    `index.html`). The files are assets of the releases on GitHub. The
    addresses and sizes are written in the page: change them with every
    release, and take "no cloud sync yet" out of the iPad and iPhone steps
    with their first file that has it.
  - Donations: the stores cost money, and the page asks for help with that.
    `DONATE_AT` in `src/site/donate.ts` is the one address. While it is empty
    a build leaves out every part that asks, and development shows them all
    the same.
  - Handwriting: `src/site/hand.json` is Kalam traced into pen strokes by
    `dev/handwriting.html`.
  - The README's cover: `docs/pictures/cover.webp` is `dev/cover.html`, set from
    this page's paintings, headline face and screenshots. `?social` is the wider
    cut GitHub shows when the repository is shared (`social.jpg`).
  - Pictures: the paintings in `src/site/pictures/` were made with an image
    generator. `app-*.webp` there are screenshots of
    `dev/library.html?reset&notes`, twice as sharp: the shelf at 1280 by 800
    and the page at 1120 by 720, the phone's at 412 by 860. The shopping list
    (`app-list*.webp`, the notebook "Ramen") is taken at 1120 by 800, and on the
    phone zoomed in to 212%, without the note that says so; `sync.ts` holds
    where the page stands in both, for the ticks. `android.webp` is the
    notebook "Cabin trip" on an upright tablet, 760 by 1100. `ipad.webp` and
    `iphone.webp` are the iOS app itself, run on a Mac on the same notebooks
    written out as a linked folder: "Sketchbook" at 820 by 1180, and the shelf
    at 393 by 852. The coin over the jar (`coin.webp`) is a picture of its own,
    so that it can drop. The shelf and the
    upright tablet are taken
    with a safe area above it (16 pixels, 8 on the phone), so that its head
    stands as far from the top as from the sides. Take them again when the
    app's look changes.
  - Headlines: Cooper* (`src/site/fonts/`, SIL Open Font License).
- `/app/`, the app (`app/index.html`, `src/main.ts`), described below. An old
  link to the app's former address, `/#/notebook/...`, opens there.
- `/privacy/`, the privacy page (`privacy/index.html`), which Google's
  consent screen links to.

Bansho's web client: the same app as on Android, in the browser. A library of
notebooks, and notebooks of pages to write and draw on with a pen, a mouse or
a finger, saved in Bansho's own formats. It looks and works as the Android
app does, screen for screen.

It is local first. There are no accounts of Bansho's and no analytics:
notebooks are kept in this browser's own storage (IndexedDB) and leave it only
as a PDF you share yourself, or, if you turn sync on, for a hidden folder in
your own Google Drive, the one the Android app syncs with. The page goes
online for exactly two things the person starts: that sync, once it is turned
on, and a YouTube video's title and picture, fetched once when a YouTube
address is added. The deployed site enforces this with a content security
policy (`public/_headers`) that lets the page reach Google's sign-in, Drive's
API and those two YouTube addresses, and nothing else.

## What it does today

- **The library**, as on Android: notebooks and folders, favourites, the
  trash, search, sorting, covers, paper and page size for a new notebook,
  light or dark. A page written on the web's first, single scratch page moves
  into a notebook called "Scratch page".
- **Notebooks of pages**, laid out as Android lays them out: down the screen
  with a gap between pages, the page filling the width at 100%, or across,
  one page at a time, turned by a swipe, the wheel or the pages overview. The
  address keeps the notebook and the page in view (`#/notebook/<id>/<page>`),
  so the browser's back and forward work. What is written is saved once the
  pen pauses, and at once when the notebook is left or the tab is put away; a
  save that fails says so.
- **The editor's chrome**, Android's: the bars at the top (back, the pages,
  add a page, "2 of 5", the lasso, undo, redo, the page's paper, the lock and
  the notebook's menu), the pages overview with each page drawn small (add,
  copy, move, re-paper, delete), the paper card, the lock that leaves only
  reading, the zoom note that returns to fit width, renaming, and sharing as
  a PDF, made in the browser.
- **One undo history for the whole notebook**, as Android keeps it: ink,
  pages added, copied, moved, re-papered and deleted, all undone and redone in
  order. Two fingers tapped undo, three redo.
- **The tray**, Android's: a pen that answers to a stylus's pressure, a
  ballpoint and a highlighter with Android's inks and widths; an eraser that
  takes whole strokes or only what it passes over, and clears pictures where
  it passes; shapes and arrows, sketched exactly as Android sketches them;
  typed words in the 32 fonts Android carries; pictures from a file; links;
  tables; stickers and arrow stickers.
- **Picking things up**, as on Android: the lasso, a tap with it, a tap with
  the shape or arrow tool on a shape or a line, or a pen held still on
  anything but handwriting. Then the selection bar beside it: style and fill
  for shapes and arrows, colour, the font and look of words, rows and columns
  of a table, a link to a page or a web address, arrange, duplicate, delete
  and done. The frame moves, turns by its knob and sizes by its corner; a
  lone shape stretches to any width and height; a line has handles at its
  ends and its middle (pull the middle to curve it); a box of words has
  handles at its sides to set its width.
- **Tables** are typed into a cell at a time with the text tool. **Links**
  follow on a tap of their mark: a page of the notebook is turned to, a web
  address opens in a new tab. A video card opens on YouTube.
- **Keys**: Ctrl or Cmd+Z, Shift for redo; P, B, H, E, R (shapes), A
  (arrows), T (text) and L (lasso) for the tools; Ctrl or Cmd+A to select
  everything on the page in view, +D to duplicate, Delete to delete; Escape
  closes what is open first.
- **Sync with Google Drive**, as on Android: the same notebooks, pages, ink,
  pictures, PDFs, pens and notebook settings on the web, the Android app and
  the iPhone and iPad app. See "Sync" below.
- **Nothing is lost on the way through.** Kinds of element from a newer app
  are kept whole: shown as a named frame, movable with the lasso, and written
  back as they came, with any field this app does not know.

## What it leaves out, and why

- **Previews of web pages.** Android fetches a page once to show its title and
  picture. A browser may not read other sites' pages, so on the web a link is
  a line of linked words and a link asked for with a preview is a card showing
  its address. YouTube is the exception: it lets a browser read a video's
  description and picture, so a YouTube address becomes a video card with its
  title, channel and still, fetched once as it is added and kept with the
  notebook, as on Android. Besides sync, that is the only time the web goes
  online.
- **Taking a picture's background out.** Android uses Google's subject finder
  on the device; there is no such thing in a browser, so the button is not
  shown.
- **Writing to type** (Android reads handwriting with Google's recogniser) and
  **PDF import**, for the same reason and because neither has been ported.
- **Snapping** while sizing or turning: the guides Android shows when a
  selection lines up with the page's edges or with something else, and the
  letter sizes a box of words settles on. A turn still settles on every
  eighth of a circle.
- **A shared PDF is pictures of the pages**, at 150 dots to the inch, not the
  vector PDF Android writes.
- **A linked folder**, Android's open copy of the library for Claude and
  other tools: a browser cannot keep a folder on the computer in step.

## Sync

Sync keeps one library on every device, through the person's own Google
Drive, in its hidden app data folder: the same store, written the same way, as
the Android app's (`docs/spec/sync-format.md`), so a browser, a tablet and an
iPad can share one folder. Each browser is a device of its own, with an id (a
UUID version 7) made the first time it connects and kept in this browser
only. Two devices can change the same notebook while both are offline; when
they sync, the newest change of each row wins, the same on every device, with
nothing to resolve by hand.

What syncs: folders, notebooks, pages and everything on them, element by
element, with deletions; the pictures and PDFs pages use; and the settings a
person wants the same everywhere: the pens and tools, which way pages run,
locked notebooks, what a new notebook is made with and how the library is
sorted. Light or dark and the tool in hand stay with each device.

When it syncs: a few seconds after a change, when the tab comes back into
view, every minute while it is in view, and when asked. Only one tab of a
browser syncs at a time (Web Locks); the others follow how it went.

How it signs in: with Google Identity Services' token model, asking for one
thing only, `https://www.googleapis.com/auth/drive.appdata`. Google's script
(`https://accounts.google.com/gsi/client`) is loaded only when the person
turns sync on, or has it on: a first visit never reaches Google. Google gives
a token that lasts an hour; it is kept in this browser and used only with
Google's own addresses. When it runs out, Bansho asks Google for a new one
quietly if the browser lets Google's window open (just after a tap); if not,
the mark at the head of the library says **Sign in**, and one tap there asks
again. Disconnecting gives the access back; what is in Drive stays for the
other devices.

The pieces, in `src/sync`: `records.ts` and `format.ts` read and write the
files exactly as Android's `FolderFormat` and `SyncFormat` do, gzip by the
browser's own `CompressionStream`; `engine.ts` is Android's `SyncEngine`, step
for step, over the library store's `LibrarySync` side; `drive.ts` talks to
Drive's REST API with `fetch` (the app data folder, multipart and resumable
uploads); `google.ts` signs in; `cloud.ts` decides when to sync, as Android's
`CloudSync`; `settings.ts` writes the settings in Android's own values.

**A web device and an Android device share a folder, and the tests prove
it.** `test/sharedStore.test.ts` joins the store Android's sync engine wrote,
and the same store after an iPad joined it (`docs/spec/fixtures/sync/android`
and `ios`), from an empty web library, and holds exactly the library each of
them held. `test/syncInterop.test.ts` joins a store Android wrote with a
snapshot and an element of every kind, and writes one of the web's own, which
Android's `SyncFixturesTest` reads back value by value. `test/syncEngine.test.ts`
is Android's `SyncEngineTest`: simulated devices editing the same rows offline
against one store, which must always end up the same. `test/driveStore.test.ts`
runs the engine through a stand-in for Drive's REST API.

### Setting sync up

Sync needs an OAuth client in the same Google Cloud project as the Android
app (`docs/google-drive-setup.md`), so both see the same app data folder. A
copy of the site built without one shows the Sync screens but says plainly
that sync is not set up on that copy, and never reaches Google.

1. In the Google Cloud console, in the project the Android app uses,
   **APIs and services**, **Credentials**, **Create credentials**,
   **OAuth client ID**, type **Web application**.
2. Under **Authorised JavaScript origins**, add every address the site is
   served from: `https://bansho.kraten.dev`,
   `https://bansho.kratenhq.workers.dev` while that address still serves it,
   and `http://localhost:5173` for working on it
   (`npm run dev`); add `http://localhost:4173` too to try a build with
   `npm run preview`. No redirect address is needed.
3. In **Google Auth Platform**, **Data access**, make sure the scope
   `https://www.googleapis.com/auth/drive.appdata` is listed (it already is
   if the Android app was set up). While the app is in **Testing**, only its
   test users can connect.
4. Give the site the client's id (it is not a secret, and appears in the
   built page) as `VITE_GOOGLE_CLIENT_ID`, when it is built:
   - working on it: a file `web/.env.local` (never committed) holding
     `VITE_GOOGLE_CLIENT_ID=<id>.apps.googleusercontent.com`, then
     `npm run dev`;
   - for the live site: build with the id set (in `web/.env.local`, or
     `VITE_GOOGLE_CLIENT_ID=<id> npm run build`), then deploy again (see
     "Deploy it"), since it is read when the site is built.

## How it is made, and why

Plain TypeScript built by [Vite](https://vite.dev), tested with
[Vitest](https://vitest.dev). No framework: each screen is a canvas and the
controls round it, so a framework would add more than it saves. Vite turns it
into static files (about 340 KB of script, 115 KB compressed, and the fonts
beside it) that any static host can serve,
and Vitest runs the model's tests in Node with the same module setup.
Everything the app itself uses is written here; the only packages are the
build and test tools.

| Path | What lives there |
| --- | --- |
| `src/main.ts` | The app: the address says which screen shows, the library or a notebook. |
| `src/model` | The document model, ported from `android/core/model`: the stroke format (`strokeCodec.ts`), shapes and their sketcher (`vector.ts`, `sketcher.ts`), the eraser's geometry (`eraser.ts`), brushes, ids, order keys, the hybrid clock, the page file. No browser APIs. |
| `src/store` | The library in IndexedDB: folders, notebooks, pages, what is on them and the files they use, with the linked folder's record fields, and what sync needs: a stamp per element, kept deletions, unsent marks and settings. |
| `src/sync` | Sync with Google Drive: the store's files, the engine, Drive, Google sign-in, when to sync, and the settings that sync. |
| `src/library` | The library screen. |
| `src/app` | The open notebook and its history (`notebook.ts`), the pages on screen and their input (`surface.ts`, `layout.ts`), what the handles and the selection bar do (`edits.ts`, `selection.ts`), typing, the tools, sharing as a PDF, and the editor screen that holds them together (`editorScreen.ts`). |
| `src/editor` | The editor's chrome: the bars, menus, selection bar and its cards, the pages overview, the dialogs and the selection's frame. |
| `src/tray` | The tool tray and every card that opens from it. |
| `src/ink` | Drawing strokes, shapes, words, pictures, web cards, tables and paper on a canvas, and placing new things. |
| `src/stickers` | The sticker shelf. |
| `src/ui` | Icons and the colour, corner and type tokens shared by every screen. |
| `dev` | Pages for checking parts by eye while working, served at `/dev/...`. |
| `test` | The tests, including the shared vectors in `docs/spec/fixtures`. |
| `public` | Icons, and the response headers for Cloudflare Pages. |

The fonts for typed words are not copied here: `vite.config.ts` serves the
Android app's own files from `android/app/src/main/res/font` while you work
and writes them beside the page in a build, so a build needs the whole
repository, not only this folder.

**Strokes are byte for byte the same as Android's.** The stroke format
(`docs/spec/stroke-format.md`) is quantised in 32-bit floats on Android, so the
port does its arithmetic with `Math.fround` and rounds as Kotlin's
`roundToInt` does, and keeps samples in `Float32Array` and `Int32Array`. It
reads every valid case in `docs/spec/fixtures/strokes.json` to its samples,
writes them back to exactly the same bytes, and refuses every invalid case.
Android's `StrokeCodec.kt` is the reference: if the two ever disagree, this
port is wrong.

**Shapes are the same to the last bit.** `docs/spec/shape-format.md` asks
every platform to port `Sketcher.kt` as it is, so `sketcher.ts` reproduces its
32-bit float arithmetic with `Math.fround` and draws the random numbers in the
same order. Its tests hold numbers taken from running the Kotlin code itself.

**The line is the web's own.** Each platform shapes the visible line itself
from the same samples and brush, so a stroke may look a little different here
than on Android or an iPad. Every finished stroke passes through the stored
format before it is drawn again, so what stays on screen is what is saved.

## Run it

You need Node.js 22 (the version is in `.node-version`).

```bash
cd web
```

```bash
npm ci
```

```bash
npm run dev
```

Then open the address it prints. To use a tablet or phone on the same network
with its own pen, run `npm run dev -- --host` and open the network address.

Run the tests:

```bash
npm test
```

## Build it

```bash
npm run build
```

This checks the types, then writes the site to `web/dist`: plain files whose
addresses start from the site's root, so the homepage and the app share one
copy of the fonts and stickers. Serve it from the root of a domain or
subdomain of its own. To look at the
build under the same headers Cloudflare sends, content security policy
included:

```bash
npm run preview
```

## Deploy it

The site is served at **https://bansho.kraten.dev**, and still at
https://bansho.kratenhq.workers.dev. Cloudflare Pages is now part of
Cloudflare Workers, so it is served as a Worker named `bansho` with static
assets and no code of its own: `wrangler.jsonc` points it at the build in
`dist/` and gives it `bansho.kraten.dev` as a custom domain, which needs the
`kraten.dev` zone in the same Cloudflare account (deploying then makes its DNS
record and certificate), and Cloudflare sends the headers in `public/_headers`
(copied into `dist/` by the build) with every file, content security policy
included. Nothing is deployed on its own: to put a new build up, from this
folder, with Cloudflare's command line tool signed in to the account:

```bash
npm run build
```

```bash
npx wrangler@4 deploy
```

The first run on a computer asks you to sign in to Cloudflare in the browser.
The build needs the whole repository, since it serves the Android app's fonts
and stickers. To build on every push instead, connect the `bansho` Worker to
this repository in the Cloudflare dashboard (Workers Builds) with the root
directory `web`, the build command `npm run build`, and `VITE_GOOGLE_CLIENT_ID`
as a build variable for sync.

## What comes next

Trying sync against a real Google account and Drive (it is tested against
stand-ins for Google and Drive, and against stores Android and the iPad
wrote). See `docs/roadmap.md`.
