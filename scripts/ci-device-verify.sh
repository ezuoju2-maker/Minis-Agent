#!/usr/bin/env bash
# Install the built APK on a running emulator and make ART verify every method.
#
# Why this exists: `assemble` proves a dex was produced, not that ART accepts it.
# A method the verifier rejects still compiles, still ships, and only fails when
# the class is loaded — the app then dies on the first screen. That failure has
# shipped once already.
#
# Two details make it work on an x86_64 emulator with an arm64-only APK:
#   - `lib/` is stripped from a copy. The check is about bytecode, not native
#     code, and a missing ABI would otherwise block the install.
#   - the stripped copy is re-signed with a throwaway key, because editing the
#     archive invalidates the original signature.
# `cmd package compile -m verify` then runs dex2oat in verify-only mode, which
# walks every method without executing the app, so no UI or device state is
# involved.
set -euo pipefail

APK="${1:?usage: ci-device-verify.sh <apk>}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
WORK="$(mktemp -d)"

cp "$APK" "$WORK/stripped.apk"
zip -q -d "$WORK/stripped.apk" 'lib/*' || true
"$BUILD_TOOLS/zipalign" -f 4 "$WORK/stripped.apk" "$WORK/aligned.apk"

keytool -genkeypair -keystore "$WORK/ci.jks" -storepass android -keypass android \
  -alias ci -keyalg RSA -keysize 2048 -validity 365 -dname "CN=Minis CI" >/dev/null 2>&1
"$BUILD_TOOLS/apksigner" sign --ks "$WORK/ci.jks" --ks-pass pass:android \
  --key-pass pass:android "$WORK/aligned.apk"

adb install -r -t "$WORK/aligned.apk"
adb logcat -c
adb shell cmd package compile -m verify -f com.openminis.app || true
sleep 5
adb logcat -d > logcat.txt || true

if grep -qE "Verifier rejected|VerifyError|failed to verify" logcat.txt; then
  echo "::error::ART rejects a method in this APK"
  grep -nE "Verifier rejected|failed to verify" logcat.txt | head -5
  exit 1
fi
echo "no verifier rejection in $(wc -l < logcat.txt) logcat lines"
