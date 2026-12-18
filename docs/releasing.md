# Releasing Folio

## Prepare a stable release

1. Set `VERSION_NAME` in [`version.properties`](../version.properties) to
   `YYYY.M.P`: four-digit year, month without a leading zero, and a monthly
   release counter starting at `0`.
2. Increase `VERSION_CODE` by `100000` for each new base version. The starting
   pair is `2026.12.0` / `100000`. Never reuse a stable version or code.
3. Move the relevant entries from `[Unreleased]` to a `## [<version>]` section
   in [`CHANGELOG.md`](../CHANGELOG.md) and add an English Fastlane changelog
   at `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (at most
   500 characters). Update the store listing and screenshots as needed.
4. Run `devenv shell -- just check-fdroid-metadata check-release` and test the
   candidate on a device. `devenv shell -- just build-fdroid` builds just the
   unsigned APK, at `app/build/outputs/apk/release/app-release-unsigned.apk`.

On `main`, CI appends the Actions run number `N` to the base version (for
example, `2026.12.0.7`). Its Android code is `VERSION_CODE - 100000 + N`, so
stable can upgrade continuous builds of the same base version. Bump the base
version and code on `main` when starting the next release cycle so continuous
builds can upgrade the previous stable release.

## Publish to GitHub

From the reviewed commit on `main`, fast-forward `release`:

```sh
git push origin <release-commit>:release
```

The [release workflow](../.github/workflows/release.yml) checks the metadata,
builds and signs the APK, and uses `apksigcopier` to compare it against the
unsigned build. It publishes `Folio-<version>.apk` and `SHA256SUMS` with
`v<version>` targeting that commit. Keep published tags and assets unchanged.
If publication fails after a draft is created, verify the draft's target,
assets, and workflow results before publishing it.

Both workflows use `FOLIO_KEYSTORE_BASE64` (the base64-encoded PKCS#12
keystore) and `FOLIO_KEY_PASSWORD` (shared by the keystore and the
`folio-continuous` key alias). Keep a secure backup and reuse the existing
signing key so Android can update installed builds.

## Prepare official F-Droid inclusion

Follow the same developer-signed [reproducible build](https://f-droid.org/docs/Reproducible_Builds/)
route as [QOwnNotes Android](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/org.qownnotes.mobile.yml).
F-Droid independently builds the source and verifies that it can reproduce the
developer-signed APK. The GitHub workflow's comparison verifies signing
locally; it does not establish reproducibility on F-Droid's builder.

Before submitting, resolve these Folio-specific requirements:

- Folio is GPL-3.0-only. [NOTICE](../NOTICE) records the bundled Kokoro,
  voice, lexicon, and eSpeak sources and licenses, including the comparison
  with a source rebuild of the shipped eSpeak data. Confirm whether F-Droid
  accepts the bundled data and the optional OpenRAIL-M-licensed Supertonic
  download.
- Make the stable reference APK buildable with an F-Droid-accepted, pinned
  source build of sherpa-onnx and its native dependencies. The current
  `scripts/fetch-narrator` fetches a prebuilt upstream AAR and model archive as
  part of Gradle. Arrange for the build recipe to prepare approved assets before
  Gradle runs, and verify that the independent build produces the same APK.
  Confirm toolchain availability and APK size with F-Droid.

The local native build trial used sherpa-onnx
[`11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf`](https://github.com/k2-fsa/sherpa-onnx/tree/11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf),
NDK `28.2.13676358` (r28c), and Maven Central's
`com.microsoft.onnxruntime:onnxruntime-android:1.28.0`. The JNI library built
for `arm64-v8a` and `x86_64` in F-Droid's Debian build image with TTS and JNI
enabled and the unused C API disabled. Independent builds produced identical
JNI libraries and AARs. With that AAR, a local `fdroid build --test` on JDK 21
passed the APK scanner and reproduced a Gradle-signed reference APK made
with a temporary key. The test APK also narrated the sample book on the
x86-64 emulator with Wi-Fi and mobile data disabled. These native inputs
differ from the published 2026.12.0 APK and need a new signed reference
release.

Then submit `metadata/app.folio.reader.yml` to
[fdroiddata](https://gitlab.com/fdroid/fdroiddata). The recipe should use the
Folio Git repository and an initial `Builds` entry for a verified stable
`v<version>` tag (or its exact commit), with `subdir: app`, the Gradle release
build, and the source-build steps above. Derive `AllowedAPKSigningKeys` from the
certificate SHA-256 printed by `apksigner verify --print-certs` on the stable
GitHub APK. Use these release and update fields:

```yaml
Binaries: https://github.com/pbek/folio/releases/download/v%v/Folio-%v.apk
AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9]{4}\.[0-9]+\.[0-9]+$
UpdateCheckData: version.properties|VERSION_CODE=(\d+)|.|VERSION_NAME=(.*)
```

Run `fdroid lint`, `fdroid build`, and F-Droid's APK scanner and reproducibility
checks before submitting. After inclusion, monitor the automated stable tag
updates and verify the APK, changelog, and upgrade in the F-Droid client.
F-Droid is not currently publishing Folio.
