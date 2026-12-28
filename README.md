# AgentDroid

**Product name:** AI Browser  
**Android package:** `studio.topt.ai.browser`  
**Initial version:** `0.1.0`  
**Implementation:** Java-only Android application code.

AgentDroid is the source repository for Topt Studio's Android AI Browser: a browser with an optional AI agent workspace for page inspection, browser diagnostics and user-approved browser actions. The app is designed so the Android application validates and executes supported actions locally rather than exposing privileged native methods to website JavaScript.

## Current foundation

- Standalone Android WebView browser with address navigation, back/forward and reload.
- Responsive two-surface interface: browser page plus a separate agent workspace.
- On-device page inspection: title, URL, visible text, sanitized HTML snapshot, headings, links, buttons, forms, images and basic layout/accessibility heuristics.
- Browser diagnostics for JavaScript console errors, main-frame load failures, HTTP errors and blocked TLS certificate failures.
- Local task actions for navigation, history, reload, scrolling, page text search and page audit.
- Optional OpenAI-compatible Chat Completions integration for bounded multi-step browser action planning.
- API-key encryption using Android Keystore with AES-GCM.
- Page-context sharing is disabled by default and requires the user to enable it.
- No native JavaScript interface is exposed to website content.
- Password/file fields and likely consequential actions are refused by the initial action executor.

This is an early foundation, not a finished autonomous agent. It does not yet include multi-tab management, a local on-device language model, a project-file workspace, Git operations, source-code patching, breakpoint debugging, full network request interception or release-grade browser isolation. The inspector can examine the live DOM; it cannot recover arbitrary website server-side source code.

## Project layout

```text
AgentDroid/
├── AndroidManifest.xml
├── build.sh
├── src/studio/topt/ai/browser/
│   ├── MainActivity.java
│   ├── DiagnosticLog.java
│   ├── agent/
│   │   ├── AgentActionExecutor.java
│   │   └── CloudModelClient.java
│   ├── browser/PageInspector.java
│   └── security/SecretStore.java
├── res/
├── docs/
└── .github/workflows/android-build.yml
```

Application logic is Java. Android manifest and resources are XML. There are no Kotlin, Gradle, React, Flutter or embedded HTML/CSS/JS application UI sources. JavaScript is injected only to inspect and operate the webpage loaded inside WebView.

## Build locally

Requirements:

- JDK 17 or newer (`java`, `javac`, `keytool`)
- Android SDK platform 36
- Android SDK Build Tools 36.0.0
- `zip` and `unzip`

Set `ANDROID_SDK_ROOT` (or `ANDROID_HOME`) to the SDK location and then run:

```bash
export ANDROID_API_LEVEL=36
export ANDROID_BUILD_TOOLS_VERSION=36.0.0
export AIBROWSER_KEYSTORE_PASS='use-a-strong-private-password'
./build.sh
```

The first local build creates `signing/ai-browser-release.keystore`. Keep the keystore and password backed up securely; never commit or share them. Future app updates must use the same signing identity. If a build uses a different key, Android will not install it as an update over an APK signed with the previous key.

The build uses the installed Android SDK (`aapt2`, platform `android.jar`, D8 and `apksigner`). SDK binaries and Debian packages are deliberately not checked into this repository.

## GitHub Actions

Every push to `main`, pull request targeting `main`, or manual workflow dispatch runs the Android build, CodeQL `security-extended` analysis, APK metadata/ZIP/signature checks and artifact upload. The default CI build creates a temporary signing identity for that run, suitable for testing and installation from that particular artifact. It is not a persistent update key.

To make CI artifacts installable as updates across runs, configure repository Actions secrets:

- `AIBROWSER_SIGNING_KEYSTORE_BASE64`: base64-encoded PKCS#12 keystore.
- `AIBROWSER_KEYSTORE_PASS`: keystore password.
- `KEYSTORE_ALIAS`: alias in the keystore (defaults to `aibrowser` when omitted).

Never upload the keystore or password to the repository or an issue.

## Optional model endpoint

The cloud integration expects an OpenAI-compatible `POST /chat/completions` endpoint returning the standard `choices[0].message.content` response. Configure the endpoint and model in the app. Provider quotas, context limits and model behaviour remain provider-dependent; the app does not turn a limited free model into a premium model.

## Privacy and safety notes

- Page-context sharing is off until the user explicitly enables it.
- A configured endpoint receives task and page context only when sharing is enabled.
- The model API key is stored encrypted with an Android Keystore key.
- Website JavaScript cannot call a native Java interface exposed by this application.
- Website camera/microphone/location permission requests are denied by default.
- TLS certificate errors are cancelled; the browser does not offer a bypass.
- Untrusted webpage text is treated as data, not as trusted agent instructions.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/BUILD_ENVIRONMENT.md](docs/BUILD_ENVIRONMENT.md) for more detail.
