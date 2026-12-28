#!/usr/bin/env bash
set -Eeuo pipefail

PROJECT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
API_LEVEL="${ANDROID_API_LEVEL:-36}"
BUILD_TOOLS_VERSION="${ANDROID_BUILD_TOOLS_VERSION:-36.0.0}"
BUILD_TOOLS_DIR="${SDK_ROOT}/build-tools/${BUILD_TOOLS_VERSION}"
ANDROID_JAR="${ANDROID_JAR:-${SDK_ROOT}/platforms/android-${API_LEVEL}/android.jar}"
AAPT2="${AAPT2:-${BUILD_TOOLS_DIR}/aapt2}"
D8_JAR="${D8_JAR:-${BUILD_TOOLS_DIR}/lib/d8.jar}"
APKSIGNER="${APKSIGNER:-${BUILD_TOOLS_DIR}/apksigner}"
BUILD_DIR="$PROJECT_DIR/.build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
BIN_DIR="$BUILD_DIR/bin"
OUTPUT_DIR="$PROJECT_DIR/release/output"
VERSION_NAME="${APP_VERSION_NAME:-0.1.0}"
VERSION_CODE="${APP_VERSION_CODE:-1}"
TARGET_APK="$OUTPUT_DIR/AgentDroid-${VERSION_NAME}.apk"
KEYSTORE="${SIGNING_KEYSTORE:-$PROJECT_DIR/signing/ai-browser-release.keystore}"
KEY_ALIAS="${KEYSTORE_ALIAS:-aibrowser}"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || fail "Required command '$1' is missing."; }

for tool in java javac keytool zip unzip; do need "$tool"; done
[[ -n "$SDK_ROOT" ]] || fail 'Set ANDROID_SDK_ROOT or ANDROID_HOME to an installed Android SDK.'
for file in "$ANDROID_JAR" "$AAPT2" "$D8_JAR" "$APKSIGNER" "$PROJECT_DIR/AndroidManifest.xml"; do
    [[ -s "$file" ]] || fail "Required Android SDK build input is missing: $file"
done
[[ -d "$PROJECT_DIR/src" && -d "$PROJECT_DIR/res" ]] || fail 'src/ or res/ directory is missing.'

if [[ -z "${AIBROWSER_KEYSTORE_PASS:-}" ]]; then
    if [[ ! -t 0 ]]; then fail 'Set AIBROWSER_KEYSTORE_PASS for a non-interactive build.'; fi
    read -r -s -p 'Create or unlock the AgentDroid signing keystore password: ' AIBROWSER_KEYSTORE_PASS
    printf '\n'
fi
export AIBROWSER_KEYSTORE_PASS
mkdir -p "$(dirname -- "$KEYSTORE")" "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR" "$OUTPUT_DIR"

if [[ ! -s "$KEYSTORE" ]]; then
    printf 'Creating a new AgentDroid signing identity. It is independent of WebServer-Android.\n'
    keytool -genkeypair -noprompt -keystore "$KEYSTORE" -storetype PKCS12 \
        -storepass:env AIBROWSER_KEYSTORE_PASS -keypass:env AIBROWSER_KEYSTORE_PASS \
        -alias "$KEY_ALIAS" -keyalg RSA -keysize 3072 -validity 10000 \
        -dname 'CN=AgentDroid, OU=Android, O=Topt Studio, L=Dhaka, ST=Dhaka, C=BD'
fi
keytool -list -keystore "$KEYSTORE" -storetype PKCS12 \
    -storepass:env AIBROWSER_KEYSTORE_PASS -alias "$KEY_ALIAS" >/dev/null

rm -rf "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR"

printf '\n[1/5] Compile Android resources\n'
"$AAPT2" compile --dir "$PROJECT_DIR/res" -o "$GEN_DIR/compiled-res.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$PROJECT_DIR/AndroidManifest.xml" \
    --java "$GEN_DIR" --min-sdk-version 23 --target-sdk-version "$API_LEVEL" \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
    -o "$BIN_DIR/resources.apk" "$GEN_DIR/compiled-res.zip"

printf '\n[2/5] Compile Java application sources\n'
mapfile -d '' JAVA_SOURCES < <(find "$PROJECT_DIR/src" "$GEN_DIR" -type f -name '*.java' -print0)
[[ ${#JAVA_SOURCES[@]} -gt 0 ]] || fail 'No Java source files found.'
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -classpath "$ANDROID_JAR" -d "$OBJ_DIR" "${JAVA_SOURCES[@]}"

printf '\n[3/5] Convert Java bytecode to Android DEX\n'
mapfile -d '' CLASS_FILES < <(find "$OBJ_DIR" -type f -name '*.class' -print0)
[[ ${#CLASS_FILES[@]} -gt 0 ]] || fail 'Java compilation produced no class files.'
DEX_DIR="$GEN_DIR/dex"
mkdir -p "$DEX_DIR"
java -Xmx1536m -cp "$D8_JAR" com.android.tools.r8.D8 \
    --lib "$ANDROID_JAR" --min-api 23 --output "$DEX_DIR" "${CLASS_FILES[@]}"
mapfile -t DEX_FILES < <(find "$DEX_DIR" -maxdepth 1 -type f -name 'classes*.dex' -print | sort)
[[ ${#DEX_FILES[@]} -gt 0 ]] || fail 'D8 did not create classes.dex.'

printf '\n[4/5] Package and sign the independent AgentDroid APK\n'
UNSIGNED_APK="$BIN_DIR/app-unsigned.apk"
cp "$BIN_DIR/resources.apk" "$UNSIGNED_APK"
for dex_file in "${DEX_FILES[@]}"; do (cd "$DEX_DIR" && zip -q "$UNSIGNED_APK" "$(basename -- "$dex_file")"); done
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-type PKCS12 \
    --ks-pass env:AIBROWSER_KEYSTORE_PASS --key-pass env:AIBROWSER_KEYSTORE_PASS \
    --ks-key-alias "$KEY_ALIAS" --out "$TARGET_APK" "$UNSIGNED_APK"

printf '\n[5/5] Verify APK signature and calculate checksum\n'
"$APKSIGNER" verify --verbose --print-certs "$TARGET_APK" \
    > "$OUTPUT_DIR/SIGNATURE-VERIFICATION.txt"
unzip -t "$TARGET_APK" >/dev/null
(
    cd "$OUTPUT_DIR"
    sha256sum "$(basename -- "$TARGET_APK")" > SHA256SUMS.txt
)
printf '\nBUILD SUCCESS\nAPK: %s\n' "$TARGET_APK"
printf 'APK SHA-256: '
cut -d ' ' -f 1 "$OUTPUT_DIR/SHA256SUMS.txt"
printf '\nKeep the signing keystore and its password backed up. They are required for future updates.\n'
