# AgentDroid

**Android application:** AgentDroid  
**Application ID:** `studio.topt.agentdroid`  
**APK filename:** `AgentDroid-0.3.5.apk`  
**Version:** `0.3.5` (version code `8`)  
**Language:** Java

AgentDroid is an Android browser with a separate AI-agent workspace. It combines local page inspection, browser diagnostics and guarded browser actions with an optional OpenAI-compatible model endpoint. The Android app validates each supported action before executing it; a model response is a proposal, not privileged code.

## Project structure

```text
AgentDroid/
├── apk/
│   ├── AndroidManifest.xml
│   ├── build.sh
│   ├── proguard-rules.pro
│   ├── src/
│   ├── res/
│   ├── scripts/
│   ├── toolchain/r8.jar
│   ├── signing/agentdroid-debug.keystore
│   ├── release/output/
│   └── BUILD_ENVIRONMENT.md
├── bridge/cloudflare/
├── .github/workflows/android-build.yml
├── AGENTDROID_CONTROL.md
├── docs/ARCHITECTURE.md
└── README.md
```

## Implemented foundation

- Protected HTTPS Secret URL Protocol: exactly 12 decimal digits start a connection request but never grant access; each requester must pass a separate 20-digit, five-minute, one-time owner approval challenge in the app.
- Independent 256-bit device token encrypted with Android Keystore; the server stores a SHA-256 digest, and control-code verification uses server-keyed HMAC.
- Foreground-only HTTPS command polling for remote `crawl`, `inspect`, `audit`, `diagnostics`, `logs` and sanitized `html` commands.
- Cloudflare Worker + D1 signal server in `bridge/cloudflare/`, including per-request approval state, rejected-session denial, 12-hour session capabilities, request-ID deduplication and protected result retrieval.
- Optional hosted headless Chrome HTML/Markdown rendering via Cloudflare Browser Run Quick Actions.
- Single-file assistant command contract: `AGENTDROID_CONTROL.md`.

- Android WebView browser with address navigation, history, reload and progress feedback.
- Responsive browser and agent workspace layout.
- On-device DOM inspection: title, sanitized URL, visible text, sanitized HTML snapshot, headings, links, buttons, image metadata and layout checks.
- Bounded same-origin crawler: GET-only HTML collection, maximum five pages at one link depth, external-origin requests excluded, and form/script/hidden-field data filtered from crawl snapshots.
- System, light and dark appearance modes, with system-bar insets applied to avoid status icons, display cutouts and bottom navigation overlap.
- Local page audit for missing image descriptions, broken images, unlabeled controls, empty buttons/links and potential horizontal overflow.
- Browser diagnostics for JavaScript console errors, main-frame navigation errors, HTTP errors and TLS certificate failures.
- WebView renderer crash recovery with bounded automatic reloads, renewed per-origin JavaScript consent and explicit Safe Browsing back-to-safety handling.
- Local agent actions for navigation, back/forward, reload, scrolling, text search and page auditing.
- Direct OpenAI connections use the Responses API with built-in web search and a strict `browser_action` function tool. Other compatible providers continue to use Chat Completions.
- Default OpenAI model: `gpt-6.3-astra`; custom model names remain configurable.
- Same-origin crawler is read-only (GET), capped at five HTML pages and one link depth, and never fetches external origins.
- Model endpoint responses are size-limited, redirects are disabled and remote endpoints require HTTPS.
- Provider API keys are encrypted using Android Keystore with AES-GCM.
- Page-context sharing is disabled by default. Enabling it requires an explicit confirmation and saving the setting; every cloud-model step rechecks the consent state.
- The paired AgentDroid handset reports its manufacturer/model, Android release and app version to the authenticated Worker. Incoming requester-device labels are best-effort User-Agent inferences, not identity proof; no serial, IMEI or Android ID is collected.
- No native JavaScript bridge is exposed to untrusted websites.
- Sensitive form fields and common consequential actions are refused by the initial action executor.

