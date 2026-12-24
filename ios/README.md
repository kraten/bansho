# Bansho for iPhone and iPad

One universal app: the same build runs on iPhone and iPad (iOS 18 or later),
opens the same notes as the Android app, and looks and behaves as it does,
screen for screen. Android (`android/`) is the reference: its Compose code
gives the measurements, colours, wording and motion, and its Roborazzi renders
are what the iOS screens are set beside.

## Layout

| Path | What lives there |
| --- | --- |
| `Bansho.xcodeproj` | The app project. Its `Bansho` folder is synchronised: any file added there is part of the app. It also bundles Android's fonts (`android/app/src/main/res/font`) and sticker packs (`android/app/src/main/assets/stickers`) straight from their folders, so both apps carry the same files. |
| `Bansho/App` | The app's entry, its root (the library, then a notebook's editor) and the snapshot runner. |
| `Bansho/UI` | Android's tokens (`Theme`), controls (`Controls`), popups and dialogs (`Overlays`), icons (`Icons`), the tray's art and the strings, generated from Android's `strings.xml` by `tools/make_ios_strings.py`. |
| `Bansho/Library` | The home page: the library of notebooks and folders. `FirstPages` draws the top of each notebook's first page for its card. |
| `Bansho/Editor` | The editor: its bars, the tool tray (`Tray`), the cards that open from them (`Panels`), the selection bar, the session (pages, undo, saving) and the canvas (`Canvas`). |
| `Bansho/Stickers` | The sticker shelf: AFFiNE's four packs, read from their SVG files. |
| `Bansho/Sync` | Google Drive sync in the app: `CloudSync` (when to sync, and how it stands), `GoogleDrive` (signing in), the settings that sync, and the background refresh. |
| `Config` | `Sync.xcconfig`, where the Google client id comes in (see "Google Drive sync"). |
| `BanshoModel` | A Swift package. Its `BanshoModel` library is the document model, with no UI and no rendering, and must match `android/core/model` byte for byte; it also keeps the library on the device. Its `BanshoPencil` library turns Bansho strokes into PencilKit strokes and back. Its `BanshoSync` library is the sync engine and Google Drive's store. All three are tested on the Mac. |

## Building

You need Xcode 16 or later (the project uses the Xcode 16 format).

Run the model tests on the Mac, no simulator needed:

```bash
cd ios/BanshoModel
```

```bash
swift test
```

Run the tests of the editor's logic (the session's undo and live edits,
the selection's frame, the shape tools, restyling, what lies over the ink),
whose sources are linked in from `Bansho`:

```bash
cd ios/EditorTests
```

```bash
swift test
```

Build the app without signing, to check it compiles:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

To run it on your own iPhone or iPad, open `ios/Bansho.xcodeproj` in Xcode,
choose your team under Signing & Capabilities, plug the device in and press
Run. With a free Apple ID the app stops opening after seven days; TestFlight
and the App Store need the paid Apple Developer Program.

## Making the file people install

