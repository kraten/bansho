# Bansho on the web

Bansho's web client: the same app as on Android, in the browser. A library of
notebooks, and notebooks of pages to write and draw on with a pen, a mouse or
a finger, saved in Bansho's own formats. It looks and works as the Android
app does, screen for screen.

It is local only. There are no accounts and no analytics, and the page never
talks to a server: notebooks are kept in this browser's own storage
(IndexedDB) and leave it only as a PDF you share yourself. The deployed site
enforces this with a content security policy (`public/_headers`) that lets the
page reach no server at all.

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
  notebook, as on Android. That is the only time the web goes online.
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
- **Sync** with a linked folder or Google Drive: next, once it has been tried
  on Android.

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
| `src/store` | The library in IndexedDB: folders, notebooks, pages, what is on them and the files they use, with the linked folder's record fields. |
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

This checks the types, then writes the site to `web/dist`: plain files with
relative paths, which work from any folder of any static host. To look at the
build under the same headers Cloudflare Pages will send, content security
policy included:

```bash
npm run preview
```

## Deploy it to Cloudflare Pages

Nothing is deployed from this repository yet; this is how to do it once there
is a Cloudflare account to deploy to.

In the Cloudflare dashboard, create a Pages project connected to this
repository, with:

| Setting | Value |
| --- | --- |
| Framework preset | None |
| Root directory | `web` |
| Build command | `npm run build` |
| Build output directory | `dist` |
| Environment variable | `NODE_VERSION` = `22` |

`public/_headers` is copied into `dist`, and Pages sends those headers with
every page.

Or from a computer, with Cloudflare's own command line tool, after a build:

```bash
npx wrangler pages deploy dist --project-name bansho
```

The first run asks you to sign in to Cloudflare in the browser.

## What comes next

Reading the same Google Drive folder as the other apps, once sync has been
tried on Android, and deploying to Cloudflare Pages. See `docs/roadmap.md`.
