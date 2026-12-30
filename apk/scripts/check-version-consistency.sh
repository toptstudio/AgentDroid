#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
APK_ROOT="$ROOT/apk"
fail() {
    printf 'Version consistency check failed: %s\n' "$1" >&2
    exit 1
}
manifest_version_name="$(python3 - "$APK_ROOT/AndroidManifest.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
print(root.get("{http://schemas.android.com/apk/res/android}versionName", ""))
PY
)"
manifest_version_code="$(python3 - "$APK_ROOT/AndroidManifest.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
print(root.get("{http://schemas.android.com/apk/res/android}versionCode", ""))
PY
)"
build_version_name="$(sed -nE 's/^APP_VERSION_NAME="\$\{APP_VERSION_NAME:-([^}]+)\}"$/\1/p' "$APK_ROOT/build.sh" | sed -n '1p')"
build_version_code="$(sed -nE 's/^APP_VERSION_CODE="\$\{APP_VERSION_CODE:-([^}]+)\}"$/\1/p' "$APK_ROOT/build.sh" | sed -n '1p')"
readme_apk_name="$(grep -Eo 'AgentDroid-[0-9]+[.][0-9]+[.][0-9]+[.]apk' "$ROOT/README.md" | sed -n '1p')"
readme_version_name="$(grep -Eo '[0-9]+[.][0-9]+[.][0-9]+' "$ROOT/README.md" | sed -n '1p')"
readme_version_code="$(grep -Eo 'version code [^0-9]*[0-9]+' "$ROOT/README.md" | sed -n '1p' | grep -Eo '[0-9]+')"
[[ -n "$manifest_version_name" ]] || fail 'AndroidManifest.xml has no android:versionName.'
[[ -n "$manifest_version_code" ]] || fail 'AndroidManifest.xml has no android:versionCode.'
[[ -n "$build_version_name" ]] || fail 'build.sh has no readable APP_VERSION_NAME default.'
[[ -n "$build_version_code" ]] || fail 'build.sh has no readable APP_VERSION_CODE default.'
[[ -n "$readme_apk_name" ]] || fail 'README.md has no APK filename metadata.'
[[ -n "$readme_version_name" ]] || fail 'README.md has no version metadata.'
[[ -n "$readme_version_code" ]] || fail 'README.md has no version-code metadata.'
[[ "$manifest_version_name" == "$build_version_name" ]] || fail "manifest version $manifest_version_name differs from build.sh default $build_version_name."
[[ "$manifest_version_code" == "$build_version_code" ]] || fail "manifest version code $manifest_version_code differs from build.sh default $build_version_code."
[[ "$readme_version_name" == "$manifest_version_name" ]] || fail "README version $readme_version_name differs from manifest version $manifest_version_name."
[[ "$readme_version_code" == "$manifest_version_code" ]] || fail "README version code $readme_version_code differs from manifest version code $manifest_version_code."
[[ "$readme_apk_name" == "AgentDroid-$manifest_version_name.apk" ]] || fail "README APK filename $readme_apk_name does not match manifest version $manifest_version_name."
active_version_name="${APP_VERSION_NAME:-$build_version_name}"
active_version_code="${APP_VERSION_CODE:-$build_version_code}"
[[ "$active_version_name" == "$manifest_version_name" ]] || fail "active APP_VERSION_NAME $active_version_name differs from manifest version $manifest_version_name."
[[ "$active_version_code" == "$manifest_version_code" ]] || fail "active APP_VERSION_CODE $active_version_code differs from manifest version code $manifest_version_code."
printf 'Version metadata is consistent: AgentDroid %s (version code %s).\n' "$manifest_version_name" "$manifest_version_code"

