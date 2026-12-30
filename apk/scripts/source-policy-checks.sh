#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
APK_ROOT="$ROOT/apk"

if grep -RIn --include='*.java' 'addJavascriptInterface' "$APK_ROOT/src"; then
    echo 'A native JavaScript interface must not be exposed to untrusted browser pages.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'setWebContentsDebuggingEnabled(true)' "$APK_ROOT/src"; then
    echo 'WebView debugging must remain disabled in production builds.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'setJavaScriptEnabled(true)' "$APK_ROOT/src"; then
    echo 'WebView JavaScript must not be enabled unconditionally.' >&2
    exit 1
fi
if grep -RIn --include='*.java' -E 'loadDataWithBaseURL[(]|document[.]write[(]|innerHTML[[:space:]]*=' "$APK_ROOT/src"; then
    echo 'Untrusted content must not be written into an HTML execution context.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'handler\.proceed()' "$APK_ROOT/src"; then
    echo 'TLS certificate errors must never be bypassed.' >&2
    exit 1
fi
if grep -RIn --include='*.java' -E 'AES/(CBC|ECB)/|DES/|MD5|SHA-1' "$APK_ROOT/src"; then
    echo 'A weak cryptographic primitive was found.' >&2
    exit 1
fi

bash "$APK_ROOT/scripts/check-version-consistency.sh"

SIGNAL_SETTINGS="$APK_ROOT/src/studio/topt/agentdroid/SignalSettingsActivity.java"
CLOUDFLARE_PROVISIONER="$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareProvisioner.java"
CREDENTIAL_STORE="$APK_ROOT/src/studio/topt/agentdroid/security/BridgeCredentialStore.java"
MAIN_ACTIVITY="$APK_ROOT/src/studio/topt/agentdroid/MainActivity.java"
PAGE_INSPECTOR="$APK_ROOT/src/studio/topt/agentdroid/browser/PageInspector.java"
SIGNAL_CLIENT="$APK_ROOT/src/studio/topt/agentdroid/bridge/SignalBridgeClient.java"
if ! grep -q '"/user/tokens/verify"' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Cloudflare deployment must verify the API token before provisioning resources.' >&2
    exit 1
fi
if ! grep -q 'verifyAccess(account, token, hostname, listener)' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Cloudflare deployment must verify the active website zone for its selected custom hostname.' >&2
    exit 1
fi
if ! grep -q 'resolveManagedZone(account, hostname, token)' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -q 'attachWorkerDomain(account, name, hostname, token)' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq '"/accounts/" + account + "/workers/domains"' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Automatic hosting must attach the selected custom hostname to the Worker in an account-owned zone.' >&2
    exit 1
fi
if grep -Fq '"/accounts/" + account + "/workers/subdomain"' "$CLOUDFLARE_PROVISIONER" \
        || grep -Fq '"/accounts/" + account + "/workers/scripts/" + workerName + "/subdomain"' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Automatic hosting must not create or modify a workers.dev subdomain.' >&2
    exit 1
fi
if grep -Fq 'awaitCustomDomainHealth' "$CLOUDFLARE_PROVISIONER" \
        || grep -Fq '300L' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Automatic hosting must not use a five-minute DNS polling countdown.' >&2
    exit 1
fi
if grep -Fq 'apiJson("DELETE", "/accounts/" + account + "/workers/domains/' "$CLOUDFLARE_PROVISIONER" \
        || grep -Fq 'apiJson("DELETE", "/accounts/" + account + "/workers/scripts/' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Automatic hosting must not delete a live Worker Custom Domain or Worker script during updates.' >&2
    exit 1
fi
if ! grep -Fq 'domain.put("override_existing_origin", true)' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'public static String repairCustomDomain(' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'repairCloudflareButton = button("Repair Cloudflare hostname")' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'lookupCloudflareDoh(' "$SIGNAL_CLIENT" \
        || ! grep -Fq 'Dns.SYSTEM.lookup(hostname)' "$SIGNAL_CLIENT" \
        || ! grep -Fq 'application/dns-json' "$SIGNAL_CLIENT" \
        || ! grep -Fq 'deployed.baseUrl + "/api/health"' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'SignalBridgeClient.checkHealth(deployed.baseUrl)' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'CloudflareProvisioner.requireReadyHealth(health)' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'Continue only if you authorize this hostname routing repair.' "$SIGNAL_SETTINGS"; then
    echo 'Automatic hosting must preserve live Worker/DNS resources, use secure DNS fallback, and offer a non-destructive Custom Domain repair.' >&2
    exit 1
