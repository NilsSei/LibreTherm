#!/usr/bin/env bash
# Build the two release APKs (README: "Two APKs"): the Snapdragon one, with Qualcomm's NPU
# runtime and the per-SoC models from app/qnn/ (tools/qnn_prepare.py; never in git), and the
# general one without them (-Plibretherm.snapdragon=false). Same code, same signing key (the
# debug key, see app/build.gradle.kts); the release build type, not debuggable.
# usage: tools/build_release_apks.sh <out dir>
set -euo pipefail
cd "$(dirname "$0")/.."
out=${1:?usage: tools/build_release_apks.sh <out dir>}
mkdir -p "$out"
v=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
[ -f app/qnn/jniLibs/arm64-v8a/libqc_litert_dispatch.so ] ||
    { echo "app/qnn/ is missing: run tools/qnn_prepare.py first" >&2; exit 1; }
export JAVA_HOME=${JAVA_HOME:-/opt/android-studio/jbr}
gw() { nice -n 10 ./gradlew -q --max-workers=2 "$@"; }
gw clean :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk "$out/LibreTherm-$v-arm64-snapdragon.apk"
# packaging is incremental: on top of the last APK the removed files would stay as dead space
rm -rf app/build/outputs/apk/release
gw :app:assembleRelease -Plibretherm.snapdragon=false
cp app/build/outputs/apk/release/app-release.apk "$out/LibreTherm-$v-arm64.apk"
qc() { unzip -l "$1" | grep -cE "libQnn|qc_litert|npu/qnn/" || true; }
[ "$(qc "$out/LibreTherm-$v-arm64.apk")" = 0 ] ||
    { echo "the general APK still carries Qualcomm files" >&2; exit 1; }
[ "$(qc "$out/LibreTherm-$v-arm64-snapdragon.apk")" -gt 0 ] ||
    { echo "the Snapdragon APK has no Qualcomm files" >&2; exit 1; }
ls -l "$out/LibreTherm-$v-arm64.apk" "$out/LibreTherm-$v-arm64-snapdragon.apk"