Each release has an `.ipa`: the app for real devices, not signed, because
whoever installs it signs it with their own Apple Account. Build it from a clean
`main`, with the client id for sync in place (see "Google Drive sync"). The two
stripping settings take this computer's folder names out of the app:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -configuration Release -destination 'generic/platform=iOS' -derivedDataPath /tmp/bansho-ipa CODE_SIGNING_ALLOWED=NO DEPLOYMENT_POSTPROCESSING=YES STRIP_INSTALLED_PRODUCT=YES build
```

```bash
mkdir -p /tmp/bansho-ipa/pack/Payload && ditto --norsrc --noextattr /tmp/bansho-ipa/Build/Products/Release-iphoneos/Bansho.app /tmp/bansho-ipa/pack/Payload/Bansho.app
```

```bash
cd /tmp/bansho-ipa/pack && zip -qryX ../bansho-0.1.0.ipa Payload
```

Its release is tagged `ios-v` and the version. The homepage links to the file by
name and gives its size, both in `web/index.html`.

## Seeing a screen without a device

Debug builds also run on the Mac through Mac Catalyst, which needs no
simulator. A run can be asked to open in a named state (a scene), write the
window to a PNG and quit, so a screen can be set beside Android's render of
the same state:

```bash
xcodebuild -project ios/Bansho.xcodeproj -scheme Bansho -configuration Debug -destination 'generic/platform=macOS,variant=Mac Catalyst' CODE_SIGN_IDENTITY=- CODE_SIGNING_REQUIRED=NO -derivedDataPath /tmp/bansho-dd build
```

```bash
BANSHO_SCENE=editor-tool BANSHO_SNAPSHOT=/tmp/editor.png BANSHO_WINDOW=1280x800 /tmp/bansho-dd/Build/Products/Debug-maccatalyst/Bansho.app/Contents/MacOS/Bansho
```

The library's scenes are named after Android's renders and staged in
`Bansho/Library/LibrarySeed.swift` (`library-sync-mark`, `library-sync-offer`
and the rest of sync among them); `BANSHO_SCENE=library-checks` tries the
library's rules and `library-sync-clicks` and `library-sync-offer-clicks`
press the sync controls, each printing a line per check, with no window to save.
The canvas's scenes are listed in `Bansho/Editor/Canvas/CanvasScenes.swift`;
`BANSHO_SCENE=canvas-web-cards` (or `canvas-vector-items`, `canvas-selection-upright`
and the like) draws one of the canvas's pieces alone, at the size of Android's
render of it, and `BANSHO_GALLERY=<png>` writes it at Android's pixel size.
`BANSHO_DARK=1` puts the dark palette in force. Android's renders are 1280 by
800 dp at twice the scale, the same as this window. `BANSHO_IMPORT=<pdf>` brings
a PDF into the library as if it had been picked. See `Bansho/App/Snapshot.swift`
for the rest. The Mac window keeps a strip at its top for the title bar,
which a tablet does not have.

## Ink

Ink is drawn with PencilKit, Apple's own pen library, for the Apple Pencil's
best feel and lag: one PencilKit canvas spans the whole notebook, laid out and
zoomed as Android lays out and zooms its pages. Bansho still saves its own
samples, not PencilKit's drawing: they are turned into PencilKit strokes to be
drawn and back to be saved, so notes open on Android too. A line may look a
little different there, since each platform's engine shapes it its own way.
A PencilKit point's size is not the width of its line, and a thin one is not
drawn at all, so widths go through `PencilStrokes.pointSize`; a highlighter's
colour is see-through, so what it passes over stays readable.
PencilKit draws only ink, all of it on one layer; shapes, words, pictures,
stickers, web cards and tables are the app's own drawing (`Bansho/Editor/Canvas`),
in their order on the page among themselves. Android stacks ink among them
too; here a thing lies beneath the ink unless it was put over ink already
written, with none written over it since, and goes beneath the ink as soon as
the pen writes on it.

## PDFs

A PDF is brought in as Android brings it in, with the same limits (512 MB,
3000 pages) and a reason for each it refuses (`Bansho/Library/PdfImporter.swift`):
a notebook with a page of plain white paper for each page of the PDF, and one
copy of the PDF kept with it. In the editor the PDF lies in a view of its own
under each page (`PdfPageView`), so writing never draws it again: a small
picture of the whole page, and over it a part as sharp as the screen, never
more than about 50 MB (`PdfPieces`). A notebook written out as a PDF keeps those
pages as they were, words and all, where Android writes pictures of them.

## Matching Android

Every format in `docs/spec` is written first in `android/core/model`, which is
the reference. The Swift package ports it and is checked against the same
vectors as Android, in `docs/spec/fixtures`, and against Android's own tests:
when the two disagree, Swift is wrong.

Not yet on iPhone and iPad: writing to type and taking a picture's
background out (Android does both with Google's ML Kit).

## Google Drive sync

The iPhone and iPad sync with Android and the web through the person's own
Google Drive, exactly as `docs/spec/sync-format.md` says and Android does: the
same files in Drive's hidden app data folder, the same engine step for step
(`BanshoModel/Sources/BanshoSync/SyncEngine.swift`, a port of Android's
`SyncEngine.kt`), the same settings under the same names. Sync runs a few
seconds after each change, every minute while the app is on screen, when the
person asks, as the app is left, and from a background refresh that iOS runs
when it chooses. Pictures and PDFs wait for a connection that is not metered
unless the person asks, so they often come after the page they are on. Each is
told of as it comes, and shows at once in the notebook that is open, its sheet
of pages and its card, without opening anything afresh.

### What the owner sets up

The app signs in with its own OAuth client, of type iOS, in the same Google
Cloud project as the Android app, so both see the same app data folder
(`docs/google-drive-setup.md` sets the project up):

1. In the Google Cloud console, **Credentials**, **Create credentials**,
   **OAuth client ID**, choose **iOS** and enter the bundle id `app.bansho`
   (Debug and Release use the same one).
2. Put its client id in `ios/Config/Sync.local.xcconfig`, which git ignores,
   as one line:
   `GOOGLE_IOS_CLIENT_ID = 1234567890-abc.apps.googleusercontent.com`
3. Build. The id reaches the app as `BanshoGoogleClientID` in its Info.plist.

Google sends the person back to the client id reversed,
`com.googleusercontent.apps.1234567890-abc:/oauthredirect`. The system's
sign-in sheet (`ASWebAuthenticationSession`) catches that itself, so no URL
type needs registering. Without the file the app still builds, and the Sync
dialog and the offer say plainly that sync is not set up in this copy. While
the consent screen is in **Testing**, only its listed test users can connect.

Signing in uses the system's sheet with PKCE, not Google's GoogleSignIn
package: there is nothing to add to the project, the only access asked for is
Drive's app data folder, and every step but the sheet itself is tested on the
Mac.

### Privacy

- Nothing goes online until the person connects an account. There is no
  Bansho server: the app talks only to Google's sign-in, token and Drive
  addresses.
- The only access asked for is `https://www.googleapis.com/auth/drive.appdata`,
  a folder only Bansho can see, which counts toward the person's Google
  storage. Bansho cannot see anything else in their Drive.
