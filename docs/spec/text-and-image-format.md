# Typed words and pictures

These are the byte formats of what typed words and placed pictures store about
themselves on a page. Every Bansho app, on every platform, must write and read
exactly these, so that a note written on one device shows the same words and
pictures on another.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/TextCodec.kt`, checked by
`TextAndImageCodecTest`.

Where an element sits on the page, how large it has been made and how it is
stacked are stored beside these bytes, as for a stroke or a sticker: the
element's transform maps its own space to the page, and its z orders it among
the page's other elements. All sizes are page points (1/72 inch), in the
element's own space. Integers are 32 bits, big-endian; a size is the bits of an
IEEE 754 single.

## Typed words (element kind 3)

Plain words in the plain sans are written as version 1, as they always were;
words with a font, a look or a width that follows them as version 2.

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | 1, or 2 |
| 4 | width | the box the words wrap in |
| 4 | height | how tall the words stood when last laid out |
| 4 | fontSize | the size of the letters |
| 1 | flags | version 2 only: 1 the width follows the words, 2 bold, 4 italic, 8 underline, 16 strike-through; other bits are passed over |
| 1 | align | version 2 only: 0 start, 1 centre, 2 end; any other is read as start |
| 1 | fontLength | version 2 only: the length of the font's id, 0 to 40 (0 the plain sans) |
| fontLength | font | version 2 only: the font's id, printable ASCII |
| rest | text | UTF-8, at most 20000 bytes |

A box whose width follows its words is as wide as its longest line, up to the
page's margin, where its words wrap; a box whose width was set by hand keeps
it. Bold and italic are drawn so even in a font carried in one weight.

A font's id is one of those the app carries, grouped as sans serif, serif,
monospace, handwriting and display, all under the SIL Open Font License:
`open-sans`, `lato`, `montserrat`, `nunito`, `poppins`, `work-sans`,
`source-sans-3`; `merriweather`, `lora`, `playfair-display`, `eb-garamond`,
`libre-baskerville`, `crimson-pro`; `roboto-mono`, `source-code-pro`,
`ibm-plex-mono`, `courier-prime`, `space-mono`; `caveat`, `patrick-hand`,
`indie-flower`, `shadows-into-light`, `kalam`, `dancing-script`,
`gloria-hallelujah`, `architects-daughter`; `lobster`, `bebas-neue`,
`pacifico`, `abril-fatface`, `righteous`, `fredoka`. An id a reader does not
know is read as the plain sans, so the words are never lost.

The colour of the letters is stored beside these bytes, where a stroke keeps
its colour: one ARGB value. A value with no opacity at all is read as black,
so words are never invisible.

Words are set in their font, or the platform's plain sans, aligned to the start of each line,
wrapped at word breaks within the width, with lines 1.25 times the letter size
apart and no extra room above the first line or below the last. `height` lets a
reader place and find the words before laying them out; a reader that lays
them out may use its own measure instead.

A reader refuses (skips, and leaves in storage) bytes that are shorter than
13, of a version other than 1 or 2, whose sizes are not finite and above zero,
whose font (version 2) is longer than 40, cut short or not printable ASCII,
or whose words run past 20000 bytes.

## Pictures (element kind 4)

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | 1, or 2 for a picture something has been erased from |
| 4 | width | the box the picture fills |
| 4 | height | the same |
| 64 | blob | the SHA-256 of the picture file, as 64 lower case hex digits |
| 4 | count | version 2 only: how many erasures follow, 1 or more |

Each erasure, in version 2:

| Bytes | Field | Meaning |
| --- | --- | --- |
| 4 | radius | how far the eraser cleared to either side, in the picture's own box units |
| 4 | points | how many points follow, 1 or more |
| 8 each | x, y | the eraser's path through the picture's own box, from (0, 0) to (width, height) |

An erasure clears the picture along its path, a stroke `2 × radius` wide with
round ends; one point clears a dot. Erasures are kept with the picture, oldest
first, and the picture's file is never changed: a copy of the same file on
another page is untouched, and undoing erasing only takes erasures away. A
picture keeps at most 20000 points of erasing in all.

The picture itself is a file in the blob store, named by its hash, as an
imported PDF is. It is drawn to fill the box from (0, 0) to (width, height).
A picture whose file carries an orientation tag is turned upright as the tag
says before it is drawn.

The hash becomes a file name, so a reader refuses anything that is not exactly
64 characters of `0`-`9` and `a`-`f`. It also refuses bytes left over or
missing, another version, sizes that are not finite and above zero, and an
erasure with no points, a radius that is not finite and above zero, a point
that is not finite, or more points of erasing than a picture keeps. A picture
nothing has been erased from is written as version 1, as it always was.

A picture whose file is missing is kept and drawn as an empty frame, so it can
still be found and taken away. A file stays in the store while any page's
picture names it.

## Test vectors

Typed words "Hi" in a box 100 wide and 20 tall, at 12 points:

```
01 42c80000 41a00000 41400000 4869
```

The same, in Lora:

```
02 42c80000 41a00000 41400000 00 00 04 6c6f7261 4869
```

The same, bold, in the plain sans, its width following its words:

```
02 42c80000 41a00000 41400000 03 00 00 4869
```

A picture with the hash `ab` repeated 32 times, in a box 200 by 150:

```
01 43480000 43160000 6162...6162   (the 64 hash characters as ASCII)
```

The same picture with one erasure, a dot at (10, 20) cleared 5 to either side:

```
02 43480000 43160000 6162...6162 00000001 40a00000 00000001 41200000 41a00000
```
