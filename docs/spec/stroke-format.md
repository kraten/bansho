# Stroke format, version 1

This is the byte format of one stroke's samples. Every Bansho app, on every
platform, must write and read exactly this, so that a note written on one
device is redrawn identically on another.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/StrokeCodec.kt`, and the
test vectors at the end of this document are checked by its unit tests. More
vectors, valid and invalid, are in `fixtures/strokes.json`; every app checks
itself against them (see `fixtures/README.md`).

## What is stored

A stroke is stored as the raw samples the pen produced, never as a finished
outline. Each sample has:

| Field | Unit | Always present |
| --- | --- | --- |
| x, y | page points (1/72 inch), in the element's own space | yes |
| t | milliseconds since the first sample | yes |
| pressure | 0 to 1 | only if the device reported it |
| tilt | radians, 0 (upright) to pi/2 (flat) | only if reported |
| orientation | radians, 0 up to but not including 2 pi | only if reported |

The colour, width and kind of brush are stored beside the samples, not inside
this format.

## Layout

All integers are variable-length ("varint", unsigned LEB128: seven bits per
byte, least significant group first, high bit set on every byte except the
last). Signed values are zigzag encoded first: `(n << 1) ^ (n >> 31)`.

```
byte    version     always 1
byte    flags       bit 0  pressure present
                    bit 1  tilt present
                    bit 2  orientation present
                    bit 3  reserved, must be 0
                    bits 4-5  input tool: 0 unknown, 1 mouse, 2 touch, 3 stylus
                    bits 6-7  reserved, must be 0
varint  count       number of samples, at most 1 000 000
then, count times:
  zigzag  x delta             in 1/100 of a point
  zigzag  y delta             in 1/100 of a point
  varint  t delta             in milliseconds, never negative
  zigzag  pressure delta      in 1/1023 steps        only if bit 0
  zigzag  tilt delta          in 1/1000 of a radian  only if bit 1
  zigzag  orientation delta   in 1/1000 of a radian  only if bit 2
```

Every delta is against the previous sample. The first sample is a delta
against zero.

## Rules

- **Quantising.** A value is multiplied by its step count and rounded to the
  nearest integer, with exact halves rounded toward positive infinity
  (`floor(v + 0.5)`).
- **Pressure** is clamped to 0..1 before it is quantised.
- **Time** never decreases. A writer must refuse samples that go back in time.
- **The input tool matters.** Brushes may behave differently for a stylus than
  for a finger, so the tool is part of what is needed to redraw the stroke.

## Reading safely

Stroke bytes can come from a damaged file or, once sync exists, from another
device. A reader must reject, without crashing:

- a version other than 1
- any reserved flag bit set
- a count above 1 000 000, or one that needs more bytes than are present
  (each sample is at least three bytes)
- a varint longer than 32 bits
- input that ends early, or has bytes left over after the last sample

A stroke that fails to decode is skipped. It must never stop the rest of the
page from loading.

## Test vectors

Two samples, no optional channels, tool unknown:

| x | y | t |
| --- | --- | --- |
| 0 | 0 | 0 |
| 1.5 | -0.25 | 8 |

```
01 00 02 00 00 00 AC 02 31 08
```

One sample at (2, 3), t = 0, pressure 1.0, tool unknown:

```
01 01 01 90 03 D8 04 00 FE 0F
```

The same sample written with a stylus (tool 3, so the flags byte is 0x31):

```
01 31 01 90 03 D8 04 00 FE 0F
```
