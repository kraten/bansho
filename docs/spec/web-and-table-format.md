# Links, web cards and tables, version 1

These are the byte formats of what web cards and tables store about themselves
on a page, and how any element says where a tap on it leads. Every Bansho app,
on every platform, must write and read exactly these.

The reference implementation is
`android/core/model/src/main/kotlin/app/bansho/model/WebElement.kt` and
`TableElement.kt`, checked by `WebAndTableTest`.

As for every element, where it sits on the page and how it is stacked are
stored beside these bytes: its transform maps its own space to the page, and
its z orders it among the page's other elements. Sizes are page points (1/72
inch) in the element's own space. Integers are big-endian; a float is the bits
of an IEEE 754 single. A string is a 16-bit unsigned length followed by that
many bytes of UTF-8.

## Where an element leads

Any element, of any kind, may carry a link beside its bytes: a text of at most
2048 characters, with no spaces or control characters, that is one of

- a web address: `http://` or `https://`, then a host with a dot in it;
- a page of the same notebook: `bansho://page/<page id>`.

Anything else is not a link, and a reader drops it, keeping the element. A
linked element shows a small chain mark at its top right corner; a tap on the
mark, or on the element while the notebook is locked for reading, goes there.
A page that has since been deleted is said to be gone, and nothing happens.

## Web cards (element kind 6)

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | always 1 |
| 1 | kind | 1 link, 2 card, 3 video |
| 4 | width | the box the card fills |
| 4 | height | the same |
| string | url | the web address, as for a link above |
| string | title | at most 300 characters are kept |
| string | description | at most 600 |
| string | site | the site's name, at most 120 |
| string | image | the SHA-256 of a preview picture in the blob store, or empty |

- A **link** is the title (or, when it has none, the address) as underlined
  words after a chain mark.
- A **card** shows the picture at its left, cropped to fill, then the title,
  the description and the site.
- A **video** is a YouTube address. It shows its picture with a play mark,
  then the title and the channel or site. A tap on it plays the video in the
  YouTube app, or on YouTube in the browser where the app is not installed.

A tap on a link or a card opens the address in the browser.

The title, description, site and picture are what the page said about itself
when the card was made (its Open Graph tags, or its `<title>`), fetched once
and kept, so the card looks the same offline and forever after. Nothing is
fetched again to show it.

A reader refuses (skips, and leaves in storage) bytes of another version or
kind, a box that is not finite and above zero, an address that is not a web
address, and an image that is not 64 characters of `0`-`9` and `a`-`f`.

## Tables (element kind 7)

| Bytes | Field | Meaning |
| --- | --- | --- |
| 1 | version | always 1 |
| 1 | rows | 1 to 60 |
| 1 | columns | 1 to 20 |
| 1 | flags | bit 0: the first row is headings |
| 4 | fontSize | the size of the letters |
| 4 × columns | widths | each column's width, left to right |
| 4 × rows | heights | each row's height, top to bottom |
| string × rows × columns | cells | each cell's words, row by row |

The colour of the words and rules is stored beside these bytes, as for typed
words. Each cell's words are set as typed words are, in a box 6 points in from
every side of the cell, heading words in bold over a light tint of the colour.
Inner rules are the colour at 35% opacity, the frame round the table at 60%.
A row is at least `1.25 × fontSize + 12` tall; when its words need more, it
grows.

A reader refuses bytes of another version, rows or columns out of range, or
fewer or more bytes than the counts say; it brings widths, heights and the
letter size into their ranges rather than refusing them.
