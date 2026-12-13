#!/usr/bin/env bash
# Run only the Gradle build here. Signing setup, uploads and publishing stay
# in the workflows and must never be repeated by a download retry.
set -euo pipefail

log=$(mktemp)
trap 'rm -f "$log"' EXIT

status=0
./gradlew --no-daemon --console=plain "$@" 2>&1 | tee "$log" || status=$?
if (( status == 0 )); then
    exit 0
fi

# Gradle can report a failed plugin download as "plugin was not found"
# without exposing the underlying HTTP error. Don't retry compiler or test failures.
if ! grep -Eiq 'could not resolve plugin artifact|could not (GET|HEAD|get resource) .https?://' "$log"; then
    exit "$status"
fi

echo "::warning::Gradle dependency download failed. Retrying once with Google's Maven Central mirror."
sleep 10
./gradlew --no-daemon --console=plain -Pglyphworks.useCentralMirror=true "$@"