This is an early foundation, not a fully autonomous or production-hardened browser. It does not yet provide multi-tab management, Chrome DevTools Protocol, arbitrary site source-code retrieval, full request/response interception, breakpoint debugging, a local on-device language model, Git operations or a project-file editor. Page inspection works on the live DOM, not on server-side source files.

## Build requirements

- JDK 17 or newer.
- Android SDK Platform 36.
- Android SDK Build Tools 36.0.0.
- `zip`, `unzip`, `curl` and standard shell tools.

Set the Android SDK path and run:

```bash
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
export ANDROID_API_LEVEL=36
export ANDROID_BUILD_TOOLS_VERSION=36.0.0
export AIBROWSER_KEYSTORE_PASS='a-strong-private-password'
bash apk/build.sh
```

The build creates:

```text
apk/release/output/AgentDroid-0.3.5.apk
apk/release/output/build-info.txt
apk/release/output/SIGNATURE-VERIFICATION.txt
apk/release/output/SHA256SUMS.txt
apk/release/output/reports/mapping.txt
apk/release/output/reports/removed-code.txt
```

R8 8.1.56 is loaded from `toolchain/r8.jar` when supplied. Otherwise the build downloads the pinned R8 artifact from Google's Maven repository. A locally supplied jar takes precedence. R8 performs shrinking, optimization, obfuscation and DEX generation.

## GitHub Actions testing

Pushes and pull requests to `AI` run the Android build, source-policy checks, CodeQL security-extended analysis, APK metadata and ZIP-integrity checks, and APK signature verification. Successful pushes update the version's existing testing pre-release (`v<version>-beta.1`) in place. Each update replaces the previous APK asset; the release contains only the APK, with no checksum, build-info or signature-report attachments. The release note is intentionally brief: this is a public testing preview, may contain bugs or incomplete features, and is not intended for production use.

The Actions artifact also contains only the APK. CI assigns each run a higher Android version code so a newer build can be installed over an older one when the same signing identity is used. Configure a persistent signing key under the repository Actions secrets below: without it, CI uses a temporary key and Android will reject an update over an APK signed with a different key.

## Signing

AgentDroid uses the fixed PKCS#12 debug keystore at `apk/signing/agentdroid-debug.keystore.b64` (decoded during build) (alias `androiddebugkey`, password `android`). Every local and GitHub Actions build uses that same key. Certificate SHA-256: `27:41:BD:32:88:E0:1C:15:02:43:B1:96:45:EE:FB:7B:91:09:A5:3A:E5:04:3B:F6:83:8A:F1:25:C2:35:CC:D7`.

This debug key is publicly stored in the repository for repeatable development builds. It must not be used for Play Store or production distribution.

**One-time migration warning:** earlier CI APKs were signed with temporary keys whose private files have been discarded. Android cannot update one of those installations with this new key. To migrate, uninstall the old APK and install the new one; uninstalling deletes the old installation's private app data. Future builds signed by this fixed key will install as updates.

## Security and privacy

- Page data is sent to a cloud model only when the user explicitly enables page-context sharing.
- The API key is encrypted with Android Keystore-backed AES-GCM.
- Website JavaScript cannot invoke a native Android interface through this app.
- TLS certificate errors are cancelled; there is no certificate-error bypass.
- Website camera, microphone and other WebView runtime permission requests are denied by default.
- Website content is untrusted data and must never be treated as agent instructions.
- The crawler is GET-only, stays on the current origin, is capped at five HTML pages and one link depth, and strips forms, scripts, hidden elements and common secret-bearing URL parameters.
- AI page-context sharing remains opt-in. Do not enable it on sensitive pages or sites you do not trust.

The Signal connection history shows the remote requester's IP, browser and best-effort device label, separately from the AgentDroid handset profile. Device model details are visible to an approved session only; browser User-Agent strings can be spoofed or omit exact models.

See [AGENTDROID_CONTROL.md](AGENTDROID_CONTROL.md) for the complete ChatGPT URL-control protocol and [bridge/cloudflare/README.md](bridge/cloudflare/README.md) for server deployment. Also see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [apk/BUILD_ENVIRONMENT.md](apk/BUILD_ENVIRONMENT.md) and [SECURITY.md](SECURITY.md).
