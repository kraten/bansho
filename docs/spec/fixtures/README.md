# Shared vectors

Every Bansho app checks itself against these files, so that a note written on
one device reads back the same on another. Each file covers one format in
`docs/spec`:

| File | Format | Checked by |
| --- | --- | --- |
| `strokes.json` | `stroke-format.md` | `SharedStrokeVectorsTest` on Android, `SharedStrokeVectorsTests` on iPhone and iPad, `sharedStrokeVectors.test.ts` on the web |
| `sync/android/` | `sync-format.md` | a small sync store written by Android's `SyncFixturesTest`, which a web device joins in `syncInterop.test.ts` |
| `sync/web/` | `sync-format.md` | a sync store written by the web's `syncInterop.test.ts`, which `SyncFixturesTest` on Android reads back value by value |

A file lists **valid** cases, each with its bytes and what they hold, and
**invalid** cases, each with bytes a reader must refuse without crashing. An
app passes when it reads every valid case to its values, writes those values
back to exactly the same bytes, and refuses every invalid case.

Android's `core/model` is the reference implementation. A new case is added
here together with the Android test that proves it, and every other app must
then pass it too. Changing an existing case changes the format: that needs a
new format version, not an edit.

The two sync stores are written by the tests that own them when their
directory is missing, and checked against what that code writes otherwise:
delete a directory to write it afresh, then run the other platform's test.
