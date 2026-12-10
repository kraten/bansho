# Bansho with Claude

Claude can read your notebooks, answer questions about them, and write and
draw in them: typed notes, boxes and arrows, mind maps, highlights. It works
through a small program on your computer, the Bansho connector, which speaks
the Model Context Protocol that Claude Desktop and Claude Code use.

```
tablet: Bansho  <->  a folder, synced  <->  computer: connector  <->  Claude
```

The app on the tablet does not go online for this. It keeps a copy of your library in a
folder you choose; a sync app of your choosing carries that folder to your
computer; the connector reads it there and leaves Claude's changes in it; the
sync app carries them back, and Bansho brings them in.

## 1. Link a folder on the tablet

In the library, open the menu (the three dots, top right) and choose
**Linked folder**, then **Choose folder**. Make a new folder for it, for
instance `Documents/Bansho`. Bansho copies every notebook into it at once and
keeps the copy up to date from then on.

## 2. Sync that folder to your computer

Any app that keeps a folder in step both ways will do. Syncthing is free, open
source and sends your files straight from tablet to computer with no account
and no cloud in between:

1. Install Syncthing on the computer (syncthing.net) and Syncthing-Fork on the
   tablet (F-Droid or Google Play).
2. Pair the two, then share the tablet's `Documents/Bansho` folder with the
   computer as a **Send & Receive** folder.

Apps that sync with Google Drive, Dropbox or OneDrive work too, as long as
they sync both ways.

Use one tablet per linked folder.

## 3. Build the connector

You need JDK 17 or later.

```bash
cd android
```

```bash
./gradlew :mcp:installDist
```

The connector is now in `android/mcp/build/install/bansho-mcp`. Its program is
`bin/bansho-mcp` (`bin\bansho-mcp.bat` on Windows). You can move that whole
directory anywhere.

## 4. Connect Claude

Point the connector at the folder as it is on your computer.

**Claude Code**:

```bash
claude mcp add bansho -- /full/path/to/bansho-mcp/bin/bansho-mcp --folder "/full/path/to/Bansho"
```

**Claude Desktop**: open Settings, Developer, Edit Config, and add Bansho to
`claude_desktop_config.json`, then restart Claude Desktop:

```json
{
  "mcpServers": {
    "bansho": {
      "command": "/full/path/to/bansho-mcp/bin/bansho-mcp",
      "args": ["--folder", "/full/path/to/Bansho"]
    }
  }
}
```

## 5. Ask

- "What did I write about enzyme kinetics in Biochemistry?"
- "Make me five exam questions from the last three pages of Organic Chemistry."
- "On a new page in Biology, draw a mind map of the cell."
- "Highlight the definition on page 4 and add a short summary under it."

What Claude adds shows up in Bansho once the folder has synced and the app is
open, on the page itself if you have it open. It is ordinary ink and text:
erase it, move it or recolour it like your own.

## What Claude can do

| Tool | What it does |
| --- | --- |
| `list_notebooks` | Lists your notebooks, their pages and folders |
| `read_notebook` | An outline of a notebook, page by page, with all typed text |
| `view_page` | Looks at a page as a picture, handwriting included, with rulers to point by |
| `search_notes` | Finds titles, folders and typed text |
| `list_elements` | Everything on a page, with ids and places |
| `create_notebook`, `add_page` | Makes notebooks and pages |
| `draw` | Rectangles, ellipses, diamonds, triangles, lines and arrows (straight, curved or elbowed), sketched like a whiteboard's with backgrounds and styles; freehand lines, highlights and text, with labels; tables, web links and YouTube videos |
| `link` | Makes things lead to a web address or to another page of the notebook |
| `erase`, `move_elements`, `edit_text` | Erases, moves, turns and edits what is on a page; text can be set in any of the app's fonts, by name |
| `arrange` | Brings things to the front or forward, sends them backward or to the back |

Typed words, the words in tables and the titles of links are read and
searched as text. Handwriting is read by looking at the page, so it is not
searchable as text.
Stickers show to Claude as outlines with their names.

## Privacy

The connector runs on your computer, reads and writes only the folder you give
it, and makes no network connections of its own. Anything a tool hands to
Claude, such as a picture of a page it looked at, becomes part of your
conversation with Claude, like anything else you share in a chat. Claude only
sees the pages it asks for while you talk to it.

## How it works

The folder format is described in [spec/folder-format.md](spec/folder-format.md).
The connector never changes the app's files: every change it makes is a new
file in the folder's `inbox`, which the app applies, newest change winning,
and then removes. That is what makes it safe to pass the folder through any
sync tool.