fi
if grep -Fq '"type", "browser_rendering"' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq '.put("type", "browser").put("name", "BROWSER")' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Cloudflare Worker uploads must use the current browser binding type for BROWSER.' >&2
    exit 1
fi
if grep -q 'Browser Run: Edit' "$SIGNAL_SETTINGS"; then
    echo 'Browser Run REST API permission must not be required for the Worker binding deployment flow.' >&2
    exit 1
fi
if ! grep -q 'verifyCloudflareAccess()' "$SIGNAL_SETTINGS"; then
    echo 'Signal settings must expose the read-only Cloudflare access check.' >&2
    exit 1
fi
if grep -q 'LOCAL EXECUTOR' "$MAIN_ACTIVITY" || grep -q 'pageStatus' "$MAIN_ACTIVITY"; then
    echo 'Redundant readiness and duplicate page URL text must stay removed from the browser UI.' >&2
    exit 1
fi
if ! grep -q 'R.drawable.ic_status_ready' "$MAIN_ACTIVITY" || ! grep -q 'R.drawable.ic_status_not_ready' "$MAIN_ACTIVITY"; then
    echo 'The brand bar must use green and red vector readiness dots.' >&2
    exit 1
fi
if ! grep -q 'javascriptToggle = smallButton' "$MAIN_ACTIVITY" || ! grep -q 'Tap JS OFF beside Inspect' "$MAIN_ACTIVITY"; then
    echo 'The JavaScript toggle must remain beside Inspect with clear guidance.' >&2
    exit 1
fi
if ! grep -q 'BridgeCredentialStore.saveCloudflareCredentials(this, account, token)' "$SIGNAL_SETTINGS"; then
    echo 'Successful Cloudflare access verification must persist the account and token securely.' >&2
    exit 1
fi
if ! grep -q 'BridgeCredentialStore.saveCloudflareCredentials(context, account, token)' "$CLOUDFLARE_PROVISIONER"; then
    echo 'Automatic deployment must persist credentials after its successful access verification.' >&2
    exit 1
fi
if ! grep -q 'CLOUDFLARE_API_TOKEN_CIPHER' "$CREDENTIAL_STORE" || ! grep -q 'AES/GCM/NoPadding' "$CREDENTIAL_STORE"; then
    echo 'Cloudflare API tokens must be stored using Android Keystore-backed authenticated encryption.' >&2
    exit 1
fi
if ! grep -q 'readCloudflareApiToken(Context context)' "$CREDENTIAL_STORE"; then
    echo 'Saved Cloudflare API tokens must be restored by the credential store.' >&2
    exit 1
fi
if grep -nE 'accessUrl[.]setText[(].*(/secret=|saved|controlCode|privateUrl|[+][[:space:]]*code)' "$SIGNAL_SETTINGS"; then
    echo 'Private Signal URL material must never be rendered in a TextView; build it only for an explicit copy action.' >&2
    exit 1
fi
if grep -n 'redactedPrivateUrl' "$SIGNAL_SETTINGS"; then
    echo 'Remove masked private URL previews from Signal UI.' >&2
    exit 1
fi
if grep -q 'ANDROID-FIRST' "$MAIN_ACTIVITY"; then
    echo 'The obsolete ANDROID-FIRST home label must remain removed.' >&2
    exit 1
fi
if ! grep -q 'WebView returned no page snapshot' "$PAGE_INSPECTOR"; then
    echo 'Page inspection must safely handle null JavaScript evaluation results.' >&2
    exit 1
fi
if ! grep -Fq 'return HTTP.newCall(request);' "$SIGNAL_CLIENT" \
        || grep -Fq 'forSignalHostname' "$SIGNAL_CLIENT" \
        || grep -Fq 'forSignalHostname' "$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareTlsPins.java"; then
    echo 'Signal custom domains must use Android platform CA validation instead of pinning rotating Cloudflare edge certificates.' >&2
    exit 1
fi
if ! grep -q 'cloudflareCustomHostname' "$SIGNAL_SETTINGS" \
        || ! grep -q 'normalizeCustomHostname' "$SIGNAL_SETTINGS"; then
    echo 'Automatic Cloudflare hosting must require and validate an explicit custom hostname.' >&2
    exit 1
