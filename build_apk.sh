#!/bin/bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$PROJECT_DIR"

ANDROID_SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
BUILD_TOOLS="$ANDROID_SDK/build-tools/${BUILD_TOOLS_VERSION:-36.1.0}"
ANDROID_JAR="$ANDROID_SDK/platforms/${ANDROID_PLATFORM:-android-36.1}/android.jar"
if [[ -z "${JAVA_HOME:-}" && -x /opt/homebrew/opt/openjdk/bin/javac ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

mkdir -p build/apk keystore
BUILD_DIR="$(mktemp -d "$PROJECT_DIR/build/.assemble.XXXXXX")"
trap 'rm -rf "$BUILD_DIR"' EXIT
mkdir -p "$BUILD_DIR"/{gen,classes,dex}

echo "==> Compiling and linking resources..."
"$BUILD_TOOLS/aapt2" compile --dir src/main/res -o "$BUILD_DIR/compiled_res.zip"
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" \
    --manifest src/main/AndroidManifest.xml \
    --min-sdk-version 30 \
    --target-sdk-version 34 \
    --version-code 12 \
    --version-name "2.0" \
    -A src/main/assets \
    --java "$BUILD_DIR/gen" \
    -o "$BUILD_DIR/unaligned.apk" \
    "$BUILD_DIR/compiled_res.zip" \
    --auto-add-overlay

echo "==> Compiling Java sources and converting bytecode..."
javac --release 17 -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" \
    "$BUILD_DIR/gen/com/antigravity/geminiwear/R.java" \
    src/main/java/com/antigravity/geminiwear/*.java

"$BUILD_TOOLS/d8" --release --min-api 30 --lib "$ANDROID_JAR" \
    --output "$BUILD_DIR/dex" "$BUILD_DIR/classes/com/antigravity/geminiwear/"*.class
(
    cd "$BUILD_DIR/dex"
    zip -u "$BUILD_DIR/unaligned.apk" ./*.dex
)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

if [[ ! -f keystore/debug.keystore ]]; then
    echo "==> Creating debug keystore..."
    keytool -genkeypair \
        -keystore keystore/debug.keystore \
        -alias androiddebugkey \
        -keypass android \
        -storepass android \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US"
fi

echo "==> Signing and verifying APK..."
"$BUILD_TOOLS/apksigner" sign --ks keystore/debug.keystore \
    --ks-key-alias androiddebugkey \
    --ks-pass pass:android \
    --key-pass pass:android \
    --out "$BUILD_DIR/GeminiWear.apk" \
    "$BUILD_DIR/aligned.apk"
"$BUILD_TOOLS/apksigner" verify "$BUILD_DIR/GeminiWear.apk"

mv "$BUILD_DIR/GeminiWear.apk" "$BUILD_DIR/GeminiWear.apk.idsig" build/apk/
ls -lh "$PROJECT_DIR/build/apk/GeminiWear.apk"
