# The linked folder, version 1

A linked folder holds a copy of a Bansho library in plain files, for other
tools to read and add to: the connector for Claude, scripts, a future desktop
app. The app on the tablet keeps the copy up to date; anything else changes a
notebook by leaving a set of changes in the folder's inbox, which the app
brings in.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/folder/`, checked by
`FolderFormatTest` and `FolderViewTest`. The app's side is `FolderSync` in
`android/core/data`, the connector's is `android/mcp`.

## Who writes what

The folder is meant to pass through ordinary sync tools (Syncthing, Dropbox,
iCloud Drive and the like), which deal badly with two machines writing the
same file. So no file is ever written by two writers:

- **The app** writes everything except the inbox, and deletes files from the
  inbox once it has brought them in.
- **Everything else** only adds new files to the inbox, and never changes a
  file once it is written.

## Layout

```
bansho.json                     the library's folders
About this folder.txt           a note for whoever opens the folder
Organic Chemistry.bansho/       one directory per notebook
    notebook.json               the notebook and its pages
    pages/<page id>.json        what is on each page
    files/<sha-256>.<ext>       pictures and PDFs the pages use
inbox/<stamp>-<word>.json       sets of changes waiting for the app
```

A notebook's directory is named after its title and is renamed when the title
changes; a notebook is known by the id inside `notebook.json`, never by the
name of its directory. Stored files are named by the SHA-256 of their bytes,
in lower case hex, with an extension for whoever opens them by hand. A reader
skips any name starting with a dot: writers use such names for files that are
still being written.

## Files

Every file is a UTF-8 JSON object that opens with the same three fields:

```json
{ "format": "bansho", "kind": "notebook", "version": 1 }
```

`kind` is `library`, `notebook`, `page` or `changes`. A reader refuses a file
of a `version` above the one it knows. Below that, it is forgiving: a record
it cannot understand is skipped, and never takes the rest of the file with it.

| Kind | Fields |
| --- | --- |
| `library` | `folders`: folder records |
| `notebook` | `notebook`: a notebook record; `pages`: its page records |
| `page` | `page`: the page's id; `elements`: element records |
| `changes` | `author`: who made them, in words; `folders`, `notebooks`, `pages`, `elements`: records of each |

## Records

Every record is one row of the library and carries:

| Field | Meaning |
| --- | --- |
| `id` | a lower case UUID, version 7 for anything new |
| `stamp` | the hybrid logical clock stamp of its last change, **as a decimal string**, since stamps are larger than a JavaScript number holds |
| `deleted` | `true` when the row was deleted; absent otherwise |
| `by` | the id of the device that made this version, when known; absent otherwise. Written by [sync](sync-format.md) |

**The newest stamp wins.** Wherever two copies of a row meet (the app's copy
and a set of changes, or two sets), the one with the larger stamp is the row;
the other is ignored. Of two equal stamps the larger `by` wins, compared as
text, an absent one counting as empty. A deletion is a record like any other, so an older copy
cannot bring a deleted row back. A writer must stamp its changes above every
stamp it has read: 48 bits of Unix milliseconds shifted left 16, plus a
counter, as `HlcClock` does, and never below the largest stamp in the folder.

### Folder

`name`, `parent` (a folder id or null), `colour` (an index into the folder
colours, -1 for the one the id picks), `created` (Unix milliseconds).

### Notebook

`title`, `folder` (a folder id or null), `cover` (an index into the cover
colours), `paper` (`blank`, `ruled`, `grid`, `dots`, `cornell`), `tone`
(`white`, `ivory`, `mist`, `night`), `width` and `height` of a new page in
points, `favorite`, `created`, `changed` (when ink or pages last changed) and
`trashed` (when it went to the trash, or null), all times in Unix milliseconds.

### Page

`notebook`, `order` (an ordering key: pages sort by it as plain text, ties by
id, see `OrderKey`), `width` and `height` in points, `paper`, `tone`, and
`pdf` when the page is drawn over a PDF page: `{ "file": <sha-256>, "page": <index from 0> }`.

### Element

`page` (the page id), `z` (stacking order: larger draws on top), `transform`
(six numbers `a, b, c, d, e, f` mapping the element's own space to the page,
`x' = a x + c y + e`, `y' = b x + d y + f`; absent means none), `link` (where a
tap on it leads: a web address, or `bansho://page/<page id>`; absent for
nowhere, see [web-and-table-format.md](web-and-table-format.md)), `type`, and by
type:

| Type | Fields |
| --- | --- |
| `stroke` | `brush` (`pen`, `ballpoint`, `highlighter`), `color`, `size` (full width in points), `shape` (`line`, `arrow`, `rectangle`, `ellipse`, `triangle`, when drawn as one), `samples` |
| `text` | `text`, `width` (the box the words wrap in), `height`, `fontSize`, `color`, `font` (a font's id, as in the text format; absent for the plain sans, and an unknown one is read as it), and when true `autoWidth`, `bold`, `italic`, `underline`, `strike`, and `align` (`center` or `end`; absent for start) |
| `sticker` | `sticker` (`<pack>/<name>`), `width`, `height`, `tint` (absent for none) |
| `image` | `file` (sha-256 of a file in `files/`), `width`, `height`, and `erased` when something has been erased from it: a list of `{ "radius": r, "points": [[x, y], ...] }` in the picture's own box, oldest first (see [the picture format](text-and-image-format.md)); a damaged entry is passed over |
| `shape` | `kind` (`rectangle`, `diamond`, `ellipse`, `triangle`, `line`), `width` and `height` for a box or `points` (`[[x, y], ...]`) for a line, `stroke`, `fill` (absent for none), `fillStyle` (`solid`, `hachure`, `cross-hatch`), `strokeWidth`, `strokeStyle` (`solid`, `dashed`, `dotted`), `roughness` (0 to 2), `roundEdges`, `opacity` (0 to 100), `seed`; a line also `lineType` (`straight`, `curved`, `elbow`), `startHead` and `endHead` (`none`, `arrow`, `triangle`, `dot`, `bar`). See [shape-format.md](shape-format.md) |
| `web` | `kind` (`link`, `card`, `video`), `url`, `title`, `description`, `site`, `image` (sha-256 of a preview picture in `files/`; absent for none), `width`, `height` |
| `table` | `rows`, `columns`, `columnWidths` (left to right), `rowHeights` (top to bottom), `cells` (`[["a", "b"], ["c", "d"]]`, row by row), `fontSize`, `header` (the first row is headings), `color` |

`samples` is the stroke's samples in the [stroke format](stroke-format.md),
base64 encoded. Colours are `#AARRGGBB` text; `#RRGGBB` is read as opaque.
Sizes and coordinates are page points (1/72 inch). Everything, highlighter
ink included, is drawn in order of `z`, the largest on top. A deleted element needs
only `id`, `page`, `stamp` and `deleted`.

## Changes

A set of changes is one file in `inbox/`, named
`<largest stamp, 20 digits>-<random hex>.json` so names sort in the order the
changes were made. To add something, write a record with a new id; to change
something, write the whole record again with a newer stamp; to remove it,
write `"deleted": true` with a newer stamp. Write the file under a name
starting with a dot and rename it when complete.

The app reads the inbox while it is open, applies each set row by row, writes
its copy with the changes in it, and only then deletes the set. A set that
cannot be read yet (perhaps still arriving) is left for next time.

Until the app has brought a set in, a reader sees the library as it will be
by laying every set in the inbox over the app's copy, newest stamp winning:
`FolderView` does exactly this.