fi
if ! grep -q 'android:networkSecurityConfig="@xml/network_security_config"' "$APK_ROOT/AndroidManifest.xml" \
        || ! grep -q '<pin-set' "$APK_ROOT/res/xml/network_security_config.xml"; then
    echo 'Android Network Security Config must enforce certificate pins for Cloudflare endpoints.' >&2
    exit 1
fi

# Keep HTTP strictly limited to loopback plus the explicitly approved LAN test host.
# A Network Security Config overrides android:usesCleartextTraffic on Android 7.0 and later.
python3 - "$APK_ROOT/res/xml/network_security_config.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
root = ET.parse(path).getroot()
if root.tag != "network-security-config":
    raise SystemExit("Unexpected Network Security Config root element.")

base = root.find("base-config")
if base is None or base.get("cleartextTrafficPermitted") != "false":
    raise SystemExit("Cleartext traffic must be denied by the base configuration.")

configs = root.findall("domain-config")
allow_configs = [
    config for config in configs
    if config.get("cleartextTrafficPermitted") == "true"
]
expected_cleartext_hosts = {
    "localhost", "127.0.0.1", "[::1]", "ip6-localhost",
    "192.168.0.100",
}
if len(allow_configs) != 1:
    raise SystemExit("Only one cleartext-allowed domain config is permitted.")
actual_cleartext_hosts = {
    (domain.text or "").strip().lower()
    for domain in allow_configs[0].findall("domain")
}
if actual_cleartext_hosts != expected_cleartext_hosts:
    raise SystemExit(
        "Cleartext exceptions must be exactly loopback plus 192.168.0.100; got: "
        + ", ".join(sorted(actual_cleartext_hosts))
    )

for config in configs:
    domains = {
        (domain.text or "").strip().lower()
        for domain in config.findall("domain")
    }
    if domains & {"workers.dev", "api.cloudflare.com"}:
        if config.get("cleartextTrafficPermitted") != "false":
            raise SystemExit("Cloudflare HTTPS endpoints must never permit cleartext traffic.")
        if config.find("pin-set") is None:
            raise SystemExit("Cloudflare HTTPS endpoints must retain certificate pinning.")

print("Network security checks passed: loopback and 192.168.0.100 are the only HTTP exceptions.")
PY
python3 - "$APK_ROOT/res/drawable/ic_lock_open.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET

android = "{http://schemas.android.com/apk/res/android}"
root = ET.parse(sys.argv[1]).getroot()
if root.tag != "vector":
    raise SystemExit("The unlocked credential icon must be an Android vector drawable.")
if root.get(android + "viewportWidth") != "24" or root.get(android + "viewportHeight") != "24":
    raise SystemExit("The unlocked credential icon must use a 24x24 viewport.")
paths = root.findall("path")
if len(paths) < 4:
    raise SystemExit("The unlocked credential icon must keep its body, open shackle and keyhole as separate paths.")
expected_shackle = "M7.5,9V6.5a4.5,4.5 0,0 1 9,0V7"
if not any(path.get(android + "pathData") == expected_shackle for path in paths):
    raise SystemExit("The unlocked credential icon's shackle geometry is missing or malformed.")
if not all(path.get(android + "strokeColor") for path in paths):
    raise SystemExit("The unlocked credential icon must use consistent stroked vector paths.")

print("Unlocked credential vector checks passed.")
PY
if grep -nE 'controlCode[.]setText[(]saved[)]' "$SIGNAL_SETTINGS"; then
    echo 'The saved Signal control code must not be populated into a visible input field.' >&2
    exit 1
fi

for SOURCE_FILE in "$SIGNAL_SETTINGS" "$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareProvisioner.java"; do
    if grep -nE 'putString[(]["]signal_cloudflare_(account_id|worker_name)["]' "$SOURCE_FILE"; then
        echo 'Cloudflare deployment identifiers must not be stored in cleartext preferences.' >&2
        exit 1
    fi
done

if ! grep -Fq 'return HTTP.newCall(request);' "$SIGNAL_CLIENT" \
        || grep -Fq 'certificatePinner(' "$SIGNAL_CLIENT"; then
    echo 'Signal bridge HTTPS must retain system trust and hostname validation for Cloudflare custom domains.' >&2
    exit 1
