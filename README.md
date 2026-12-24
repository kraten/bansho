<a href="https://bansho.kraten.dev"><img src="docs/pictures/cover.webp" width="100%" alt="Bansho on a tablet, open at a handwritten page about photosynthesis, beside a phone showing the shelf of notebooks. Above them: Handwritten notes, free for good."></a>

# Bansho

A free, open source notebook for handwriting, on Android, iPad, iPhone and the
web. No ads, no account to make, and nothing to pay for later.

[Website](https://bansho.kraten.dev) · [Open in your browser](https://bansho.kraten.dev/app/) · [Download](https://github.com/kraten/bansho/releases) · [Roadmap](docs/roadmap.md)

*Bansho* (板書) is the Japanese word for what a teacher writes on the board and
what a student copies down.

## Get Bansho

| Where | How |
| --- | --- |
| **Android** | Download the `.apk` from [Releases](https://github.com/kraten/bansho/releases) and open it. Android 10 or later. |
| **Web** | Open [bansho.kraten.dev/app](https://bansho.kraten.dev/app/). Your notebooks are kept in the browser. |
| **iPad and iPhone** | A test version. Download the `.ipa` from [Releases](https://github.com/kraten/bansho/releases) and install it from a computer: the steps are beside it. iOS 18 or later. |

This is an early version. Expect rough edges, and keep a copy of anything
important.

## What it does

- **Writes like a pen.** A fountain pen that follows your stylus's pressure, a
  ballpoint, a highlighter that stays behind the ink, and an eraser for a whole
  stroke or part of one.
- **Holds more than ink.** Shapes and arrows, typed text, tables, pictures,
  links, videos and stickers, on ruled, grid, dotted, Cornell or blank paper.
- **Lets you change your mind.** Circle anything with the lasso to move, resize,
  turn, recolour or copy it.
- **Works with PDFs.** Write on one you import, and share any notebook as one.
- **Keeps things in order.** Folders, favourites, search, and a trash that
  empties itself after 30 days.
- **Syncs through your own Google Drive**, if you turn it on.
- **Works with Claude**, if you want it to: Claude can read your notes and draw
  in them from your computer. [How to connect it](docs/connecting-claude.md).

<p>
  <img src="docs/pictures/library.webp" width="49%" alt="The library: coloured folders and notebooks, each showing its first page.">
  <img src="docs/pictures/page.webp" width="49%" alt="A shopping list for ramen beside a picture of the bowl, with the tray of pens at the foot.">
</p>

Android has all of it, and can also turn your writing into type and remove a
picture's background. For now the link to Claude is on Android only, and the web
app cannot import a PDF.

## Privacy

Your notes stay on your device. Bansho has no server and no analytics of its
own, and it goes online only for things you start, such as sync or the preview
of a link. Two optional Android tools use Google's ML Kit, which sends Google
usage details but never your writing or your pictures.

[What goes online, and when](docs/privacy.md) covers all of it.

## Build it yourself

**Android** needs JDK 17 and the Android SDK (platform 37.2).

```bash
cd android && ./gradlew :app:assembleDebug
```

**Web** needs Node 22.

```bash
cd web && npm ci && npm run dev
```

**iPad and iPhone** need Xcode 16 or later. Open `ios/Bansho.xcodeproj`, choose
your team, and press Run.

| Folder | What is in it |
| --- | --- |
| [`android`](android) | The Android app, and the connector for Claude |
| [`ios`](ios/README.md) | The iPad and iPhone app |
| [`web`](web/README.md) | The web app and the homepage |
| [`docs/spec`](docs/spec) | The file formats all three share, with test files for each |

Each app is written for its own platform, and all of them read the same notes.
[How it is put together](docs/architecture.md) explains the rest.

## Help out

Bug reports, fixes and translations are welcome. Start with
[CONTRIBUTING.md](CONTRIBUTING.md), and report security problems
[privately](SECURITY.md).

Putting Bansho in the app stores costs money. If you would like to help with
that, you can [donate on Ko-fi](https://ko-fi.com/kraten).

## Licence

[GNU AGPL v3.0](LICENSE). You may use, study, change and share Bansho. If you
share a changed version, or run one as a service, share your changes under the
same licence. Work by others is credited in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
