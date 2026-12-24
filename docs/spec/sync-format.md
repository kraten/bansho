# Sync, version 1

Sync keeps one Bansho library on every device a person uses: notebooks,
folders, pages, everything on the pages, the pictures and PDFs they show,
and some settings. It needs no server of Bansho's. The library is kept in
storage the person already has, today a hidden folder in their own Google
Drive, and every device reads and writes plain files there.

Two devices can change the same notebook while both are offline. When they
sync, both end up with the same library, with nothing to resolve by hand:
for every row, the newest change wins.

The reference implementation is
`android/core/data/src/main/kotlin/app/bansho/data/sync/`, checked by
`SyncEngineTest`, which runs simulated devices against one store and makes
them edit the same rows at once. The file formats are in
`android/core/model/src/main/kotlin/app/bansho/model/sync/`.

## The store

A store is a flat set of named files. Names use `/` to group them, but a
store may keep them flat. A device needs five things from it: list every
name, read a file, create a file, replace a file it wrote, delete a file.
Nothing else is assumed: no folders, no renames, no locks, no transactions,
and a listing may lag behind a file just written.

On Google Drive the store is the app data folder (`appDataFolder`, scope
`https://www.googleapis.com/auth/drive.appdata`). It belongs to the Google
Cloud project, so every Bansho client of that project (Android, iOS, the
web) sees the same files, and nothing else on the account can. Drive allows
two files with one name; a reader takes either, since every file below is
either written once by one device or identical whoever writes it.

## Who writes what

No file is ever written by two devices, so two devices can never undo each
other's writes and no file needs a lock:

- A device writes only files carrying its own id: its sets of changes, its
  note about itself, the snapshots it makes.
- A stored file (`blobs/`) is named by the SHA-256 of its bytes, so any
  device writing it writes the same bytes.
- `store.json` is the same from every writer.

Each device has an id of its own, a lower case UUID version 7 made when the
app is installed. It is never copied to another device, not even by a
backup.

## Layout

```
store.json                                   what the store holds
devices/<device>.json                        each device's note about itself
log/<device>/<sequence>.json.gz              each device's sets of changes
snapshot/<stamp>-<device>/manifest.json      a compacted copy of the library, written last
snapshot/<stamp>-<device>/<part>.json.gz     its parts
blobs/<sha-256>                              pictures and PDFs
```

`<sequence>` counts a device's sets of changes from 1, written as 12
decimal digits. `<stamp>` is a clock stamp as 20 decimal digits, so
snapshots sort in the order they were taken. `<sha-256>` is 64 lower case hex
digits. A reader ignores any name it does not recognise.

## Files

Files ending `.json.gz` are gzip-compressed UTF-8 JSON, `.json` files are
plain UTF-8 JSON. Every JSON file opens with the three fields of the
[linked folder](folder-format.md):

```json
{ "format": "bansho", "kind": "changes", "version": 1 }
```

A reader refuses a file of a higher `version` than it knows, and stops
syncing until it is updated rather than guess. Below that it is forgiving: a
record it cannot understand is skipped, never the whole file.

