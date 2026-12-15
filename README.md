# Folio

Folio turns a DRM-free EPUB into a single-narrator audiobook. It uses Readium for
EPUB metadata and reading order, and **Kokoro-82M v1.0 (FP32), Heart (`af_heart`)**
through sherpa-onnx for local American English narration. The Android app does
not request Internet access.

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

Open a DRM-free EPUB or try the built-in sample. Choose a chapter and press
play. Folio generates short passages ahead of playback, preserves pauses at
paragraph and scene breaks, and provides Android media controls for listening
with the screen off. This demo keeps one open book at a time and does not
persist the library or progress across process death.

`just test` checks passage splitting. `just test-deploy-device` tests the ADB
selector with fake devices. For a device smoke test, listen to ten
minutes of a dialogue-heavy EPUB in airplane mode, including with the screen
locked. Check that the narrator starts, keeps up between paragraphs, and can
pause and resume from Android media controls.

Model and runtime: [Kokoro](https://huggingface.co/hexgrad/Kokoro-82M),
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
