# Third-party notices

Bansho is licensed under the GNU AGPL v3.0. It includes or depends on the
following work by others.

## Bundled in this repository

### AFFiNE edgeless toolbar (design and artwork)

- Files: `android/app/src/main/kotlin/app/bansho/ui/editor/tray/TrayArt.kt`,
  `android/app/src/main/kotlin/app/bansho/ui/editor/tray/ToolTray.kt`
- What was taken: the layout, measurements, colours and behaviour of the tool
  tray, and the pencil, highlighter, eraser and shape drawings, redrawn from
  the SVG originals as canvas paths. No AFFiNE code is linked or compiled in.
- Source: https://github.com/toeverything/AFFiNE at commit
  `753aae75b3f9125fe0b36efdae5eea426a551153`, directories
  `blocksuite/affine/widgets/edgeless-toolbar`, `blocksuite/affine/gfx/brush`
  and `blocksuite/affine/gfx/shape`
- Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates
- Licence: MIT

> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

### rough.js and Excalidraw (how shapes are sketched)

- Files: `android/core/model/src/main/kotlin/app/bansho/model/geometry/Sketcher.kt`
  follows the way rough.js draws a hand-drawn line, ellipse and curve (its
  constants and random number generator included); the shape options and the
  light background colours follow Excalidraw's.
- rough.js: Copyright (c) 2019 Preet Shihn. Excalidraw: Copyright (c) 2020
  Excalidraw. Both under the MIT License, whose text is given for AFFiNE above.

### Gradle wrapper

- Files: `android/gradlew`, `android/gradlew.bat`,
  `android/gradle/wrapper/gradle-wrapper.jar`
- Copyright the Gradle authors
- Licence: Apache License 2.0

## Libraries the Android app links against

These are downloaded at build time and are not stored in this repository.

| Library | Licence |
| --- | --- |
| AndroidX (Activity, Core, Lifecycle, DataStore, Room, Input) | Apache 2.0 |
| Jetpack Compose and Material 3 | Apache 2.0 |
| Jetpack Ink (`androidx.ink`) | Apache 2.0 |
| Kotlin standard library, kotlinx.coroutines and kotlinx.serialization | Apache 2.0 |

## Libraries the connector for Claude links against

The connector in `android/mcp` runs on a computer, not on the tablet.

| Library | Licence |
| --- | --- |
| Kotlin standard library and kotlinx.serialization | Apache 2.0 |
| Apache PDFBox, FontBox and PDFBox IO | Apache 2.0 |
| Apache Commons Logging | Apache 2.0 |

Used for testing only: JUnit 4 (EPL 1.0), Truth (Apache 2.0), Robolectric
(MIT), Roborazzi (Apache 2.0).

Apache 2.0 licensed code may be combined into a work under the AGPL v3.0.

### AFFiNE sticker packs

- Files: `android/app/src/main/assets/stickers/` (229 drawings in four packs:
  Cheeky Piggies, Contorted Stickers, Paper, Arrows)
- Source: https://github.com/toeverything/AFFiNE,
  `packages/frontend/templates/stickers/*/Content`, commit
  `753aae75b3f9125fe0b36efdae5eea426a551153`
- Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates.
- Licence: MIT, as AFFiNE's `LICENSE` gives for content outside its server
  directories. That file excepts third-party components; nothing in the
  repository marks these drawings as third-party.
- Imported by `tools/import_affine_stickers.py`, which records what was left
  out (AFFiNE's own logo, one leftover working file) and what was renamed.
