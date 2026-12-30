#!/usr/bin/env bash
set -Eeuo pipefail

PROJECT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd -- "$PROJECT_DIR/.." && pwd)"
TOOLCHAIN_DIR="$PROJECT_DIR/toolchain"
BUILD_DIR="$PROJECT_DIR/.build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
BIN_DIR="$BUILD_DIR/bin"
DEX_DIR="$GEN_DIR/dex"
OUTPUT_DIR="$PROJECT_DIR/release/output"
REPORT_DIR="$OUTPUT_DIR/reports"
R8_REPORT_DIR="$BUILD_DIR/reports"
APP_ID="studio.topt.agentdroid"
APP_VERSION_NAME="${APP_VERSION_NAME:-0.3.5}"
APP_VERSION_CODE="${APP_VERSION_CODE:-8}"
APK_NAME="AgentDroid-${APP_VERSION_NAME}.apk"
TARGET_APK="$OUTPUT_DIR/$APK_NAME"
ANDROID_API_LEVEL="${ANDROID_API_LEVEL:-36}"
ANDROID_BUILD_TOOLS_VERSION="${ANDROID_BUILD_TOOLS_VERSION:-36.0.0}"
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
KEYSTORE="${SIGNING_KEYSTORE:-$PROJECT_DIR/signing/agentdroid-debug.keystore}"
KEY_ALIAS="${KEYSTORE_ALIAS:-androiddebugkey}"
R8_VERSION="${R8_VERSION:-8.1.56}"
R8_JAR="${R8_JAR:-$TOOLCHAIN_DIR/r8.jar}"
DEPS_DIR="$TOOLCHAIN_DIR/dependencies"
OKHTTP_VERSION="5.5.1"
OKIO_VERSION="3.18.2"
KOTLIN_STDLIB_VERSION="2.1.21"
ANNOTATIONS_VERSION="13.0"

cd "$PROJECT_DIR"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || fail "Required command '$1' is missing."; }

for tool in java javac keytool zip unzip curl sha256sum base64; do need "$tool"; done