| File | Kind | Fields |
| --- | --- | --- |
| `store.json` | `store` | `encryption`: `"none"` |
| `devices/<device>.json` | `device` | `id`, `name` (as the person would know it), `platform` (`android`, `ios`, `web`), `app` (the app's version), `seen` (Unix milliseconds of its last sync), `wrote` (its last sequence), `read` (for each other device, the last sequence it has brought in) |
| `log/...` and snapshot parts | `changes` | `author`, `device`, `folders`, `notebooks`, `pages`, `elements`, `settings` |
| `manifest.json` | `snapshot` | `device`, `stamp`, `app` (version code of the app that wrote it), `covers` (for each device, the sequence up to which the snapshot holds its changes), `parts` (the part file names) |

`store.json` exists for what comes later: when a store can be encrypted, it
says so there, and a device that cannot decrypt stops instead of writing
plain files beside encrypted ones.

## Records

Folders, notebooks, pages and elements are the records of the
[linked folder](folder-format.md#records), with one more field:

| Field | Meaning |
| --- | --- |
| `by` | the id of the device that made this version of the row |

A setting is a record of its own:

| Field | Meaning |
| --- | --- |
| `key` | which setting, see below |
| `value` | its value, as text |
| `stamp`, `by` | as for every record |
| `deleted` | `true` when the setting went back to its default; `value` is then absent |

### The newest version wins

Of two versions of a row, the one with the larger `stamp` wins. Equal stamps
come from two devices that changed the same row within the same millisecond:
then the larger `by`, compared as text, wins, and an absent `by` counts as
the empty text. The loser is dropped, whichever order the two arrive in, so
every device that has seen both keeps the same one. That is the whole merge.

A deletion is a version like any other, so an older copy can never bring a
deleted row back. A device keeps the deletion of a row it never had, for the
same reason.

Stamps are hybrid logical clock values, as in the linked folder: 48 bits of
Unix milliseconds shifted left 16, plus a counter. A device stamps every
change above every stamp it has issued or read, so a change made after
seeing another device's change always wins over it.

### Settings

A setting syncs only if the person would want it the same everywhere.
Appearance and whether a pen has been seen stay on each device; the tool in
hand is not kept at all. Values use the text the Android app stores; a reader that cannot
read a value keeps its default.

| Key | Value |
| --- | --- |
| `tools.pen`, `tools.ballpoint`, `tools.highlighter`, `tools.shape`, `tools.arrow`, `tools.text` | a preset: colours as hex, comma separated, then the chosen colour's index, then sizes in points, comma separated, then the chosen size's index, the four joined by `\|` |
| `tools.textFont` | a font id, as in the [text format](text-and-image-format.md) |
| `tools.shapeKind` | a shape id |
| `tools.shapeLook`, `tools.arrowLook` | fill colour as hex, fill style id, stroke style id, roughness, round edges (1 or 0), opacity, joined by `\|` |
| `tools.arrowKind` | line type id, start head id, end head id, joined by `,` |
| `tools.eraserMode` | `stroke` or `precise` |
| `tools.eraserSize` | index of the eraser size |
| `tools.fingers` | what a finger does on the page |
| `notebooks.pageFlow` | `vertical` or `horizontal` |
| `notebooks.locked.<notebook id>` | `true`: the notebook opens for reading only. Unlocking deletes the setting |
| `library.sort` | `recent`, `name` or `created` |
| `library.newPaper`, `library.newTone` | paper template and tone of a new notebook |
| `library.newLandscape`, `library.newLetter` | `true` or `false` |
| `library.newCover` | index of a new notebook's cover colour |

A setting a device has never changed from its default is not written at all,
so a new device can never reset another device's choices to the defaults.

## Syncing

A device syncs in this order. Every step can stop half way, by a crash or a
lost connection, and the next sync simply carries on: nothing is applied
twice in a way that matters, and nothing is lost.

1. **List** every name in the store.
2. **Bring in.** For each other device, read its sets of changes after the
   last one brought in, in sequence order, and apply every record by the rule
   above. A set is only ever read after the one before it: if the next one is
   missing from the listing, wait for the next sync, unless a snapshot covers
   it (see below). Remember, per device, the last sequence brought in.
3. **Fetch files.** Download every stored file a live row uses and the device
   lacks. Check its SHA-256 against its name and drop it if they differ.
4. **Send files.** Upload every stored file a live row uses that is not in the
   store yet, before any record that uses it.
5. **Send changes.** Write every row changed on this device since its last
   sync as the next sets of changes in its own log, at most 1,000 records to
   a set. Take the next sequence from the listing, never from memory alone, so
   a set that was written but not confirmed is never written over.
6. **Mark sent.** A row is marked sent only if it has not changed again since
   it was read in step 5.
7. **Write its note**, `devices/<device>.json`.

Pictures and PDFs can be large. The Android app skips steps 3 and 4 on a
metered connection unless the person asks for a sync, and catches up on the
next sync over Wi-Fi.

A device joining a store for the first time brings in the newest snapshot
first, then the sets of changes after it. If the device already has a
library, everything in it is sent, so joining merges two libraries rather
than replacing either.

## Compaction

Logs only grow. Once a device has brought in more than 200 sets of changes
since the newest snapshot, or written more than 50 of its own, and the newest
snapshot is more than an hour old, it writes a snapshot: every row it holds,
deleted ones included, in parts of at most 2,000 records, and then
`manifest.json`. A snapshot without a manifest is unfinished and is ignored.

`covers` names, for every device, the last set of changes the snapshot's
writer had brought in, and for the writer itself its own last set. Every row
of every set up to those sequences is in the snapshot, at that version or a
newer one.

Each device then removes its own files a snapshot has made unneeded, once the
newest snapshot is a day old (so a device in the middle of reading them can
finish):

- its sets of changes up to what the newest snapshot covers for it, if that
  snapshot was written by an app at least as new as its own, so no record was
  dropped by an app that could not read it;
- its own older snapshots, and its unfinished ones.

A device whose next set of changes is gone from some log brings in the
newest snapshot, which covers it, and carries on from there.

Deletions are kept in snapshots. They are small, and a device that has been
away for months still needs them.

## Not in version 1

- **Encryption.** The files are as private as the person's Drive. A later
  version can encrypt them with a key only the person's devices hold;
  `store.json` is where that will be declared.
- **Removing stored files** that no row uses any more. They are kept.
- **Sharing a notebook** with someone else, and editing it together live.
