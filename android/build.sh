#!/usr/bin/env bash
# Build APK English Club SMKN 3 tanpa Gradle.
# Kebutuhan: JDK 17, Android SDK (platforms;android-34, build-tools;34.0.0), zip.
# Variabel wajib: ANDROID_SDK_ROOT, KEYSTORE, KEYSTORE_PASS.
# Variabel opsional: VERSION_CODE (default 3), VERSION_NAME (default 0.3.0-beta), OUT.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
VERSION_CODE="${VERSION_CODE:-3}"
VERSION_NAME="${VERSION_NAME:-0.3.0-beta}"
KEYSTORE="${KEYSTORE:?Set KEYSTORE ke file .jks}"
: "${KEYSTORE_PASS:?Set KEYSTORE_PASS}"
KEY_ALIAS="${KEY_ALIAS:-ec}"
OUT="${OUT:-$ROOT/dist/english-club-${VERSION_NAME}.apk}"

BUILD="$ROOT/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$(dirname "$OUT")"

"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$ROOT/AndroidManifest.xml" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    "$BUILD/res.zip"

mapfile -t JAVA_SRC < <(find "$ROOT/src" -name '*.java' | sort)
javac -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$ANDROID_JAR" \
    -d "$BUILD/classes" \
    "${JAVA_SRC[@]}"

jar cf "$BUILD/classes.jar" -C "$BUILD/classes" .
"$BT/d8" --release --lib "$ANDROID_JAR" --min-api 26 --output "$BUILD/dex" "$BUILD/classes.jar"

cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD/dex" && zip -q -u "$BUILD/unsigned.apk" classes.dex)

"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "env:KEYSTORE_PASS" \
    --key-pass "env:KEYSTORE_PASS" \
    --out "$OUT" \
    "$BUILD/aligned.apk"

"$BT/apksigner" verify --print-certs "$OUT"
echo "APK: $OUT"
