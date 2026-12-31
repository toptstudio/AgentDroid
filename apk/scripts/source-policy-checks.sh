#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
APK_ROOT="$ROOT/apk"
java_has() {
    python3 - "$1" "$2" <<'PY'
import sys
def compact(value):
    out = []
    i = 0
    while i < len(value):
        if value.startswith("//", i):
            i += 2
            while i < len(value) and value[i] not in "\r\n":
                i += 1
            continue
        if value.startswith("/*", i):
            end = value.find("*/", i + 2)
            i = len(value) if end < 0 else end + 2
            continue
        if value.startswith('"""', i):
            end = value.find('"""', i + 3)
            if end < 0:
                out.append(value[i:])
                break
            out.append(value[i:end + 3])
            i = end + 3
            continue
        if value[i] in ('"', "'"):
            quote = value[i]
            start = i
            i += 1
            while i < len(value):
                if value[i] == "\\":
                    i += 2
                    continue
                if value[i] == quote:
                    i += 1
                    break
                i += 1
            out.append(value[start:i])
            continue
        if value[i].isspace():
            i += 1
            continue
        out.append(value[i])
        i += 1
    return "".join(out)
with open(sys.argv[1], encoding="utf-8") as source:
    raw = source.read()
    haystack = compact(raw)
needle = compact(sys.argv[2])
raise SystemExit(0 if needle in haystack or sys.argv[2] in raw else 1)
PY
}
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
WORKER_SOURCE="$ROOT/bridge/cloudflare/src/index.ts"
if ! java_has "$MAIN_ACTIVITY" 'navigationButton(R.drawable.ic_settings,"Open settings")' || ! java_has "$MAIN_ACTIVITY" 'new Intent(MainActivity.this,SignalSettingsActivity.class)' || ! java_has "$MAIN_ACTIVITY" 'R.drawable.ic_theme_auto' || ! java_has "$MAIN_ACTIVITY" 'R.drawable.ic_theme_light' || ! java_has "$MAIN_ACTIVITY" 'R.drawable.ic_theme_dark' || ! java_has "$SIGNAL_SETTINGS" 'addHeader(root,"Settings","APP SETTINGS")'; then
    echo 'Settings navigation and the three explicit appearance modes must remain available.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'brand.setText("AGENTDROID")' || ! java_has "$MAIN_ACTIVITY" 'brandSubtitle.setText("SETTINGS")' || java_has "$MAIN_ACTIVITY" 'LOCAL AGENT' || ! java_has "$MAIN_ACTIVITY" 'navigationButton(R.drawable.ic_console,"Open agent console")' || ! java_has "$MAIN_ACTIVITY" 'private void toggleConsole()' || ! java_has "$MAIN_ACTIVITY" 'private void showConsoleScreen()' || ! java_has "$MAIN_ACTIVITY" 'private void showBrowserScreen()' || ! java_has "$MAIN_ACTIVITY" 'PREF_CONSOLE_HISTORY="console_history_json"' || ! java_has "$MAIN_ACTIVITY" 'consoleHistory=loadConsoleHistory()' || ! java_has "$MAIN_ACTIVITY" 'renderConsoleHistory()' || ! java_has "$MAIN_ACTIVITY" 'consoleScrollView.setMinimumHeight(dp(210))' || ! java_has "$MAIN_ACTIVITY" 'contentContainer=new FrameLayout(this)' || ! java_has "$MAIN_ACTIVITY" 'browserPane.setVisibility(View.GONE)' || ! java_has "$MAIN_ACTIVITY" 'agentPane.setVisibility(View.GONE)' || ! java_has "$MAIN_ACTIVITY" 'pane.setPadding(dp(8),dp(8),dp(8),dp(8));pane.setBackgroundColor(colorSurface())' || ! java_has "$MAIN_ACTIVITY" 'R.layout.view_audit_report' || ! java_has "$MAIN_ACTIVITY" 'showAuditReport(page)' || ! java_has "$MAIN_ACTIVITY" 'Remote Signal-based AI access requires separate owner approval.' || ! java_has "$MAIN_ACTIVITY" 'signalAccessStatus.setBackground(cardBackground(colorField(),10))' || ! java_has "$MAIN_ACTIVITY" 'signalAccessStatus.setBackground(cardBackground(approved?colorAccentSurface():colorField(),10))' || ! java_has "$MAIN_ACTIVITY" 'consoleScrollView.setBackground(cardBackground(colorField(),14))' || ! java_has "$MAIN_ACTIVITY" 'AI ACCESS OFF\nNo owner-approved session.\nSend your private URL in your AI chat;\nenter the 20-digit challenge in the approval popup on this main screen.'; then
    echo 'Homepage must show AGENTDROID with the SETTINGS subtitle; the agent workspace must retain its inner status/log panels and the live browser view must remain attached while hidden; the XML audit report must be available.' >&2
    exit 1
