# Contributing to Bansho

Thank you for helping. Bansho exists so students do not have to pay to take
notes, and every fix makes it better for them.

## Before you start

- For a bug, open an issue with what you did, what you expected and what
  happened. Device model and Android version matter a great deal for pen
  problems.
- For anything larger than a small fix, open an issue first so the approach
  can be agreed before you spend time on it.
- For a security problem, do not open an issue. Follow [SECURITY.md](SECURITY.md).

## Setting up

You need JDK 17 and the Android SDK with platform 37.2. Then:

```bash
cd android
```

```bash
./gradlew :app:assembleDebug
```

## What a change needs

1. **Tests.** Logic in `core/model` and `core/data` is unit tested. Screens are
   tested by rendering them and clicking their controls. A change to either
   comes with a test that would have failed before it.
2. **A passing build.** Run this before you push:

   ```bash
   ./gradlew :core:model:test :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug
   ```

3. **No new permissions and no network calls** without a discussion first.
   Going online only for what a person starts is a feature, and everything that
   does is listed in [docs/privacy.md](docs/privacy.md).
4. **No new dependency** without a reason in the pull request. Each one is
   code we ship to students and have to keep safe.

## Rules that protect people's notes

- The stroke format in `docs/spec` is a contract between platforms. Changing
  it means a new version number, a migration, and updated test vectors.
- A database schema change ships with a Room migration and a migration test.
  An update must never lose a note.
- Stored data is never trusted on the way back in. Anything read from disk is
  validated, and one bad row must not take a page down.

## Design

The interface has one visual language, described in
[docs/design.md](docs/design.md). Please read it before changing how anything
looks. In short: one slate, chalk for everything on it, the plate silhouette,
icons drawn for this app, and no decoration that does not mean something.

## Style

Kotlin official style, 120 columns, as set in `.editorconfig`. Comments say why
the code is the way it is, not what the next line does.

## Licence of contributions

By contributing you agree that your work is licensed under the
[GNU AGPL v3.0](LICENSE), the same as the rest of the project.
