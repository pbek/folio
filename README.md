# Folio

Folio turns a DRM-free EPUB into a single-narrator audiobook. It uses Readium for
EPUB metadata and reading order, and **Kokoro-82M v1.0 (FP32), Heart (`af_heart`)**
through sherpa-onnx for local American English narration. Network access is
only needed to browse and download from an ebook source.

## Build and run

```sh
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

The first build fetches and verifies the upstream model and Android library
(roughly 400 MB combined). The debug APK is
`app/build/outputs/apk/debug/app-debug.apk`. It includes the narrator and
native libraries for 64-bit ARM phones and x86-64 emulators; no model download
or separate TTS app is needed after install. The full-precision model is
intentional: test a sustained listening session on your phone before trading
quality or reliability for a smaller APK.

## Listen

Open a DRM-free EPUB or try the built-in sample and press play. Folio starts
preparing audio as soon as a book opens. It builds a playback buffer first,
then warms nearby passages and chapter openings so common skips can play
without another synthesis pass. It preserves pauses at paragraph and scene
breaks. A jump beyond the prepared audio, or a device that can't synthesize
as fast as you listen, can still need a moment to catch up.

Use **Back a passage** or **Skip passage** to move within the text, or choose a
chapter to jump to its start. The player shows each chapter's word count and
estimates how many words you've heard from the current audio position.
Playback and synthesis continue while you use another app or lock the
screen. Use Android's media player or Bluetooth media buttons to play,
pause, or skip passages.

**Library** lists the EPUBs imported from Files or downloaded from Calibre-Web.
Select a book to return to its saved passage and time offset. Folio reopens
the last book at launch, and reimporting an identical EPUB reuses its bookmark.

## Calibre-Web

Open **Book sources** to import an EPUB from your device or set up a
**Calibre-Web** catalog. No server is configured by default. Enter your server’s
base URL (or full OPDS URL) to browse, search, and download EPUBs. Use **Server**
in the catalog to change or remove the saved address. The device must be able
to reach the server, and Calibre-Web must allow guest OPDS browsing and
downloads. Use plain HTTP only on a trusted network; HTTPS is also supported.

## Verify

`just check` runs the unit tests, Android lint, and the debug build, plus the
ADB device-selector tests. For a device smoke test, open a multi-chapter EPUB,
press play and lock the screen while the first audio is still preparing.
Check that playback starts and advances into the next chapter while locked.
Pause and skip using Android media controls or a paired headset. Import a
second EPUB, then use **Library** to reopen the first at its saved position.

Model and runtime: [Kokoro](https://huggingface.co/hexgrad/Kokoro-82M),
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
