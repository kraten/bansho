# Sticker format, version 1

This is the byte format of what a sticker on a page stores about itself. Every
Bansho app, on every platform, must write and read exactly this, so that a note
written on one device shows the same sticker on another.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/StickerCodec.kt`, and the
test vector at the end of this document is checked by its unit tests.

## What is stored

A sticker on a page stores which picture it is, not the picture. The art comes
with the app, in `android/app/src/main/assets/stickers/`.

| Field | Meaning |
| --- | --- |
| name | which picture: `<pack>/<sticker>`, as `stickers/index.json` lists it |
| width, height | the picture's box in page points (1/72 inch), in the element's own space |

Where the sticker sits on the page, how large it has been made and how it is
stacked are stored beside these bytes, the same way as for a stroke: the
element's transform maps its own space to the page, and its z orders it among
the page's other elements. The picture is drawn to fill the box from (0, 0) to
(width, height) before that transform.

## Colour

A sticker's colour is stored beside these bytes too, where a stroke keeps its
own: one 32-bit ARGB value.

- `0` means the picture is drawn as it was drawn.
- Any other value is a tint: every fill and every line of the picture is done
  in that colour instead of its own. Shadows keep theirs.
- A tint only applies to a pack that `stickers/index.json` marks `tintable`:
  line art of a single colour, such as the arrows. For any other pack a
  reader ignores the stored value and draws the picture as it is. It still
  keeps the value when it writes the element back.

## Layout

```
byte    version   always 1
int32   width     the bits of an IEEE 754 single, big-endian
int32   height    the same
bytes   name      ASCII, to the end of the data
```

## Rules for readers

- A name is two words joined by exactly one `/`. A word is made of lower-case
  letters `a` to `z` and digits, in groups joined by single hyphens. The whole
  name is at most 96 bytes. Anything else is not a name, and the element is
  skipped. This rule is a safety rule: the name becomes part of a file name.
- Width and height must be finite and greater than zero. A reader may clamp
  them to a sane range (the reference keeps them between 1 and 4000 points).
- A version other than 1, or data too short to hold a name, is skipped.
- Skipped never means deleted. An element a reader cannot show stays in
  storage untouched. That covers a damaged row, a sticker from a pack this
  version does not carry, and a kind of element it has never heard of. A later
  version, or another device, may know it.

## Rules for writers

- A sticker's name, once shipped, never changes and is never given to another
  picture. New art gets a new name.

## Test vector

The sticker `paper/star` in a box 120 by 90.5 points:

```
01
42 F0 00 00
42 B5 00 00
70 61 70 65 72 2F 73 74 61 72
```