- The access token stays in memory. The refresh token is kept in the
  Keychain, for this device only (`AfterFirstUnlockThisDeviceOnly`), so a
  backup never carries it to another device. Disconnecting gives the access
  back to Google and deletes it.
- The device's own id and where it stands with the store are kept in
  Application Support, left out of backups, so a restored backup never
  writes as another device.
- The files in Drive are not encrypted by Bansho (as on Android, see "Not in
  version 1" in the sync spec). The account's email address is shown in the
  Sync dialog and kept on the device, nowhere else.

### How it is tested

- `BanshoModel/Tests/BanshoSyncTests`: Android's `SyncEngineTest` with
  simulated devices, a random three-device run included; Android's
  `DriveStoreTest` against a stand-in for Drive's REST API; the sign-in, token
  and transport code against stand-ins; the store's files and gzip.
- `docs/spec/fixtures/sync`: a store written by Android's engine that the iOS
  tests read into exactly the library Android holds, byte for byte, and the
  same store after an iPad joined and wrote into it, which Android's
  `SharedStoreTest` reads into exactly what the iPad holds.
- `BANSHO_SCENE=sync-checks` runs the app's own part: the settings that sync,
  the editor's saving, which never takes away what another device added, and
  pictures and a PDF that come while their notebook is open. To see the last,
  `notebook-arriving` and `shelf-arriving` with an empty `BANSHO_HOME`: the
  files, and a folder, come after three seconds.

Not tried here: a real sign-in and a round trip through a real Drive, and the
background refresh on a device.
