# Typed words and pictures, version 1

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

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | always 1 |
| 4 | width | the box the words wrap in |
| 4 | height | how tall the words stood when last laid out |
| 4 | fontSize | the size of the letters |
| rest | text | UTF-8, at most 20000 bytes |

The colour of the letters is stored beside these bytes, where a stroke keeps
its colour: one ARGB value. A value with no opacity at all is read as black,
so words are never invisible.

Words are set in the platform's plain sans, aligned to the start of each line,
wrapped at word breaks within the width, with lines 1.25 times the letter size
apart and no extra room above the first line or below the last. `height` lets a
reader place and find the words before laying them out; a reader that lays
them out may use its own measure instead.

A reader refuses (skips, and leaves in storage) bytes that are shorter than
13, longer than 13 + 20000, of another version, or whose sizes are not finite
and above zero.

## Pictures (element kind 4)

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | always 1 |
| 4 | width | the box the picture fills |
| 4 | height | the same |
| 64 | blob | the SHA-256 of the picture file, as 64 lower case hex digits |

The picture itself is a file in the blob store, named by its hash, as an
imported PDF is. It is drawn to fill the box from (0, 0) to (width, height).
A picture whose file carries an orientation tag is turned upright as the tag
says before it is drawn.

The hash becomes a file name, so a reader refuses anything that is not exactly
64 characters of `0`-`9` and `a`-`f`. It also refuses a length other than 73
bytes, another version, and sizes that are not finite and above zero.

A picture whose file is missing is kept and drawn as an empty frame, so it can
still be found and taken away. A file stays in the store while any page's
picture names it.

## Test vectors

Typed words "Hi" in a box 100 wide and 20 tall, at 12 points:

```
01 42c80000 41a00000 41400000 4869
```

A picture with the hash `ab` repeated 32 times, in a box 200 by 150:

```
01 43480000 43160000 6162...6162   (the 64 hash characters as ASCII)
```