fi
if ! grep -q 'certificatePinner(CloudflareTlsPins.PINNER)' \
        "$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareProvisioner.java"; then
    echo 'Cloudflare API requests must retain the fixed api.cloudflare.com certificate pinner.' >&2
    exit 1
fi

MAIN_ACTIVITY="$APK_ROOT/src/studio/topt/agentdroid/MainActivity.java"
if ! grep -q 'onRenderProcessGone' "$MAIN_ACTIVITY"; then
    echo 'WebView renderer termination must be handled without crashing the app.' >&2
    exit 1
fi
if ! grep -q 'onSafeBrowsingHit' "$MAIN_ACTIVITY"; then
    echo 'WebView Safe Browsing hits must have an explicit fail-closed response.' >&2
    exit 1
fi
if grep -q 'response.proceed()' "$MAIN_ACTIVITY"; then
    echo 'Safe Browsing must never proceed past a flagged destination.' >&2
    exit 1
fi
if ! grep -q '"max_tool_calls", 2' "$APK_ROOT/src/studio/topt/agentdroid/agent/CloudModelClient.java"; then
    echo 'Built-in model tool calls must have a bounded per-response limit.' >&2
    exit 1
fi

if ! grep -q 'public static String enableAiCrawling' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq '"/zones/" + zoneId + "/bot_management"' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq '"/zones?name=" + zoneName' "$CLOUDFLARE_PROVISIONER"; then
    echo 'AI website access must resolve a Cloudflare zone and use its Bot Management API.' >&2
    exit 1
fi
if ! grep -Fq 'update.put("ai_user", "disabled")' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'update.put("ai_search", "disabled")' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'update.put("crawler_protection", "disabled")' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'update.put("bot_preference_sync_enabled", true)' "$CLOUDFLARE_PROVISIONER"; then
    echo 'AI crawling access must allow agent/search traffic, enable managed preference sync and disable the AI link-maze deterrent.' >&2
    exit 1
fi
if ! grep -Fq 'domain.endsWith(".workers.dev")' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'shared workers.dev zone' "$CLOUDFLARE_PROVISIONER"; then
    echo 'The AI website access action must explain that workers.dev is not a configurable zone.' >&2
    exit 1
fi
if ! grep -Fq '"ai_training"' "$CLOUDFLARE_PROVISIONER" \
        || grep -Eq 'put\("ai_training",[[:space:]]*"disabled"\)' "$CLOUDFLARE_PROVISIONER"; then
    echo 'AI website access must preserve the existing AI training preference.' >&2
    exit 1
fi
if ! grep -Fq 'button("Enable AI crawling access")' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'CloudflareProvisioner.enableAiCrawling(domain, token' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'setTitle("Allow AI crawling for this website?")' "$SIGNAL_SETTINGS"; then
    echo 'Signal settings must provide a separately confirmed AI crawling access action.' >&2
    exit 1
fi
if ! grep -Fq 'Zone: Zone Read' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'Zone: Bot Management Read' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'Zone: Bot Management Edit' "$SIGNAL_SETTINGS"; then
    echo 'The AI crawling setup guide must document its least-privilege Cloudflare token permissions.' >&2
    exit 1
fi

if ! grep -Fq 'public static void saveWorkerSetupSecret' "$CREDENTIAL_STORE" \
        || ! grep -Fq 'public static String readWorkerSetupSecret' "$CREDENTIAL_STORE" \
        || ! grep -Fq 'saveWorkerSetupSecret(context, setupCode)' "$CLOUDFLARE_PROVISIONER" \
        || ! grep -Fq 'BridgeCredentialStore.readWorkerSetupSecret(this)' "$SIGNAL_SETTINGS"; then
    echo 'The current Cloudflare Worker SETUP_CODE must be persisted and restored using encrypted on-device storage.' >&2
    exit 1
fi
if grep -Fq 'setupCode.setText("");' "$SIGNAL_SETTINGS"; then
    echo 'Successful pairing must not discard the recoverable Worker setup secret from the settings screen.' >&2
    exit 1
fi
if ! grep -Fq 'restoreSavedWorkerSetupSecret' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'toggleWorkerSetupSecretVisibility' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'copyWorkerSetupSecret' "$SIGNAL_SETTINGS"; then
    echo 'Signal settings must provide restore, show and copy actions for the encrypted Worker setup secret.' >&2
    exit 1
