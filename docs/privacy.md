# Privacy

Your notes are kept in the app's own storage on your device: in private files
on Android, iPad and iPhone, and in the browser's storage on the web. Bansho has
no server, no accounts, no advertising and no analytics of its own.

It goes online only for the things on this page, and only when you start them.

| | Android | iPad and iPhone | Web |
| --- | --- | --- | --- |
| [Sync](#sync) | Yes | Yes | Yes |
| [YouTube video details](#links-and-videos) | Yes | Yes | Yes |
| [Previews of other links](#links-and-videos) | Yes | Yes | No |
| [Writing to type](#writing-to-type) | Yes | No | No |
| [Removing a background](#removing-a-pictures-background) | Yes | No | No |

## Sync

Sync is off until you connect Google Drive (library menu, Sync). Bansho then
asks for one thing: a hidden folder in your own Drive that only Bansho can see.
It cannot open any other file there.

- **What is kept there:** your notebooks, pages, ink, pictures and PDFs, and the
  pens and notebook settings you chose, so your other devices can read them.
- **Who can read it:** Bansho does not encrypt these files. They are as private
  as your Google Drive, and nothing goes to anyone else.
- **Google's access:** Android signs in through Google Play services. The iPad
  and iPhone keep the access in the Keychain, on that device only. On the web it
  lasts an hour at a time and is kept in your browser, sent only to Google.
- **Stopping:** disconnecting stops sync and gives the access back. What is in
  Drive stays until you delete it, in Google Drive's settings under Manage apps.

## Links and videos

- **A YouTube video.** When you add its address, Bansho asks YouTube once for
  the title, channel and picture, and keeps them with the note. Pressing play
  opens the video in YouTube, not inside Bansho.
- **Any other link,** on Android, iPad and iPhone. If you add it with a preview,
  Bansho fetches that page once for its title, description and picture. Without
  a preview it is never fetched.

These requests carry the address you added, and no account, cookies or notes.

## Writing to type

Android only, and off until you turn it on. You write beside a box of words and
your writing is typed into it.

Google's ML Kit reads the writing on your tablet, after you accept a notice.
Turning it on downloads the reader for your language once, about 20 MB. Your
writing is not sent. While it is on, ML Kit sends Google usage diagnostics: the
device model, the app's version, an identifier for this install, the language
and timings. Turning it off stops ML Kit.

## Removing a picture's background

Android only, and only when you ask for it. Google's subject finder, part of ML
Kit, runs on your tablet through Google Play services. The first time, Bansho
says what it uses and asks, and Play services downloads the finder once.

Your picture is not sent. While it runs, ML Kit sends usage diagnostics like
those above.

## A linked folder

Android only. If you link a folder, Bansho keeps a copy of your notebooks in it
for Claude or a sync app to read. Android lets Bansho write to that folder and
no other. Where the copy goes from there is up to you.

## Backups

Android's own backup may copy your handwriting and settings to your Google
account, as set in your device's system settings. Pictures and imported PDFs are
left out of it.

## Permissions on Android

Android grants all of these without asking. Bansho does not ask for your
storage, camera or microphone.

- `INTERNET`, for the things on this page.
- `ACCESS_NETWORK_STATE`, so pictures and PDFs wait for Wi-Fi.
- `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE`, which Android's
  background scheduler needs to finish a sync after the app is closed. They are
  used only while an account is connected.
- `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which AndroidX adds to every app
  to keep its internal messages private.

## On the web

The site's security rules let the page reach Google's sign-in, Google Drive and
the two YouTube addresses it needs for a video's details. The browser blocks
every other server.
