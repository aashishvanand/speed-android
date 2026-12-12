#!/bin/sh
# Fills the cross-check fixture with what CFSpeedKit (Swift) computes, so the
# Kotlin engine's CrossCheckTests compare against the iOS app's real output.
#   scripts/cross-check/export-from-swift.sh [path/to/speed-ios]
# Works on a scratch copy: nothing in speed-ios is modified.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
ios=${1:-$here/../../../speed-ios}
fixture=$here/../../engine/src/test/resources/cross-check.json
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

python3 "$here/make-inputs.py" > "$work/inputs.json"
cp -R "$ios/Packages/CFSpeedKit" "$work/CFSpeedKit"
rm -rf "$work/CFSpeedKit/.build"
cp "$here/CrossCheckExport.swift" "$work/CFSpeedKit/Tests/CFSpeedKitTests/"
(cd "$work/CFSpeedKit" && CROSS_CHECK_IN="$work/inputs.json" CROSS_CHECK_OUT="$fixture" swift test --filter exportCrossCheck)
echo "Wrote $fixture"
