# Security

## Reporting a problem

Please report security problems privately, through GitHub's
"Report a vulnerability" button on this repository's Security tab. Do not open
a public issue for them.

Include what you found, how to reproduce it, and which version or commit you
tested. You will get an acknowledgement, and credit in the fix if you want it.

## What Bansho protects

- **Your notes stay on your device** unless you turn on sync or link a folder.
  Data lives in the app's private storage, which other apps cannot read on a
  device that has not been rooted. The apps go online only for things you start,
  all listed in [docs/privacy.md](docs/privacy.md).
- **Bansho collects nothing.** It has no analytics, no crash reporters and no
  advertising code of its own. Two optional Android tools use Google's ML Kit,
  which sends Google usage diagnostics while they run.
- **Shared files are scoped.** When you share a PDF, only that one file in the
  app's export folder is offered, read-only, to the app you choose.

## Where the risk is

- **Imported PDFs are untrusted input.** They are size-limited while being
  copied in and checked for the PDF signature before Android's PDF renderer
  sees them, and every failure of that renderer is caught. The renderer itself
  is platform code: keeping Android up to date is what patches it.
- **Stored data is validated when read.** Stroke bytes are bounds-checked and
  a forged length cannot cause a large allocation. File names derived from
  content hashes are checked to be hashes before they touch the file system.
- **Backups.** Android's own backup may copy the note database to the
  device owner's cloud account, as configured in system settings.

## Supply chain

- Dependencies come only from Google's Maven repository and Maven Central.
  A module cannot add another source.
- The Gradle wrapper is checked against Gradle's published checksum, locally
  through `distributionSha256Sum` and in CI.
- Every GitHub Action is pinned to a full commit hash.
- CI scans for committed secrets, reviews new dependencies for known
  vulnerabilities and runs CodeQL.

## Release signing

Signing keys are never in this repository. Release builds read them from an
untracked `android/keystore.properties`; see
`android/keystore.properties.example`.
