#!/usr/bin/env bash
################################################################################
# Copyright (c) 2026 valo.media GmbH
# All rights reserved.
################################################################################

# Run the complete emulator suite and require every human-review checkpoint.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

output_dir="app/build/outputs/connected_android_test_additional_output"
# A previous run's PNGs must not satisfy this run's review-evidence check.
rm -rf "$output_dir"
./gradlew :app:connectedDebugAndroidTest --no-daemon "$@"

checkpoints=(
  signup/01-signup.png
  signup/02-completed-form.png
  signup/03-home.png
  signup/04-persisted-identity.png
  closed-service/01-closed.png
  closed-service/02-home.png
  connection-retry/01-error.png
  connection-retry/02-recovered.png
  mandatory-update/01-update-required.png
)

for checkpoint in "${checkpoints[@]}"; do
  if ! find "$output_dir" -type f -path "*/screenshots/$checkpoint" -size +0c -print -quit | grep -q .; then
    echo "Missing review screenshot: $checkpoint" >&2
    exit 1
  fi
done

echo "All ${#checkpoints[@]} review screenshots are available under $output_dir"
