#!/usr/bin/env bash
# Test and build the N3 Tweaks app.
set -euo pipefail
if [[ ${1:-} == -h || ${1:-} == --help ]]; then
  cat <<EOF
usage: scripts/build.sh
Runs the unit tests and builds out/n3-tweaks.apk (release, signed with ~/.android/debug.keystore).
The version lives in gradle.properties (appVersion).
Install: adb -s <serial> install -r out/n3-tweaks.apk
EOF
  exit 0
fi
cd "$(dirname "$0")/.."
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
export JAVA_HOME=${JAVA_HOME:-$HOME/droid/jdk}
[[ -f local.properties ]] || echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew -q testReleaseUnitTest assembleRelease
mkdir -p out
cp app/build/outputs/apk/release/app-release.apk out/n3-tweaks.apk
echo out/n3-tweaks.apk