fi
if [[ ! -s "$APK_ROOT/res/layout/view_audit_report.xml" ]] || ! grep -q '@+id/audit_metric_document_width_value' "$APK_ROOT/res/layout/view_audit_report.xml" || ! grep -q '@+id/audit_metric_css_rules_value' "$APK_ROOT/res/layout/view_audit_report.xml" || ! grep -q '@+id/audit_issue_horizontal_overflow' "$APK_ROOT/res/layout/view_audit_report.xml"; then
    echo 'The structured page-audit XML layout is missing required metric or issue fields.' >&2
    exit 1
fi
if ! java_has "$PAGE_INSPECTOR" 'Document width: ' || ! java_has "$PAGE_INSPECTOR" 'Cross-origin stylesheets blocked: ' || ! java_has "$PAGE_INSPECTOR" 'Accessible CSS rules captured: '; then
    echo 'The text audit fallback must use the same ordered structure metrics as the report layout.' >&2
    exit 1
fi
if grep -En 'CloudModelClient|SecretStore|showModelSettings|settingsField|PREF_ENDPOINT|PREF_MODEL|PREF_SHARE|MODEL_SYSTEM_PROMPT|model_endpoint|model_name|share_page_context' "$MAIN_ACTIVITY"; then
    echo 'The in-app model-provider settings and key path must stay removed.' >&2
    exit 1
fi
for removed in "$APK_ROOT/src/studio/topt/agentdroid/agent/CloudModelClient.java" "$APK_ROOT/src/studio/topt/agentdroid/security/SecretStore.java" "$APK_ROOT/res/drawable/ic_signal.xml" "$APK_ROOT/res/drawable/ic_theme.xml"; do
    if [[ -e "$removed" ]]; then
        echo "Obsolete model or Wi-Fi UI resource remains: $removed" >&2
        exit 1
    fi
done
for icon in ic_theme_auto.xml ic_theme_light.xml ic_theme_dark.xml ic_console.xml ic_browser.xml; do
    [[ -s "$APK_ROOT/res/drawable/$icon" ]] || { echo "Appearance icon is missing: $icon" >&2; exit 1; }
done
if ! java_has "$APK_ROOT/src/studio/topt/agentdroid/LegacyModelSettingsCleanup.java" 'remove("model_endpoint").remove("model_name").remove("share_page_context")' || ! java_has "$APK_ROOT/src/studio/topt/agentdroid/LegacyModelSettingsCleanup.java" 'SECURE_PREFS="agentdroid_secure"' || ! java_has "$MAIN_ACTIVITY" 'LegacyModelSettingsCleanup.run(this)'; then
    echo 'Legacy model settings and encrypted provider keys must be cleared on upgrade.' >&2
    exit 1
fi

if ! java_has "$CLOUDFLARE_PROVISIONER" '"/user/tokens/verify"'; then
    echo 'Cloudflare deployment must verify the API token before provisioning resources.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'verifyAccess(account, token, hostname, listener)'; then
    echo 'Cloudflare deployment must verify the active website zone for its selected custom hostname.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'resolveManagedZone(account, hostname, token)' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'attachWorkerDomain(account, name, hostname, token)' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" '"/accounts/" + account + "/workers/domains"'; then
    echo 'Automatic hosting must attach the selected custom hostname to the Worker in an account-owned zone.' >&2
    exit 1
fi
if java_has "$CLOUDFLARE_PROVISIONER" '"/accounts/" + account + "/workers/subdomain"' \
        || java_has "$CLOUDFLARE_PROVISIONER" '"/accounts/" + account + "/workers/scripts/" + workerName + "/subdomain"'; then
    echo 'Automatic hosting must not create or modify a workers.dev subdomain.' >&2
    exit 1
