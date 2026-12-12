# Bansho on the web

Bansho's web client: a page to write on in the browser, with a pen, a mouse or
a finger, saved as Bansho strokes. It has just started.

It is local only. There are no accounts and no analytics, and the page never
talks to a server: what you write is kept in this browser's own storage, and
leaves it only when you save a copy yourself. The deployed site enforces this
with a content security policy (`public/_headers`) that lets the page reach no
server at all.

## What it does today

- **One scratch page**, A4, the same shape of page file as the iPhone and iPad
  app's scratch page. It is kept in the browser and comes back when you return.
- **A pen** that answers to a stylus's pressure where the browser reports it,
  **a ballpoint** of one width, and **a
  highlighter** that multiplies into the page, so writing under it stays dark.
  Each has Android's ten inks and six widths.
- **An eraser** that takes whole strokes, in three sizes, and a stylus's
  eraser end.
- **Undo and redo**, and keys: Ctrl or Cmd+Z, Shift for redo; P, B, H and E
  for the tools; Ctrl or Cmd+S to save a copy, +O to open one.
- **Open a page file** (or drop one on the window) written by this app or the
  iPhone and iPad app, and **save a copy** of the page as a file.
- Moving round the page: the wheel scrolls, Ctrl or a trackpad pinch zooms,
  two fingers move and zoom, the middle button or Space drags. Once a pen has
  been seen, a finger only moves the page, so a resting hand never writes.

## How it is made, and why

Plain TypeScript built by [Vite](https://vite.dev), tested with
[Vitest](https://vitest.dev). No framework: the page is one canvas and a
handful of controls, so a framework would add more than it saves. Vite turns
it into static files (about 40 KB of script) that any static host can serve,
and Vitest runs the model's tests in Node with the same module setup.
Everything the app itself uses is written here; the only packages are the
build and test tools.

| Path | What lives there |
| --- | --- |
| `src/model` | The document model, ported from `android/core/model`: the stroke format (`strokeCodec.ts`), brushes, ids, the page file. No browser APIs. |
| `src/ink` | Drawing strokes on a canvas, and turning pointer events into samples. |
| `src/app` | The editor and its history, the canvas and its input, keeping the page in the browser. |
| `src/ui` | The tray, the bars and the drawings of the tools. |
| `test` | The model's tests, including the shared vectors in `docs/spec/fixtures`. |
| `public` | Icons, and the response headers for Cloudflare Pages. |

**Strokes are byte for byte the same as Android's.** The stroke format
(`docs/spec/stroke-format.md`) is quantised in 32-bit floats on Android, so the
port does its arithmetic with `Math.fround` and rounds as Kotlin's
`roundToInt` does, and keeps samples in `Float32Array` and `Int32Array`. It
reads every valid case in `docs/spec/fixtures/strokes.json` to its samples,
writes them back to exactly the same bytes, and refuses every invalid case.
Android's `StrokeCodec.kt` is the reference: if the two ever disagree, this
port is wrong.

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

The other formats (text, pictures, shapes), a library of notebooks, and then
reading the same Google Drive folder as the other apps, once sync has been
tried on Android. See `docs/roadmap.md`.
