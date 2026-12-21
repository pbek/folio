# Folio

Folio turns a DRM-free EPUB into a single-narrator audiobook. It uses Readium for
EPUB metadata and reading order, and sherpa-onnx for local narration. Folio
ships with **Kokoro-82M v1.0 (FP32)** and defaults to the Heart voice.

## Install on Android

### Stable releases

[![Get stable Folio releases on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)][obtainium-stable-install]

Tap the badge on your phone and confirm **Import app** in Obtainium. Open
the Folio entry, pull down to refresh if needed, then tap **Install**.
This profile tracks stable releases only.

Download the versioned APK from the [latest stable GitHub release](https://github.com/pbek/folio/releases/latest).

### Continuous builds

[![Get continuous Folio builds on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)][obtainium-install]

Tap the badge on your phone and confirm **Import app** in Obtainium. Open
the Folio entry, pull down to refresh if needed, then tap **Install**.
The link configures Obtainium to track the continuous prerelease and read its
four-part version even though the `continuous` tag stays the same. If you
already imported the old Folio profile, import this updated profile to track
the fourth version component.

Download **Folio.apk** from the [continuous release](https://github.com/pbek/folio/releases/tag/continuous).
GitHub Actions builds and signs this prerelease after each push to `main`,
using the same Nix/devenv Android toolchain as local builds.

If your browser blocks the badge from opening Obtainium, save [`obtainium.json`](https://raw.githubusercontent.com/pbek/folio/main/obtainium.json)
and select that file in **Obtainium → Settings → Import/export → Obtainium import**.
**Import from URL list** expects app source URLs, not the JSON profile URL.

Stable and continuous builds share the `app.folio.reader` package and signing
key. A stable release can upgrade a continuous build of the same base version;
switching back to continuous requires a build of a newer base version. The
local debug app, `app.folio.reader.dev`, can coexist with either and has its
own library and bookmarks.

[obtainium-stable-install]: https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.folio.reader%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fpbek%2Ffolio%22%2C%22author%22%3A%22pbek%22%2C%22name%22%3A%22Folio%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D

<!-- The continuous badge payload is the URL-encoded .apps[0] from obtainium.json. -->
[obtainium-install]: https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.folio.reader%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fpbek%2Ffolio%22%2C%22author%22%3A%22pbek%22%2C%22name%22%3A%22Folio%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5EFolio%20Continuous%20%5C%22%2C%5C%22releaseTitleAsVersion%5C%22%3Atrue%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%28%5B.%5D%5B0-9%5D%2B%29%3F%24%5C%22%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5EFolio%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D

## Screenshots

| Player | Read along | Full-screen ebook | Offline library | Book sources |
| :---: | :---: | :---: | :---: | :---: |
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Audiobook player with Read along and Read ebook buttons side by side" width="150"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Reader with the narrated passage highlighted and playback controls below" width="150"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Full-screen EPUB page with the reader controls hidden" width="150"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Offline library with book sources and listening status" width="150"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Source picker with local files and Calibre-Web" width="150"> |
| Listen or open either reading mode. | Follow the narration and skip by passage or chapter. | Read the original EPUB page without toolbars. | See where books came from and pick up where you left off. | Open a local EPUB or browse Calibre-Web. |

## Build and run

```sh
git submodule update --init
direnv allow             # or enter the environment with: devenv shell
just build-dev
adb devices -l
just deploy-dev
```

`just run` also builds, installs and opens Folio. As in `qownnotes-android`, the
device selector prefers the sole authorized USB phone, asks when there is no
unique USB target, and honors `ANDROID_SERIAL`. For the API 36 emulator, run
`just start-emulator` in a separate shell, then use its serial, for example
`ANDROID_SERIAL=emulator-5554 just deploy-dev`.

To build, install, and open the signed release with the same device selector,
run `just deploy-release`. Like QOwnNotes Android, it retrieves signing
attachments from Vaultwarden via the Bitwarden CLI and SecretSpec.

Configure `bw` for your Vaultwarden server (`bw config server <url>`) and log
in with `bw login`. Create a vault item named `Folio release signing` with
`folio-release.p12` (the release keystore with alias `folio-continuous`) and
`folio-release.env` (a dotenv file containing `FOLIO_KEY_PASSWORD=...`).
Override the item name or UUID with `VAULTWARDEN_SIGNING_ITEM`, or the attachment
names with `VAULTWARDEN_KEYSTORE_ATTACHMENT` and
`VAULTWARDEN_SIGNING_ENV_ATTACHMENT`. The recipe prompts to unlock the vault
unless `BW_SESSION` is already set, and removes the downloaded files when the
build finishes. To use a local keystore instead, export `FOLIO_KEYSTORE_PATH`
(an absolute path) and `FOLIO_KEY_PASSWORD`.

If Folio Dev was installed with a different signing key (for example, from
another build machine), Android requires a build signed with the original key
to keep the app's data. Otherwise, run `just uninstall-dev` on the same device
and then retry `just deploy-dev`. Uninstalling deletes Folio Dev's local data.

The first build fetches and verifies the upstream model and builds the pinned
sherpa-onnx source for Android. The debug APK is
`app/build/outputs/apk/debug/app-debug.apk`. It includes the narrator and
native libraries for 64-bit ARM phones and x86-64 emulators; no model download
or separate TTS app is needed after install. The full-precision model is
intentional: test a sustained listening session on your phone before trading
quality or reliability for a smaller APK.

## Listen

Open a DRM-free EPUB or try the built-in sample and press play. Folio buffers
upcoming passages in reading order and stops starting new passages when you
pause. It saves every generated passage on the device so you can replay it
without synthesis, including after restarting the app. Saved audio uses about
165 MiB per hour with Kokoro. Folio preserves pauses at paragraph and scene
breaks. An uncached jump, or a device that can't synthesize as fast as you
listen, can still need a moment to catch up.

Tap **Narrator** in the player to choose and preview 28 built-in American and
British English voices. **Preview this passage** auditions an installed
voice on your book without changing its narrator. Folio saves your choice per
book. **Supertonic 3** offers 10 voices across 31 languages as one optional
129 MB download. Its catalog previews use short online samples; after
installation, book narration and passage previews work offline. Use
**Manage downloads** to see or remove the model.

Use **Back a passage** or **Skip passage** to move within the text, or choose a
chapter to jump to its start. The player shows each chapter's word count and
estimates how many words you've heard from the current audio position.
Tap **Read along** to open the chapter text at the current passage. The reader
highlights the narrated text and follows playback. Use the playback controls to
skip by chapter or passage. Turn off **Follow audio** to browse without moving
your listening position.
Playback and synthesis continue while you use another app or lock the
screen. Use Android's media player or Bluetooth media buttons to play,
pause, or skip passages.

Add **Folio player** from your Android launcher’s widget picker for cover art,
play/pause, and passage skips on your home screen. Tap the cover to open Folio.

**Library** lists the EPUBs imported from Files or downloaded from Calibre-Web.
Select a book to return to its saved passage and time offset. Folio reopens
the last book at launch, and reimporting an identical EPUB reuses its bookmark.
Use **⋮ → Clear saved audio** on a book to remove its saved narration while
keeping the book and bookmark. Folio also cleans up saved audio for
missing EPUBs and books you haven't listened to in 30 days.

### Transfer book progress

In **Library**, open a book’s **⋮** menu and choose **Copy progress to clipboard**.
On the receiving installation (for example, Folio Dev), open the same EPUB,
copy the JSON to that device’s clipboard, and choose **Paste progress from
clipboard** from the book’s menu. Confirm to replace its saved progress.
**Read along** follows the restored passage; temporary free-scroll browsing
isn’t exported. Playback does not start automatically. If the narrator model
is missing, Folio keeps your narrator choice but falls back to an installed
voice and resumes at the start of the passage if the voice changes.

The clipboard contains versioned `folio-book-progress` JSON, not the book
or its audio. It identifies the EPUB by SHA-256 (`book.id`) and records the
zero-based chapter and passage, the position within that passage in milliseconds
(`offsetMs`), the finished flag, the selected voice (`voiceId`), the voice the
offset was measured against (`positionVoiceId`), and playback speed. Other apps
need to support this format to restore progress from it.

## Calibre-Web

Open **Book sources** to import an EPUB from your device or set up a
**Calibre-Web** catalog. No server is configured by default. Enter your server’s
base URL (or full OPDS URL) to browse, search, and download EPUBs. For a private
catalog, enter your Calibre-Web username and password. Use HTTPS when possible.
For an HTTP-only server on a trusted network, turn on **Allow HTTP sign-in**
for that server. HTTP sends your password and session cookies unencrypted.
Your account needs download permission to import EPUBs. For guest access, leave
both sign-in fields blank and enable guest browsing and downloads in Calibre-Web.
Use **Server** in the catalog to update or remove the saved settings.

To sync between devices, create a **Long text** custom column in desktop
Calibre with lookup name `#folio_data` and display name **Folio Data**. Keep
the column visible in Calibre-Web and grant your account **Edit metadata**
permission. In Folio’s **Server** settings, enable **Sync progress and
pronunciations** and enter the column’s display name if you chose another.
The same saved Calibre-Web sign-in is used for browsing, downloading, and sync.

Open a book from Calibre-Web to link it, including books already available on
this device. **Library → Continue reading** lists in-progress Calibre-Web
books and offers to download missing EPUBs. Folio restores reading and
listening positions, narrator, speed, bookmarks with notes, and book-specific
pronunciations. Turn on **Show finished books** to include completed books in
the list. Use **Mark finished** for a book you finished reading. All-books
pronunciations are stored once in the same column on a library book and sync when you open **Continue
reading**. Changes made offline are queued for when your device reconnects.
Folio needs the same EPUB edition to restore exact positions. Custom columns
are shared library metadata, so other users may see or edit this information.

To find finished Folio books in Calibre-Web’s **Advanced Search → Read
Status** filter, turn on **Update Calibre-Web Read status** in Folio’s
**Server** settings. Folio sets the native **Read** flag when a finished book
syncs and clears it when you mark a book unfinished. Calibre-Web normally
keeps this flag per account; if your server links it to a custom column,
it is shared across users.

## Verify

`just check` runs the unit tests, Android lint, and the debug build, plus the
ADB device-selector tests. For a device smoke test, open a multi-chapter EPUB,
press play and lock the screen while the first audio is still preparing.
Check that playback starts and advances into the next chapter while locked.
Pause and skip using Android media controls or a paired headset. Import a
second EPUB, then use **Library** to reopen the first at its saved position.

### Regenerate the screenshots

Run `devenv shell -- just regenerate-screenshots`. If no emulator is running,
the recipe starts a headless API 36 emulator and shuts it down when finished.
Set `ANDROID_SERIAL` to an emulator's serial if more than one is running.
The instrumented test seeds an isolated screenshot app with fictional EPUBs
and bookmarks. The recipe copies the PNG captures into the Fastlane store
metadata directory used by the README. To capture without updating tracked
files, use `just capture-fdroid-screenshots` in the devenv shell.

### Releases

See [Releasing Folio](docs/releasing.md) for versioning, GitHub publication
from the `release` branch, and F-Droid submission and verification.

Model and runtime: [Kokoro](https://huggingface.co/hexgrad/Kokoro-82M),
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).

Folio is licensed under [GPL-3.0-only](LICENSE). See [NOTICE](NOTICE) for the
licenses and source links of the narration components.
