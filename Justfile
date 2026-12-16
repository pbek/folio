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
_deploy-dev: build-dev
    adb wait-for-device
    timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = "1" ] && adb shell cmd package path android >/dev/null 2>&1; do sleep 2; done'
    adb install -r app/build/outputs/apk/debug/app-debug.apk
    adb shell am start -n app.folio.reader.dev/app.folio.reader.MainActivity

test:
    ./gradlew testDebugUnitTest

lint:
    ./gradlew lintDebug

test-deploy-device:
    bash scripts/tests/with-android-device-test

check: test-deploy-device
    ./gradlew testDebugUnitTest lintDebug assembleDebug

# Run the same checks and build the unsigned APK used by continuous releases.
check-release: test-deploy-device
    ./gradlew testDebugUnitTest lintDebug assembleRelease

# Capture deterministic WebP screenshots on the selected emulator.
capture-fdroid-screenshots:
    bash scripts/capture-screenshots

# Refresh the store assets; the README directly embeds these same files.
update-fdroid-screenshots: capture-fdroid-screenshots
    bash scripts/capture-screenshots --update

create-avd:
    mkdir -p "$DEVENV_ROOT/.devenv/state/avd"
    export ANDROID_AVD_HOME="$DEVENV_ROOT/.devenv/state/avd"; \
      if ! avdmanager list avd | grep -q 'Name: folio-api36'; then \
        echo no | avdmanager create avd --name folio-api36 \
          --package 'system-images;android-36;google_apis;x86_64' --device pixel_6; \
      fi

start-emulator: create-avd
    export ANDROID_AVD_HOME="$DEVENV_ROOT/.devenv/state/avd"; \
      unset LD_LIBRARY_PATH; \
      emulator -avd folio-api36 -no-snapshot -no-boot-anim
