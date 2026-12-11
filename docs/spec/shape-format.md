# Shapes and lines, version 1

A shape or a line drawn with a style (element kind 5): a rectangle, diamond,
ellipse or triangle in a box, or a line through points with heads at its
ends, the way a whiteboard draws them. Unlike ink it is kept as what it is,
so a line can be stretched and bent while its arrowhead keeps its size.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/VectorCodec.kt` and
`geometry/Sketcher.kt`, checked by `VectorTest`.

## What is stored

The element's transform places it on the page, turned perhaps, but never
enlarged: an enlargement is made by changing the box or the points, so the
outline keeps its width. Its own space has the box from (0, 0) to
(width, height), or the line's points. Integers are big-endian; a float is
the bits of an IEEE 754 single.

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | always 1 |
| 1 | kind | 1 rectangle, 2 diamond, 3 ellipse, 4 triangle, 5 line |
| 1 | flags | bit 0: round edges |
| 1 | strokeStyle | 0 solid, 1 dashed, 2 dotted |
| 1 | roughness | 0 drawn with a ruler, 1 a steady hand, 2 a quick one |
| 1 | fillStyle | 0 solid, 1 hachure, 2 cross-hatch |
| 1 | opacity | 0 to 100 |
| 1 | lineType | 0 straight, 1 curved, 2 elbow |
| 1 | startHead | 0 none, 1 arrow, 2 triangle, 3 dot, 4 bar |
| 1 | endHead | as startHead |
| 4 | strokeColor | ARGB |
| 4 | fillColor | ARGB; fully transparent for none |
| 4 | strokeWidth | page points |
| 4 | seed | picks the wobble of a hand-drawn outline |
| 4 | width | the box, for a shape; 0 for a line |
| 4 | height | |
| 2 | count | points, for a line (2 to 512); 0 for a shape |
| 8 each | x, y | the points, in turn |

The outline colour is also stored beside these bytes, where a stroke keeps its
colour, and its width where a stroke keeps its size.

A reader refuses bytes of another version, an unknown kind, a box that is not
positive, a line of fewer than two points, a length that does not match the
count, or numbers that are not finite. Unknown style values fall back to the
first of their kind.

## How it is drawn

The look follows Excalidraw, which draws with the rough.js library: with a
roughness above 0, each straight stroke is a cubic from end to end with its
middle bowed aside and its ends moved a little, drawn twice; an ellipse is a
curve through points round it, each a little off, twice; rounded corners are
part of one unbroken stroke per pass. The random numbers come from a Lehmer
generator (`state = state * 48271`, 32-bit, the value `(state & 0x7FFFFFFF) / 2^31`)
seeded with the element's seed, so a shape looks the same every time and on
every device. Every platform must port `Sketcher.kt` as it is, consuming the
random numbers in the same order.

- A dashed or dotted outline is drawn in one pass, half a point wider.
- Shapes smaller than 15 points across wobble less, as Excalidraw's do.
- Round corners are a quarter of the short side, at most 32 points (half the
  short side for a diamond or a triangle).
- A hachure background is strokes at 49 degrees, four outline widths apart,
  half the outline's width; cross-hatch adds the same at right angles.
- A line's arrowhead is `9 + 3 x strokeWidth` points long, whatever the
  line's length, at 25 degrees either side.
- A curved line runs through its points as a Catmull-Rom curve. An elbow line
  runs from its first point to its last in right angles: across, down and
  across again when the two are further apart across than down, otherwise
  down, across and down; its middle point, if any, says where it turns.
- The opacity applies to the shape as a whole.
