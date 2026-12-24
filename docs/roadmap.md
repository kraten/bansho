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

Built on Android and the web: each person's own Google Drive, in its hidden
app data folder, free and without conflicts ([sync-format.md](spec/sync-format.md),
[google-drive-setup.md](google-drive-setup.md)). Next:

- end-to-end encryption, with a key only the person's devices hold
- removing pictures and PDFs from Drive once no notebook uses them
- other stores through the same engine, such as iCloud for people with only
  Apple devices

Realtime collaboration comes after plain sync is solid.

## Other platforms

- **iPad and iPhone**, one native app on the same document format, started
  in `ios`: the project builds for both, strokes read and write exactly as
  on Android, checked against the shared vectors in `docs/spec/fixtures`, and
  a scratch page saves PencilKit ink as Bansho strokes. Next
  are the other formats, then the library, the editor and sync. Ink is drawn
  with PencilKit, by the owner's choice: notes are shared with Android through
  the same saved samples, and a line may look a little different from how
  Android draws it.
- **Web**, in `web` as a static site: the Android app in the browser, with
  the library and notebooks of pages, the same tray, bars, selection and
  pages overview, strokes read and written exactly as on Android (checked
  against the shared vectors in `docs/spec/fixtures`), one undo history for a
  notebook, sharing as a PDF made in the browser, and sync through the same
  Google Drive folder as the other apps, proven against stores Android and the
  iPad wrote. It goes online only for sync, once turned on, and to fetch a
  YouTube video's title and picture as it is added; it fetches no previews of
  other web pages and cannot take a picture's background out. Next are trying
  sync against a real Google account, a quieter way to renew Google's access
  than a tap after each hour (the browser has no Play services to do it), and
  snapping while sizing. Its homepage is https://bansho.kraten.dev, and the app is
  at https://bansho.kraten.dev/app/.

## Later

- Audio recording tied to the timeline of a page
- Handwriting search
- AI features, opt-in and clearly separated. The first is in: a linked
  folder and a connector that let Claude read and draw in notebooks
  ([claude.md](connecting-claude.md))

## How it stays free

No ads and no selling of data, ever. Sync runs on each person's own Google
Drive, so it costs Bansho nothing to run. The plan is donations plus purely
cosmetic extras, such as alternative app icons. Nothing that helps you study goes behind a payment.
