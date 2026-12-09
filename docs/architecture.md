# Architecture

## One document format, native apps

Bansho is a native app on each platform rather than one shared codebase,
because pen latency and feel are decided by how close the app sits to the
platform. What the apps share is the document format and the rules for
changing it. Those are specified in `docs/spec` and implemented first in
`android/core/model`, which is pure Kotlin with no Android in it, so the rules
are plain to read and port.

## A stroke is its samples

A stroke is stored as the raw samples the pen produced plus a brush
description. The visible outline is regenerated from those on every device.
Three constants pin that regeneration down so it cannot drift between devices
or zoom levels:

- the page unit is one point, 1/72 inch
- the ink engine is told one unit is 1/72 inch long, whatever the screen
- samples are passed through the storage format before the first redraw, so
  what is on screen was generated from the same numbers that are on disk

On Android the outline is generated and drawn by Jetpack Ink
(`androidx.ink`). Its geometry core is open source C++, which is the planned
route for iOS and web to match it exactly.

## Local first, sync ready

Everything is stored on the device in one SQLite database (Room). No feature
needs a network. The schema is built for sync that does not exist yet:

- every row is keyed by a UUID version 7, so two offline devices never mint
  the same key
- every row carries a hybrid logical clock stamp; the larger stamp wins
- deletions are tombstones until every device has seen them
- pages are ordered by keys that allow inserting between two neighbours
  without renumbering
- imported files are stored once, under the SHA-256 of their contents

Ink is append-mostly. Erasing part of a stroke removes that stroke and adds
the pieces left over, in one transaction. Moving a selection changes six
numbers per stroke, not its samples.

## The Android app

```
android/
  core/model   document model, geometry, formats        (JVM, no Android)
  core/data    Room database, blob store, PDF import     (Android library)
  app          canvas, editor, library, export           (application)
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

## Testing

- `core/model`: unit tests for the stroke format (including the vectors in the
  spec), eraser and lasso geometry, ordering keys, the clock, layout.
- `core/data`: the database and file store, run under Robolectric.
- `app`: every screen is rendered and every control clicked, under Robolectric
  with real graphics. The same tests write a picture of each state.

The ink engine's native code does not run on a desktop JVM, so those screen
tests stand a picture of a page in for the canvas. The canvas itself has to be
checked on a device.
