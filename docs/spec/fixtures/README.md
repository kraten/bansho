# Shared vectors

Every Bansho app checks itself against these files, so that a note written on
one device reads back the same on another. Each file covers one format in
`docs/spec`:

| File | Format | Checked by |
| --- | --- | --- |
| `strokes.json` | `stroke-format.md` | `SharedStrokeVectorsTest` on Android, `SharedStrokeVectorsTests` on iPhone and iPad, `sharedStrokeVectors.test.ts` on the web |
| `sync/android/`, `sync/ios/` | `sync-format.md` | `SharedStoreTest` on Android, `SharedStoreTests` on iPhone and iPad, `sharedStore.test.ts` on the web |
| `sync/android-snapshot/` | `sync-format.md` | a store written by Android's `SyncFixturesTest`, with a snapshot and an element of every kind, which a web device joins in `syncInterop.test.ts` |
| `sync/web/` | `sync-format.md` | a store written by the web's `syncInterop.test.ts`, which `SyncFixturesTest` on Android reads back value by value |

A file lists **valid** cases, each with its bytes and what they hold, and
**invalid** cases, each with bytes a reader must refuse without crashing. An
app passes when it reads every valid case to its values, writes those values
back to exactly the same bytes, and refuses every invalid case.

Android's `core/model` is the reference implementation. A new case is added
here together with the Android test that proves it, and every other app must
then pass it too. Changing an existing case changes the format: that needs a
new format version, not an edit.

## One sync store, three apps

`sync/` holds sync stores written by the apps themselves, so each app proves
it reads what the others write. `sync/android/store/` is a store Android's
engine wrote: a folder, a notebook holding one of every kind of thing on a
page, a picture, a deletion and two settings. `sync/ios/store/` is that same
store after an iPad joined it, read everything, and wrote its own changes: a
rename, two things moved, a stroke erased, a new folder, a new page with
words, a shape and a picture of its own, and two settings. Beside each store,
`library.json` is the whole library its writer held afterwards, every row in
id order as a set of changes. A reader passes when, after one sync from an
empty library, it holds exactly that library; the web's `sharedStore.test.ts`
joins both.

`sync/android-snapshot/` and `sync/web/` prove the same across a snapshot
and every kind of element: Android's `SyncFixturesTest` writes the first and
reads the second, and the web's `syncInterop.test.ts` reads the first and
writes the second.

These are written by the tests, not by hand: a test writes its store when
the directory is missing and reads it when it is there. To write
`android/` and `ios/` afresh, delete them, run Android's `SharedStoreTest`,
then the iOS `SharedStoreTests`, then Android's again. To write
`android-snapshot/` or `web/` afresh, delete it and run the test that writes
it, then the other platform's.