fi
if ! grep -Fq 'pasteVerificationCode(verification)' "$MAIN_ACTIVITY" \
        || ! grep -Fq 'PREF_SIGNAL_SESSION_EXPIRES_AT' "$MAIN_ACTIVITY" \
        || ! grep -Fq 'AI ACCESS OFF' "$MAIN_ACTIVITY"; then
    echo 'The AI approval popup must support code paste and the main screen must show explicit session-access status.' >&2
    exit 1
fi
if ! grep -Fq 'popup on the main AgentDroid browser screen' "$SIGNAL_SETTINGS" \
        || ! grep -Fq 'does not approve a private AgentDroid session' "$SIGNAL_SETTINGS"; then
    echo 'Signal settings must distinguish the private device session from public AI crawler preferences.' >&2
    exit 1
fi

if ! grep -Fq 'await env.DB.batch([expireOlderSameIp, insertLatest])' "$ROOT/bridge/cloudflare/src/index.ts" \
        || ! grep -Fq 'ORDER BY created_at ASC LIMIT 5' "$ROOT/bridge/cloudflare/src/index.ts" \
        || ! grep -Fq 'requester_ip_hash != ?' "$ROOT/bridge/cloudflare/src/index.ts"; then
    echo 'Pending AI approvals must collapse to the newest challenge per source IP and be served oldest-first across distinct IPs.' >&2
    exit 1
fi

PROGUARD="$APK_ROOT/proguard-rules.pro"
for component in MainActivity SignalSettingsActivity SignalAccessActivity AgentStatusService; do
    if ! grep -Fq -- "-keep,allowoptimization class studio.topt.agentdroid.$component" "$PROGUARD"; then
        echo "R8 must preserve manifest component identity while allowing optimization: $component" >&2
        exit 1
    fi
done
if ! grep -Fq -- '-keepclassmembers,allowoptimization class studio.topt.agentdroid.AgentStatusService' "$PROGUARD" \
        || ! grep -Fq 'public int onStartCommand(android.content.Intent, int, int);' "$PROGUARD" \
        || ! grep -Fq 'protected void onCreate(android.os.Bundle);' "$PROGUARD"; then
    echo 'R8 must preserve Android framework callbacks without freezing every Activity method.' >&2
    exit 1
fi

if ! grep -Fq 'ZIPALIGN=' "$APK_ROOT/build.sh" \
        || ! grep -Fq '"$ZIPALIGN" -f -v 4 "$UNSIGNED_APK" "$ALIGNED_APK"' "$APK_ROOT/build.sh" \
        || ! grep -Fq '"$ZIPALIGN" -c -v 4 "$TARGET_APK"' "$APK_ROOT/build.sh" \
        || ! grep -Fq 'zip -9 -q "$UNSIGNED_APK"' "$APK_ROOT/build.sh"; then
    echo 'The final APK must use maximum ZIP compression and be aligned before signing.' >&2
    exit 1
fi

MINIFIER="$APK_ROOT/scripts/minify-page-inspector.js"
if ! grep -Fq 'minify-page-inspector.js' "$APK_ROOT/build.sh" \
        || ! grep -Fq 'MINIFIED_PAGE_INSPECTOR' "$APK_ROOT/build.sh" \
        || ! grep -Fq '"minify": true' "$ROOT/bridge/cloudflare/wrangler.jsonc" \
        || ! grep -Fq '"minify": true' "$ROOT/bridge/cloudflare/wrangler.build.jsonc" \
        || ! grep -Fq '"esbuild": "0.28.2"' "$ROOT/bridge/cloudflare/package.json" \
        || [[ ! -s "$MINIFIER" ]]; then
    echo 'Production builds must minify embedded browser JavaScript and the Cloudflare Worker with pinned tooling.' >&2
    exit 1
fi
if ! grep -Fq 'WindowInsets.Type.systemBars()' "$APK_ROOT/src/studio/topt/agentdroid/SystemBarInsets.java" \
        || ! grep -Fq 'WindowInsets.Type.displayCutout()' "$APK_ROOT/src/studio/topt/agentdroid/SystemBarInsets.java"; then
    echo 'Modern Android layouts must account for system bars and display cutouts.' >&2
    exit 1
fi

printf 'Source policy checks passed.\n'
