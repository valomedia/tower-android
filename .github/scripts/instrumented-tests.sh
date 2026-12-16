#!/usr/bin/env bash
# Copyright (c) 2026 valo.media GmbH
# Run on an already booted, disposable emulator and retain review artifacts on failure.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

screenshots_on_device=/sdcard/Download/tower-test-screenshots
screenshots_on_host=build/instrumented-test-screenshots

# Prevent screenshots from a previous run from satisfying this run's artifact checks.
adb shell rm -rf "$screenshots_on_device"
rm -rf "$screenshots_on_host"
mkdir -p "$screenshots_on_host"
adb shell settings put system font_scale 1.0
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell cmd uimode night no

status=0
./gradlew :app:connectedDebugAndroidTest --no-daemon --stacktrace || status=$?
# Pull before the emulator action exits and before another run clears shared storage.
pull_status=0
adb pull "$screenshots_on_device/." "$screenshots_on_host" || pull_status=$?
if (( status != 0 )); then
    exit "$status"
fi
if (( pull_status != 0 )); then
    exit "$pull_status"
fi

# Missing review output is a failure even when the test runner reported success.
for screenshot in \
    signup-completed-form signup-home signup-persisted-navigation \
    service-closed service-closed-continued \
    connection-error connection-recovered mandatory-update; do
    if [[ ! -s "$screenshots_on_host/$screenshot.png" ]]; then
        echo "Missing or empty screenshot: $screenshot.png" >&2
        exit 1
    fi
done
