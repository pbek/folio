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

Open a DRM-free EPUB or try the built-in sample and press play. Folio plays
through the whole book, generating upcoming passages first and using spare
synthesis time to prepare the next chapter. It preserves pauses at paragraph
and scene breaks. A slow device can still run out of prepared audio.

Use **Back a passage** or **Skip passage** to move within the text, or choose a
chapter to jump to its start. Android media controls and Bluetooth media
buttons can play/pause and skip passages during a listening session. Folio
keeps an offline copy of imported EPUBs and reopens the last book at its
saved passage and time offset. Reimporting an identical EPUB reuses its
bookmark.

## Calibre-Web

Open **Book sources** to import an EPUB from your device or set up a
**Calibre-Web** catalog. No server is configured by default. Enter your server’s
base URL (or full OPDS URL) to browse, search, and download EPUBs. Use **Server**
in the catalog to change or remove the saved address. The device must be able
to reach the server, and Calibre-Web must allow guest OPDS browsing and
downloads. Use plain HTTP only on a trusted network; HTTPS is also supported.

## Verify

`just check` runs the unit tests, Android lint, and the debug build, plus the
ADB device-selector tests. For a device smoke test, open a multi-chapter EPUB
and listen in airplane mode with the screen locked. Check that playback moves
into the next chapter, pause and skip from a paired headset, then relaunch
Folio and confirm it resumes at the saved position.

Model and runtime: [Kokoro](https://huggingface.co/hexgrad/Kokoro-82M),
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