fi
if java_has "$CLOUDFLARE_PROVISIONER" 'awaitCustomDomainHealth' \
        || java_has "$CLOUDFLARE_PROVISIONER" '300L'; then
    echo 'Automatic hosting must not use a five-minute DNS polling countdown.' >&2
    exit 1
fi
if java_has "$CLOUDFLARE_PROVISIONER" 'apiJson("DELETE", "/accounts/" + account + "/workers/domains/' \
        || java_has "$CLOUDFLARE_PROVISIONER" 'apiJson("DELETE", "/accounts/" + account + "/workers/scripts/'; then
    echo 'Automatic hosting must not delete a live Worker Custom Domain or Worker script during updates.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'domain.put("override_existing_origin", true)' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'public static String repairCustomDomain(' \
        || ! java_has "$SIGNAL_SETTINGS" 'repairCloudflareButton = button("Repair Cloudflare hostname")' \
        || ! java_has "$SIGNAL_CLIENT" 'lookupCloudflareDoh(' \
        || ! java_has "$SIGNAL_CLIENT" 'Dns.SYSTEM.lookup(hostname)' \
        || ! java_has "$SIGNAL_CLIENT" 'application/dns-json' \
        || ! java_has "$SIGNAL_SETTINGS" 'deployed.baseUrl + "/api/health"' \
        || ! java_has "$SIGNAL_SETTINGS" 'SignalBridgeClient.checkHealth(deployed.baseUrl)' \
        || ! java_has "$SIGNAL_SETTINGS" 'CloudflareProvisioner.requireReadyHealth(health)' \
        || ! java_has "$SIGNAL_SETTINGS" 'Continue only if you authorize this hostname routing repair.'; then
    echo 'Automatic hosting must preserve live Worker/DNS resources, use secure DNS fallback, and offer a non-destructive Custom Domain repair.' >&2
    exit 1
fi
if java_has "$CLOUDFLARE_PROVISIONER" '"type", "browser_rendering"' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" '.put("type", "browser").put("name", "BROWSER")'; then
    echo 'Cloudflare Worker uploads must use the current browser binding type for BROWSER.' >&2
    exit 1
fi
if java_has "$SIGNAL_SETTINGS" 'Browser Run: Edit'; then
    echo 'Browser Run REST API permission must not be required for the Worker binding deployment flow.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'verifyCloudflareAccess()'; then
    echo 'Signal settings must expose the read-only Cloudflare access check.' >&2
    exit 1
fi
if java_has "$MAIN_ACTIVITY" 'LOCAL EXECUTOR' || java_has "$MAIN_ACTIVITY" 'pageStatus'; then
    echo 'Redundant readiness and duplicate page URL text must stay removed from the browser UI.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'R.drawable.ic_status_ready' || ! java_has "$MAIN_ACTIVITY" 'R.drawable.ic_status_not_ready'; then
    echo 'The brand bar must use green and red vector readiness dots.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'PREF_JS_ALLOWED_ORIGINS="javascript_allowed_origins"' || ! java_has "$MAIN_ACTIVITY" 'putStringSet(PREF_JS_ALLOWED_ORIGINS,updated).commit()' || ! java_has "$MAIN_ACTIVITY" 'applyStoredJavaScriptPolicy(safe)' || ! java_has "$MAIN_ACTIVITY" 'private static boolean isWebsiteAddressInput(String value)' || ! java_has "$MAIN_ACTIVITY" "value.indexOf('.')<1" || ! java_has "$MAIN_ACTIVITY" 'AgentActionExecutor.safeWebUrl(entered)'; then
    echo 'JavaScript choices must persist per HTTPS origin and browser input must distinguish domains from search text.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'contentContainer.setPadding(0,0,0,0)' || ! java_has "$MAIN_ACTIVITY" 'pane.setBackgroundColor(colorSurface())'; then
    echo 'The main browser view must use the screen without an outer rounded card or gutters.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'request.isForMainFrame()' || ! java_has "$MAIN_ACTIVITY" 'applyStoredJavaScriptPolicyForMainFrame(request)' || ! java_has "$MAIN_ACTIVITY" 'updateJavaScriptToggle(isJavaScriptEnabledForCurrentPage())'; then
    echo 'Saved JavaScript permission must apply only to main-frame navigations and the console must restore the current site state when opened.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'javascriptToggle = smallButton' || ! java_has "$MAIN_ACTIVITY" 'Tap JS OFF beside Inspect'; then
    echo 'The JavaScript toggle must remain beside Inspect with clear guidance.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'BridgeCredentialStore.saveCloudflareCredentials(this, account, token)'; then
    echo 'Successful Cloudflare access verification must persist the account and token securely.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'BridgeCredentialStore.saveCloudflareCredentials(context, account, token)'; then
    echo 'Automatic deployment must persist credentials after its successful access verification.' >&2
    exit 1
fi
if ! java_has "$CREDENTIAL_STORE" 'CLOUDFLARE_API_TOKEN_CIPHER' || ! java_has "$CREDENTIAL_STORE" 'AES/GCM/NoPadding'; then
    echo 'Cloudflare API tokens must be stored using Android Keystore-backed authenticated encryption.' >&2
    exit 1
fi
if ! java_has "$CREDENTIAL_STORE" 'readCloudflareApiToken(Context context)'; then
    echo 'Saved Cloudflare API tokens must be restored by the credential store.' >&2
    exit 1
fi
python3 - "$SIGNAL_SETTINGS" <<'PY'
import re
import sys

source = open(sys.argv[1], encoding="utf-8").read()
pattern = re.compile(r"accessUrl\s*\.\s*setText\s*\(")

def extract_argument(start):
    depth = 1
    index = start
    quote = None
    while index < len(source):
        char = source[index]
        if quote:
            if char == "\\":
                index += 2
                continue
            if char == quote:
                quote = None
        elif char in ('"', "'"):
            quote = char
        elif source.startswith("//", index):
            end = source.find("\n", index + 2)
            index = len(source) if end < 0 else end
            continue
        elif source.startswith("/*", index):
            end = source.find("*/", index + 2)
            index = len(source) if end < 0 else end + 2
            continue
        elif char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return source[start:index].strip()
        index += 1
    raise SystemExit("Unclosed accessUrl.setText call.")

calls = list(pattern.finditer(source))
for call in calls:
    argument = extract_argument(call.end())
    if not (argument.startswith('"') and argument.endswith('"')):
        raise SystemExit("Private Signal URL material must never be rendered in a TextView.")
    if re.search(r"(?i)(/secret=|controlCode|privateUrl|deviceToken|session=)", argument):
        raise SystemExit("Private Signal URL material must never be rendered in a TextView.")
PY
if grep -n 'redactedPrivateUrl' "$SIGNAL_SETTINGS"; then
    echo 'Remove masked private URL previews from Signal UI.' >&2
    exit 1
fi
if java_has "$MAIN_ACTIVITY" 'ANDROID-FIRST'; then
    echo 'The obsolete ANDROID-FIRST home label must remain removed.' >&2
    exit 1
fi
if ! grep -q 'WebView returned no page snapshot' "$PAGE_INSPECTOR"; then
    echo 'Page inspection must safely handle null JavaScript evaluation results.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_CLIENT" 'return HTTP.newCall(request);' \
        || java_has "$SIGNAL_CLIENT" 'forSignalHostname' \
        || grep -Fq 'forSignalHostname' "$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareTlsPins.java"; then
    echo 'Signal custom domains must use Android platform CA validation instead of pinning rotating Cloudflare edge certificates.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'cloudflareCustomHostname' \
        || ! java_has "$SIGNAL_SETTINGS" 'normalizeCustomHostname'; then
    echo 'Automatic Cloudflare hosting must require and validate an explicit custom hostname.' >&2
    exit 1
fi
if ! grep -q 'android:networkSecurityConfig="@xml/network_security_config"' "$APK_ROOT/AndroidManifest.xml" \
        || ! grep -q '<pin-set' "$APK_ROOT/res/xml/network_security_config.xml"; then
    echo 'Android Network Security Config must enforce certificate pins for Cloudflare endpoints.' >&2
    exit 1
fi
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
if ! java_has "$SIGNAL_CLIENT" 'return HTTP.newCall(request);' \
        || java_has "$SIGNAL_CLIENT" 'certificatePinner('; then
    echo 'Signal bridge HTTPS must retain system trust and hostname validation for Cloudflare custom domains.' >&2
    exit 1
fi
if ! grep -q 'certificatePinner(CloudflareTlsPins.PINNER)' \
        "$APK_ROOT/src/studio/topt/agentdroid/bridge/CloudflareProvisioner.java"; then
    echo 'Cloudflare API requests must retain the fixed api.cloudflare.com certificate pinner.' >&2
    exit 1
fi
MAIN_ACTIVITY="$APK_ROOT/src/studio/topt/agentdroid/MainActivity.java"
if java_has "$MAIN_ACTIVITY" 'Download JSON' \
        || java_has "$MAIN_ACTIVITY" 'REQUEST_EXPORT_CONSOLE_JSON' \
        || java_has "$MAIN_ACTIVITY" 'Intent.ACTION_CREATE_DOCUMENT' \
        || java_has "$MAIN_ACTIVITY" 'buildConsoleExportJson()'; then
    echo 'The console must not expose a JSON download button or document-export action.' >&2
    exit 1
fi

if ! java_has "$MAIN_ACTIVITY" 'onRenderProcessGone'; then
    echo 'WebView renderer termination must be handled without crashing the app.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_CLIENT" 'public static JSONObject heartbeat' \
        || ! java_has "$SIGNAL_CLIENT" 'public static JSONObject publishLocalCrawl' \
        || ! java_has "$MAIN_ACTIVITY" 'SignalBridgeClient.getHistory(base,deviceToken)' \
        || ! java_has "$MAIN_ACTIVITY" 'Choose approved AI session' \
        || ! java_has "$MAIN_ACTIVITY" 'PREF_PENDING_SIGNAL_RESULT' \
        || ! java_has "$MAIN_ACTIVITY" 'sendSignalHeartbeatIfDue()' \
        || ! java_has "$MAIN_ACTIVITY" 'activityResumed=true' \
        || ! java_has "$MAIN_ACTIVITY" 'Cloudflare confirmed storage' \
        || ! java_has "$MAIN_ACTIVITY" 'promptShareLocalCrawl(result)' \
        || ! grep -Fq 'path === "/api/device/heartbeat"' "$WORKER_SOURCE"; then
    echo 'Remote phone jobs must keep a heartbeat, persist result uploads until acknowledged, and allow explicit sharing of local crawl reports.' >&2
    exit 1
fi
if ! grep -Fq 'path === "/api/device/publish"' "$WORKER_SOURCE" \
        || ! grep -Fq 'Job already has a different terminal result.' "$WORKER_SOURCE"; then
    echo 'Cloudflare must support authenticated local-crawl publishing and idempotent result delivery.' >&2
    exit 1
fi

if ! java_has "$MAIN_ACTIVITY" 'onSafeBrowsingHit'; then
    echo 'WebView Safe Browsing hits must have an explicit fail-closed response.' >&2
    exit 1
fi
if java_has "$MAIN_ACTIVITY" 'response.proceed()'; then
    echo 'Safe Browsing must never proceed past a flagged destination.' >&2
    exit 1
fi

if ! java_has "$CLOUDFLARE_PROVISIONER" 'public static String enableAiCrawling' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" '"/zones/" + zoneId + "/bot_management"' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" '"/zones?name=" + zoneName'; then
    echo 'AI website access must resolve a Cloudflare zone and use its Bot Management API.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'update.put("ai_user", "disabled")' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'update.put("ai_search", "disabled")' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'update.put("crawler_protection", "disabled")' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'update.put("bot_preference_sync_enabled", true)'; then
    echo 'AI crawling access must allow agent/search traffic, enable managed preference sync and disable the AI link-maze deterrent.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" 'domain.endsWith(".workers.dev")' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'shared workers.dev zone'; then
    echo 'The AI website access action must explain that workers.dev is not a configurable zone.' >&2
    exit 1
fi
if ! java_has "$CLOUDFLARE_PROVISIONER" '"ai_training"' \
        || grep -Eq 'put\("ai_training",[[:space:]]*"disabled"\)' "$CLOUDFLARE_PROVISIONER"; then
    echo 'AI website access must preserve the existing AI training preference.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'button("Enable AI crawling access")' \
        || ! java_has "$SIGNAL_SETTINGS" 'CloudflareProvisioner.enableAiCrawling(domain, token' \
        || ! java_has "$SIGNAL_SETTINGS" 'setTitle("Allow AI crawling for this website?")'; then
    echo 'Signal settings must provide a separately confirmed AI crawling access action.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'Zone: Zone Read' \
        || ! java_has "$SIGNAL_SETTINGS" 'Zone: Bot Management Read' \
        || ! java_has "$SIGNAL_SETTINGS" 'Zone: Bot Management Edit'; then
    echo 'The AI crawling setup guide must document its least-privilege Cloudflare token permissions.' >&2
    exit 1
fi
if ! java_has "$CREDENTIAL_STORE" 'public static void saveWorkerSetupSecret' \
        || ! java_has "$CREDENTIAL_STORE" 'public static String readWorkerSetupSecret' \
        || ! java_has "$CLOUDFLARE_PROVISIONER" 'saveWorkerSetupSecret(context, setupCode)' \
        || ! java_has "$SIGNAL_SETTINGS" 'BridgeCredentialStore.readWorkerSetupSecret(this)'; then
    echo 'The current Cloudflare Worker SETUP_CODE must be persisted and restored using encrypted on-device storage.' >&2
    exit 1
fi
if java_has "$SIGNAL_SETTINGS" 'setupCode.setText("");'; then
    echo 'Successful pairing must not discard the recoverable Worker setup secret from the settings screen.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'restoreSavedWorkerSetupSecret' \
        || ! java_has "$SIGNAL_SETTINGS" 'toggleWorkerSetupSecretVisibility' \
        || ! java_has "$SIGNAL_SETTINGS" 'copyWorkerSetupSecret'; then
    echo 'Signal settings must provide restore, show and copy actions for the encrypted Worker setup secret.' >&2
    exit 1
fi
if ! java_has "$MAIN_ACTIVITY" 'pasteVerificationCode(verification)' \
        || ! java_has "$MAIN_ACTIVITY" 'PREF_SIGNAL_SESSION_EXPIRES_AT' \
        || ! java_has "$MAIN_ACTIVITY" 'AI ACCESS OFF'; then
    echo 'The AI approval popup must support code paste and the main screen must show explicit session-access status.' >&2
    exit 1
fi
if ! java_has "$SIGNAL_SETTINGS" 'popup on the main AgentDroid browser screen' \
        || ! java_has "$SIGNAL_SETTINGS" 'does not approve a private AgentDroid session'; then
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
        || ! grep -Eq '"minify":[[:space:]]*true' "$ROOT/bridge/cloudflare/wrangler.jsonc" \
        || ! grep -Eq '"minify":[[:space:]]*true' "$ROOT/bridge/cloudflare/wrangler.build.jsonc" \
        || ! grep -Eq '"esbuild":[[:space:]]*"0[.]28[.]2"' "$ROOT/bridge/cloudflare/package.json" \
        || [[ ! -s "$MINIFIER" ]]; then
    echo 'Production builds must minify embedded browser JavaScript and the Cloudflare Worker with pinned tooling.' >&2
    exit 1
fi
if ! grep -Fq 'WindowInsets.Type.systemBars()' "$APK_ROOT/src/studio/topt/agentdroid/SystemBarInsets.java" \
        || ! grep -Fq 'WindowInsets.Type.displayCutout()' "$APK_ROOT/src/studio/topt/agentdroid/SystemBarInsets.java"; then
    echo 'Modern Android layouts must account for system bars and display cutouts.' >&2
    exit 1
fi
python3 - "$MAIN_ACTIVITY" <<'PY'
import sys
source = open(sys.argv[1], encoding="utf-8").read()
theme = source.find('navigationButton(themeIcon,"Change appearance")')
settings = source.find('navigationButton(R.drawable.ic_settings,"Open settings")')
console = source.find('navigationButton(R.drawable.ic_console,"Open agent console")')
if min(theme, settings, console) < 0 or not theme < settings < console:
    raise SystemExit("Top-right navigation order must be THEME, SETTINGS, CONSOLE.")
for required in (
    'Button send=smallButton("Send",true)',
    'PREF_CONSOLE_HISTORY',
    'private void persistConsoleHistory()',
):
    if required not in source:
        raise SystemExit("Persistent chat console is missing: " + required)
if any(removed in source for removed in (
    'Button download=smallButton("Download JSON",false)',
    'private void downloadConsoleHistory()',
    'ACTION_CREATE_DOCUMENT',
)):
    raise SystemExit("The removed JSON export control must stay absent.")
print("Console chat history and header order checks passed.")
PY
printf 'Source policy checks passed.\n'

