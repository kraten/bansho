# Setting up Google Drive sync

Bansho syncs through each person's own Google Drive, in its hidden app data
folder ([sync-format.md](spec/sync-format.md)). For Google to let the app in,
Bansho needs one Google Cloud project, owned by whoever publishes the app. The
project costs nothing and holds no one's notes: it only tells Google which
apps may ask for the app data folder.

No key or secret is built into the apps or kept in this repository. Google
recognises the Android app by its package name and the certificate it is
signed with. The web site and the iPhone and iPad app each carry the client
id of their own OAuth client, given at build time and kept out of the
repository (sections 4 and 5). Until the project below exists, connecting
says that Google does not know this copy of Bansho.

## 1. The project

1. Open the [Google Cloud console](https://console.cloud.google.com/) and
   create a project, for example `Bansho`.
2. In **APIs and services**, **Library**, find **Google Drive API** and
   enable it.

## 2. What people see when they connect

In **Google Auth Platform** (the OAuth consent screen):

1. **Branding**: app name `Bansho`, a support email, the home page
   `https://bansho.kraten.dev/`, the privacy policy
   `https://bansho.kraten.dev/privacy/`, and `kraten.dev` under
   **Authorised domains** (Google checks that you own it, through Google
   Search Console).
2. **Audience**: **External**. While the app is in **Testing**, only the
   accounts listed as test users can connect: add your own.
3. **Data access**: add the scope
   `https://www.googleapis.com/auth/drive.appdata`. Google counts it as
   non-sensitive, so the app needs only basic verification, not the security
   review that wider Drive access needs.
4. When ready for everyone, **Publish app**. Google may ask to verify the
   name and logo shown on the consent screen.

## 3. The Android app

In **Credentials**, **Create credentials**, **OAuth client ID**, type
**Android**, once per signing certificate:

| Build | Package name | Certificate |
| --- | --- | --- |
| Debug | `app.bansho.debug` | the debug keystore on the machine that builds it |
| Release | `app.bansho` | the release key |
| From Google Play, if it is ever published there | `app.bansho` | Play's app signing key, from Play Console |

The SHA-1 of each certificate:

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

```bash
keytool -list -v -keystore ~/keys/bansho-release.jks -alias bansho
```

The second one asks for the release key's password.

Nothing from these clients needs to go into the app. A build signed with a
registered certificate can connect a few minutes after the client is created.

## 4. The web

In **Credentials**, **Create credentials**, **OAuth client ID**, type
**Web application**, in this same project so the site sees the same app data
folder:

- **Authorised JavaScript origins**: every address the site is served from
  (`https://bansho.kraten.dev`, and `https://bansho.kratenhq.workers.dev`
  while that address still serves it), and `http://localhost:5173` for working on it. No redirect address
  is needed: the site signs in with Google Identity Services' token model.
- The scope is the one already on the consent screen,
  `https://www.googleapis.com/auth/drive.appdata`.

Unlike Android, the site needs the client's id, which is not a secret: set it
as `VITE_GOOGLE_CLIENT_ID` in `web/.env.local`, which the build reads, both to
work on the site and to put it up: build and deploy again so the live site
picks it up (see "Deploy it" in `web/README.md`). A build without
it says that sync is not set up on that copy, and never reaches Google.

## 5. iPhone and iPad

In **Credentials**, **Create credentials**, **OAuth client ID**, type
**iOS**, in this same project, bundle id `app.bansho` (Debug and Release use
the same one). Put the client id it shows in `ios/Config/Sync.local.xcconfig`,
which git ignores:

```
GOOGLE_IOS_CLIENT_ID = 1234567890-abc.apps.googleusercontent.com
```

It reaches the app as `BanshoGoogleClientID` in its Info.plist. The app signs
in with the system's sign-in sheet and PKCE; an iOS client has no secret, and
its redirect, the client id reversed
(`com.googleusercontent.apps.1234567890-abc:/oauthredirect`), needs no URL
type in the app. A build without the file says that sync is not set up in
that copy. See `ios/README.md`.

## What Google sees

The files in the app data folder are not encrypted by Bansho (see "Not in
version 1" in the sync spec). They are as private as the person's Drive:
other apps cannot reach them, and the person can delete them in Google Drive's
settings, under **Manage apps**.
