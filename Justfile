set shell := ["bash", "-eu", "-o", "pipefail", "-c"]

default:
    @just --list

alias build := build-dev
alias run := deploy-dev

# Build a debug APK with the offline narrator included.
build-dev:
    ./gradlew assembleDebug

# Install and launch on the sole authorized USB device or a selected target.
deploy-dev:
    @./scripts/with-android-device {{ just_executable() }} _deploy-dev

[private]
_deploy-dev: build-dev _wait-for-android
    #!/usr/bin/env bash
    set -euo pipefail
    if output="$(adb install -r app/build/outputs/apk/debug/app-debug.apk 2>&1)"; then
        printf '%s\n' "$output"
    else
        status=$?
        printf '%s\n' "$output" >&2
        if [[ "$output" == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
            printf '%s\n' \
                "The installed Folio Dev app was signed with a different key, often from another build machine." \
                "To keep its data, deploy a build signed with the same key as the installed app." \
                "Otherwise, run 'just uninstall-dev' on the same device, then retry 'just deploy-dev'." \
                "Uninstalling deletes Folio Dev's local data." >&2
        fi
        exit "$status"
    fi
    adb shell am start -n app.folio.reader.dev/app.folio.reader.MainActivity

# Build, install, and launch the signed release on the selected device.
deploy-release:
    @./scripts/with-android-device {{ just_executable() }} _deploy-release

[private]
_deploy-release: _wait-for-android
    ./scripts/with-android-signing ./gradlew --no-configuration-cache assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk
    adb shell am start -n app.folio.reader/.MainActivity

# Uninstall Folio Dev and delete its local data from the selected device.
uninstall-dev:
    @./scripts/with-android-device {{ just_executable() }} _uninstall-dev

[private]
_uninstall-dev: _wait-for-android
    adb uninstall app.folio.reader.dev

[private]
_wait-for-android:
    adb wait-for-device
    timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = "1" ] && adb shell cmd package path android >/dev/null 2>&1; do sleep 2; done'

test:
    ./gradlew testDebugUnitTest

lint:
    ./gradlew lintDebug

test-deploy-device:
    bash scripts/tests/with-android-device-test

check: test-deploy-device
    ./gradlew testDebugUnitTest lintDebug assembleDebug

# Run the same checks and build the unsigned APK used by GitHub releases.
check-release: test-deploy-device
    ./gradlew testDebugUnitTest lintDebug assembleRelease

# Build the unsigned stable APK that F-Droid will need to reproduce.
build-fdroid:
    ./gradlew assembleRelease

# Check the version and required English F-Droid store metadata.
check-fdroid-metadata:
    bash scripts/check-fdroid-metadata

# Capture demo screenshots without updating the tracked images.
capture-fdroid-screenshots:
    bash scripts/capture-screenshots

alias update-fdroid-screenshots := regenerate-screenshots

# Regenerate the README and F-Droid screenshots with demo data.
regenerate-screenshots:
    bash scripts/capture-screenshots --update

create-avd:
    export ANDROID_AVD_HOME="${DEVENV_ROOT:-$PWD}/.devenv/state/avd"; \
      mkdir -p "$ANDROID_AVD_HOME"; \
      if ! avdmanager list avd | grep -q 'Name: folio-api36'; then \
        echo no | avdmanager create avd --name folio-api36 \
          --package 'system-images;android-36;google_apis;x86_64' --device pixel_6; \
      fi

start-emulator: create-avd
    export ANDROID_AVD_HOME="${DEVENV_ROOT:-$PWD}/.devenv/state/avd"; \
      unset LD_LIBRARY_PATH; \
      emulator -avd folio-api36 -no-snapshot -no-boot-anim
