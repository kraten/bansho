## What this changes

## Why

## How it was checked

- [ ] Unit tests pass: `./gradlew :core:model:test :core:data:testDebugUnitTest :app:testDebugUnitTest`
- [ ] Lint passes: `./gradlew :app:lintDebug`
- [ ] Tried on a device (say which), if it touches the canvas or pen input
- [ ] Screens that changed: before and after pictures attached

## Checklist

- [ ] No new permission and no network access
- [ ] No new dependency, or the reason for it is explained above
- [ ] The stroke format and database schema are unchanged, or a version bump and migration are included
- [ ] New text is in `strings.xml`
