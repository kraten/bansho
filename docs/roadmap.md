# Roadmap

Ordered by what a student misses most. Nothing here is a promise of a date.

## Next on Android

1. **Device pass on Samsung tablets.** Latency, palm rejection and S Pen
   behaviour measured and tuned on real hardware. Until this is done the
   canvas is verified by build and by reading, not by hand.
2. **Text boxes and images** on the page.
3. **Lossless PDF export.** Today pages that sit on an imported PDF are
   exported with the original page as an image. The goal is to copy the
   original PDF pages across untouched and draw the ink over them as vectors.
4. **Sharper zoom on imported PDFs.** Render the visible region in tiles
   instead of the whole page at a capped size.
5. **Backup file.** Export and import a notebook as a single file, so moving
   devices does not depend on anything else.
6. **Drag to reorder pages**, straight-line snapping, hold-to-shape.

## Sync

The data model is ready for it; the service is not chosen. Requirements:

- open source and self-hostable, so nobody is locked in
- opt-in, with the app fully usable without an account
- a free tier that is honest about what storage costs

Realtime collaboration comes after plain sync is solid.

## Other platforms

- **iPad and iPhone**, native, on the same document format. The ink geometry
  must match Android's exactly; the plan is to share the open source C++ core
  that Jetpack Ink is built on.
- **Web**, with login, once sync exists.

## Later

- Audio recording tied to the timeline of a page
- Handwriting search
- AI features, opt-in and clearly separated. The first is in: a linked
  folder and a connector that let Claude read and draw in notebooks
  ([claude.md](connecting-claude.md))

## How it stays free

No ads and no selling of data, ever. Running sync costs money, mostly for
storing imported PDFs. The plan is donations plus purely cosmetic extras, such
as alternative app icons. Nothing that helps you study goes behind a payment.