CLOUDFLARE_BUNDLE_DIR="$BUILD_DIR/cloudflare-worker"
if [[ ! -s "$CLOUDFLARE_BUNDLE_DIR/worker.mjs" ]]; then
    need node
    need npm
    printf 'Bundling the Cloudflare Signal Worker for in-app hosting...\n'
    (cd "$PROJECT_ROOT/bridge/cloudflare" && npm install && npm run bundle)
    mapfile -t WORKER_BUNDLES < <(find "$CLOUDFLARE_BUNDLE_DIR" -maxdepth 1 -type f \( -name '*.js' -o -name '*.mjs' \) ! -name '*.map' -print)
    [[ ${#WORKER_BUNDLES[@]} -eq 1 ]] || {
        fail "Expected one bundled Cloudflare Worker entry point, found ${#WORKER_BUNDLES[@]}."
    }
    cp "${WORKER_BUNDLES[0]}" "$CLOUDFLARE_BUNDLE_DIR/worker.mjs"
fi
need node
if [[ ! -d "$PROJECT_ROOT/bridge/cloudflare/node_modules/esbuild" ]]; then
    need npm
    printf 'Installing Wrangler build dependencies for embedded JavaScript minification...\n'
    (cd "$PROJECT_ROOT/bridge/cloudflare" && npm install)
fi
[[ -n "$SDK_ROOT" ]] || fail 'Set ANDROID_SDK_ROOT or ANDROID_HOME to an installed Android SDK.'
ANDROID_JAR="${ANDROID_JAR:-$SDK_ROOT/platforms/android-${ANDROID_API_LEVEL}/android.jar}"
BUILD_TOOLS_DIR="$SDK_ROOT/build-tools/$ANDROID_BUILD_TOOLS_VERSION"
AAPT2="${AAPT2:-$BUILD_TOOLS_DIR/aapt2}"
APKSIGNER="${APKSIGNER:-$BUILD_TOOLS_DIR/apksigner}"
ZIPALIGN="${ZIPALIGN:-$BUILD_TOOLS_DIR/zipalign}"

for file in "$ANDROID_JAR" "$AAPT2" "$APKSIGNER" "$ZIPALIGN" "$PROJECT_DIR/AndroidManifest.xml" "$PROJECT_DIR/proguard-rules.pro"; do
    [[ -s "$file" ]] || fail "Required Android build input is missing: $file"
done
[[ -d "$PROJECT_DIR/src" && -d "$PROJECT_DIR/res" ]] || fail 'src/ or res/ directory is missing.'

# Use a locally supplied R8 JAR when present; otherwise download the pinned Google Maven artifact.
if [[ ! -s "$R8_JAR" ]]; then
    mkdir -p "$(dirname -- "$R8_JAR")"
    R8_URL="https://dl.google.com/dl/android/maven2/com/android/tools/r8/${R8_VERSION}/r8-${R8_VERSION}.jar"
    printf 'Downloading R8 %s from Google Maven...\n' "$R8_VERSION"
    curl --fail --location --silent --show-error --retry 3 --retry-delay 2 "$R8_URL" -o "$R8_JAR.tmp"
    [[ -s "$R8_JAR.tmp" ]] || fail 'The R8 download was empty.'
    mv "$R8_JAR.tmp" "$R8_JAR"
fi
java -cp "$R8_JAR" com.android.tools.r8.R8 --version

download_maven_jar() {
    local group_path="$1"
    local artifact="$2"
    local version="$3"
    local expected_sha256="$4"
    local target="$DEPS_DIR/$artifact-$version.jar"
    local base_url="https://repo.maven.apache.org/maven2/$group_path/$artifact/$version/$artifact-$version"
    [[ "$expected_sha256" =~ ^[a-fA-F0-9]{64}$ ]] || fail "Invalid pinned SHA-256 for $artifact."
    mkdir -p "$DEPS_DIR"
    if [[ ! -s "$target" ]]; then
        printf 'Downloading %s %s from Maven Central...\n' "$artifact" "$version"
        curl --fail --location --silent --show-error --retry 3 --retry-delay 2 \
            "$base_url.jar" -o "$target.tmp"
        local actual_sha256
        actual_sha256="$(sha256sum "$target.tmp" | awk '{print $1}')"
        [[ "${actual_sha256,,}" == "${expected_sha256,,}" ]] || {
            rm -f "$target.tmp"
            fail "Pinned SHA-256 verification failed for $artifact $version."
        }
        mv "$target.tmp" "$target"
    fi
    [[ -s "$target" ]] || fail "Dependency download is missing: $target"
}

download_maven_jar "com/squareup/okhttp3" "okhttp-jvm" "$OKHTTP_VERSION" "4039527bd1f2e40b66e20b0e52c689cf56074b938ea02678141495f5160f1047"
download_maven_jar "com/squareup/okio" "okio-jvm" "$OKIO_VERSION" "681fed549d1d2c63710f42c9eab433d642c71af778babd67035c50f8c425aaff"
download_maven_jar "org/jetbrains/kotlin" "kotlin-stdlib" "$KOTLIN_STDLIB_VERSION" "263bdc679e1f62012db7b091796279b6d71cf36f4797a98ff1ace05835f201c8"
download_maven_jar "org/jetbrains" "annotations" "$ANNOTATIONS_VERSION" "ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478"

OKHTTP_JAR="$DEPS_DIR/okhttp-jvm-$OKHTTP_VERSION.jar"
OKIO_JAR="$DEPS_DIR/okio-jvm-$OKIO_VERSION.jar"
KOTLIN_STDLIB_JAR="$DEPS_DIR/kotlin-stdlib-$KOTLIN_STDLIB_VERSION.jar"
ANNOTATIONS_JAR="$DEPS_DIR/annotations-$ANNOTATIONS_VERSION.jar"
DEPENDENCY_CLASSPATH="$OKHTTP_JAR:$OKIO_JAR:$KOTLIN_STDLIB_JAR:$ANNOTATIONS_JAR"

AIBROWSER_KEYSTORE_PASS="${AIBROWSER_KEYSTORE_PASS:-android}"
export AIBROWSER_KEYSTORE_PASS
mkdir -p "$(dirname -- "$KEYSTORE")" "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR" "$OUTPUT_DIR" "$REPORT_DIR" "$R8_REPORT_DIR"

if [[ ! -s "$KEYSTORE" ]]; then
    KEYSTORE_BASE64="$PROJECT_DIR/signing/agentdroid-debug.keystore.b64"
    [[ -s "$KEYSTORE_BASE64" ]] || fail "The permanent AgentDroid signing key is missing: $KEYSTORE_BASE64"
    base64 --decode "$KEYSTORE_BASE64" > "$KEYSTORE.tmp" || {
        rm -f "$KEYSTORE.tmp"
        fail 'Could not decode the permanent AgentDroid debug keystore.'
    }
    keytool -list -keystore "$KEYSTORE.tmp" -storetype PKCS12 \
        -storepass:env AIBROWSER_KEYSTORE_PASS -alias "$KEY_ALIAS" >/dev/null 2>&1 || {
        rm -f "$KEYSTORE.tmp"
        fail 'The decoded AgentDroid debug keystore is invalid or has the wrong password/alias.'
    }
    mv "$KEYSTORE.tmp" "$KEYSTORE"
fi
keytool -list -keystore "$KEYSTORE" -storetype PKCS12 \
    -storepass:env AIBROWSER_KEYSTORE_PASS -alias "$KEY_ALIAS" >/dev/null

rm -rf "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$BIN_DIR" "$DEX_DIR" "$REPORT_DIR" "$R8_REPORT_DIR"

CLOUDFLARE_BUNDLE_DIR="$BUILD_DIR/cloudflare-worker"
CLOUDFLARE_ASSET_DIR="$GEN_DIR/assets/cloudflare"
WORKER_BUNDLE="$CLOUDFLARE_BUNDLE_DIR/worker.mjs"
[[ -s "$WORKER_BUNDLE" ]] || fail 'Cloudflare Worker bundle is missing. Run npm install and npm run bundle in bridge/cloudflare before building the APK.'
mkdir -p "$CLOUDFLARE_ASSET_DIR/migrations"
cp "$WORKER_BUNDLE" "$CLOUDFLARE_ASSET_DIR/worker.mjs"
for migration in 0001_initial.sql 0002_connection_approval.sql 0003_request_history_blocklist.sql 0004_device_profile.sql 0005_headless_browser_sessions.sql; do
    source_migration="$PROJECT_ROOT/bridge/cloudflare/migrations/$migration"
    [[ -s "$source_migration" ]] || fail "Cloudflare migration asset is missing: $migration"
    cp "$source_migration" "$CLOUDFLARE_ASSET_DIR/migrations/$migration"
done

printf '\n[1/5] Compile and link Android resources\n'
"$AAPT2" compile --dir "$PROJECT_DIR/res" -o "$GEN_DIR/compiled-res.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$PROJECT_DIR/AndroidManifest.xml" --replace-version \
    --java "$GEN_DIR" --min-sdk-version 23 --target-sdk-version "$ANDROID_API_LEVEL" \
    --version-code "$APP_VERSION_CODE" --version-name "$APP_VERSION_NAME" \
    -A "$GEN_DIR/assets" -o "$BIN_DIR/resources.apk" "$GEN_DIR/compiled-res.zip"

printf '\n[2/5] Compile Java sources with minified embedded page scripts\n'
MINIFIED_SOURCE_DIR="$GEN_DIR/minified-src/studio/topt/agentdroid/browser"
MINIFIED_PAGE_INSPECTOR="$MINIFIED_SOURCE_DIR/PageInspector.java"
mkdir -p "$MINIFIED_SOURCE_DIR"
node "$PROJECT_DIR/scripts/minify-page-inspector.js" \
    "$PROJECT_DIR/src/studio/topt/agentdroid/browser/PageInspector.java" \
    "$MINIFIED_PAGE_INSPECTOR" \
    "$PROJECT_ROOT/bridge/cloudflare"
mapfile -d '' JAVA_SOURCES < <(find "$PROJECT_DIR/src" "$GEN_DIR" -type f -name '*.java' \
    ! -path "$PROJECT_DIR/src/studio/topt/agentdroid/browser/PageInspector.java" -print0)
[[ ${#JAVA_SOURCES[@]} -gt 0 ]] || fail 'No Java source files found.'
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -classpath "$ANDROID_JAR:$DEPENDENCY_CLASSPATH" -d "$OBJ_DIR" "${JAVA_SOURCES[@]}"

printf '\n[3/5] Shrink, optimize, obfuscate and convert classes with R8\n'
mapfile -d '' CLASS_FILES < <(find "$OBJ_DIR" -type f -name '*.class' -print0)
[[ ${#CLASS_FILES[@]} -gt 0 ]] || fail 'Java compilation produced no class files.'

# Merge consumer shrinker rules and data resources from the pinned JVM libraries.
MERGED_PROGUARD="$GEN_DIR/merged-proguard-rules.pro"
LIB_RESOURCES_DIR="$GEN_DIR/library-resources"
cat "$PROJECT_DIR/proguard-rules.pro" > "$MERGED_PROGUARD"
mkdir -p "$LIB_RESOURCES_DIR"

for library_jar in "$OKHTTP_JAR" "$OKIO_JAR" "$KOTLIN_STDLIB_JAR"; do
    while IFS= read -r entry; do
        [[ -n "$entry" && "$entry" != */ ]] || continue
        case "$entry" in
            *.class|META-INF/MANIFEST.MF|META-INF/*.SF|META-INF/*.RSA|META-INF/*.DSA|META-INF/*.EC)
                continue
                ;;
            META-INF/proguard/*.pro)
                printf '\n# Consumer rules from %s:%s\n' "$(basename "$library_jar")" "$entry" >> "$MERGED_PROGUARD"
                unzip -p "$library_jar" "$entry" >> "$MERGED_PROGUARD"
                printf '\n' >> "$MERGED_PROGUARD"
                continue
                ;;
        esac
        case "/$entry/" in
            *"/../"*|*"/./"*) fail "Unsafe path in pinned dependency archive: $entry" ;;
        esac
        destination="$LIB_RESOURCES_DIR/$entry"
        mkdir -p "$(dirname -- "$destination")"
        unzip -p "$library_jar" "$entry" > "$destination"
    done < <(unzip -Z1 "$library_jar")
done

# OkHttp 5.5.x derives its resource filename from PublicSuffixDatabase.simpleName.
# Keep that class name stable and retain the database resource in the APK.
cat >> "$MERGED_PROGUARD" <<'PROGUARD'
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.*
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
PROGUARD

grep -Fq -- '-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase' "$MERGED_PROGUARD" \
    || fail 'OkHttp public-suffix class-name keep rule is missing.'
PUBLIC_SUFFIX_RESOURCE="$LIB_RESOURCES_DIR/okhttp3/internal/publicsuffix/PublicSuffixDatabase.list"
[[ -s "$PUBLIC_SUFFIX_RESOURCE" ]] \
    || fail 'OkHttp PublicSuffixDatabase.list resource was not found in the pinned dependency.'
printf '\n-printconfiguration %s\n' "$R8_REPORT_DIR/merged-proguard-config.txt" >> "$MERGED_PROGUARD"

java -Xmx1536m -cp "$R8_JAR" com.android.tools.r8.R8 \
    --release --lib "$ANDROID_JAR" --lib "$ANNOTATIONS_JAR" --min-api 23 \
    --pg-conf "$MERGED_PROGUARD" --pg-map-output "$R8_REPORT_DIR/mapping.txt" \
    --output "$DEX_DIR" "${CLASS_FILES[@]}" "$OKHTTP_JAR" "$OKIO_JAR" "$KOTLIN_STDLIB_JAR"
bash "$PROJECT_DIR/scripts/check-r8-android-components.sh" "$R8_REPORT_DIR/mapping.txt"
mapfile -t DEX_FILES < <(find "$DEX_DIR" -maxdepth 1 -type f -name 'classes*.dex' -print | sort)
[[ ${#DEX_FILES[@]} -gt 0 ]] || fail 'R8 did not produce classes.dex.'
cp -f "$R8_REPORT_DIR/mapping.txt" "$REPORT_DIR/mapping.txt" 2>/dev/null || true
cp -f "$R8_REPORT_DIR/removed-code.txt" "$REPORT_DIR/removed-code.txt" 2>/dev/null || true

printf '\n[4/5] Package and sign AgentDroid APK\n'
UNSIGNED_APK="$BIN_DIR/app-unsigned.apk"
cp "$BIN_DIR/resources.apk" "$UNSIGNED_APK"
for dex_file in "${DEX_FILES[@]}"; do
    (cd "$DEX_DIR" && zip -9 -q "$UNSIGNED_APK" "$(basename -- "$dex_file")")
done
(cd "$LIB_RESOURCES_DIR" && zip -9 -qr "$UNSIGNED_APK" .)
unzip -Z1 "$UNSIGNED_APK" | grep -Fqx 'okhttp3/internal/publicsuffix/PublicSuffixDatabase.list' \
    || fail 'OkHttp PublicSuffixDatabase.list is missing from the APK.'

ALIGNED_APK="$BIN_DIR/app-aligned.apk"
"$ZIPALIGN" -f -v 4 "$UNSIGNED_APK" "$ALIGNED_APK" >/dev/null
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-type PKCS12 \
    --ks-pass env:AIBROWSER_KEYSTORE_PASS --key-pass env:AIBROWSER_KEYSTORE_PASS \
    --ks-key-alias "$KEY_ALIAS" --out "$TARGET_APK" "$ALIGNED_APK"

printf '\n[5/5] Verify manifest, DEX, APK integrity and signature\n'
BADGING="$BIN_DIR/apk-badging.txt"
"$AAPT2" dump badging "$TARGET_APK" > "$BADGING"
grep -Fq "package: name='$APP_ID'" "$BADGING" || fail 'APK package name does not match AgentDroid.'
grep -Fq "versionCode='$APP_VERSION_CODE' versionName='$APP_VERSION_NAME'" "$BADGING" || fail 'APK version metadata does not match the requested version.'
grep -Fq "minSdkVersion:'23'" "$BADGING" || fail 'APK minSdkVersion is not 23.'
grep -Fq "targetSdkVersion:'$ANDROID_API_LEVEL'" "$BADGING" || fail 'APK targetSdkVersion does not match the Android SDK target.'
unzip -Z1 "$TARGET_APK" | grep -Eq '^classes[0-9]*[.]dex$' || fail 'No DEX bytecode was found in the APK.'
unzip -t "$TARGET_APK" >/dev/null || fail 'APK ZIP integrity verification failed.'
"$ZIPALIGN" -c -v 4 "$TARGET_APK" >/dev/null || fail 'APK ZIP alignment verification failed.'
"$APKSIGNER" verify --verbose --print-certs "$TARGET_APK" > "$OUTPUT_DIR/SIGNATURE-VERIFICATION.txt"
sha256sum "$TARGET_APK" > "$OUTPUT_DIR/SHA256SUMS.txt"
{
    printf 'Application: AgentDroid\n'
    printf 'Package: %s\n' "$APP_ID"
    printf 'Version: %s\n' "$APP_VERSION_NAME"
    printf 'Version code: %s\n' "$APP_VERSION_CODE"
    printf 'Minimum Android: API 23\n'
    printf 'Target Android: API %s\n' "$ANDROID_API_LEVEL"
    printf 'R8 version: %s\n' "$(java -cp "$R8_JAR" com.android.tools.r8.R8 --version | head -n 1)"
    printf 'APK: %s\n' "$TARGET_APK"
    printf 'SHA-256: %s\n' "$(cut -d ' ' -f 1 "$OUTPUT_DIR/SHA256SUMS.txt")"
} > "$OUTPUT_DIR/build-info.txt"

printf '\nBUILD SUCCESS\nAPK: %s\n' "$TARGET_APK"
printf 'APK SHA-256: %s\n' "$(cut -d ' ' -f 1 "$OUTPUT_DIR/SHA256SUMS.txt")"
printf '\nBack up the signing keystore and password. Future updates require the same signing identity.\n'
