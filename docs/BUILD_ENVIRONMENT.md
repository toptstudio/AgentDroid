# Build environment

AgentDroid uses a small shell build pipeline with the installed Android SDK. It does not rely on Gradle or check the SDK into the repository. The UI supports system/light/dark appearance, and the Activity handles status/navigation bar and display-cutout insets for Android 15+ edge-to-edge enforcement.

## Toolchain

| Stage | Tool | Input |
|---|---|---|
| Resource compilation/linking | Android Build Tools `aapt2` | `res/`, `AndroidManifest.xml` |
| Java compilation | JDK `javac` | Java source, Android `android.jar`, OkHttp/Okio/Kotlin runtime JARs |
| HTTPS transport | OkHttp 5.5.1 | HTTP/2 via ALPN with HTTP/1.1 fallback; shared connection pool |
| Shrinking/optimization/obfuscation/DEX | R8 8.1.56 | Compiled classes and pinned runtime JARs |
| Packaging | `zip` | Resource APK and generated DEX |
| Signing | Android Build Tools `apksigner` | AgentDroid PKCS#12 key |
| Verification | `aapt2`, `unzip`, `apksigner verify` | Final APK |

## Requirements

- JDK 17 or newer.
- Android SDK Platform 36.
- Android SDK Build Tools 36.0.0.
- `zip`, `unzip`, `curl`, `sha256sum`.

The script reads `ANDROID_SDK_ROOT` (or `ANDROID_HOME`), `ANDROID_API_LEVEL` and `ANDROID_BUILD_TOOLS_VERSION`. The defaults target API 36 and Build Tools 36.0.0.

## OpenAI Responses API and web search

When the configured endpoint host is `api.openai.com`, AgentDroid uses `/v1/responses`, the built-in `web_search` tool and a strict `browser_action` function schema. Other HTTPS-compatible endpoints continue to use Chat Completions for interoperability. API keys remain stored in Android Keystore and are sent only to the configured model provider.

## Signal HTTPS transport

The Android app is an outbound HTTPS client, not an internet-facing server. The remote Signal API remains a Cloudflare Worker backed by D1. OkHttp 5.5.1 is compiled as Java-callable JVM bytecode with its pinned Okio and Kotlin runtime dependencies. It negotiates HTTP/2 using ALPN when supported and automatically falls back to HTTP/1.1. Redirects and automatic connection retries remain disabled so bearer credentials are never forwarded and stateful ASUP GET/POST operations are not replayed ambiguously. Signal operations run on background executors, use bounded timeouts, and cap response bodies.

The build downloads exact Maven Central artifacts and verifies every JAR against a separately reviewed, hard-coded SHA-256 digest before compilation and R8 processing. Dependency version and digest pins are maintained together in `build.sh`; unexpected bytes fail the build.

## Browser agent and crawling

The browser agent uses structured live-DOM observations and a small allow-listed action set rather than unrestricted generated JavaScript. Same-site crawling is GET-only, restricted to the active page origin, capped at five HTML pages and one link depth, and excludes forms, scripts, hidden nodes and common secret-bearing URL parameters. Cross-origin links are reported but never fetched by the crawler. Page-context sharing with a cloud model is opt-in.

## R8

If `toolchain/r8.jar` exists, the build uses it directly. Otherwise it retrieves the pinned R8 8.1.56 artifact from Google's Maven repository over HTTPS. To use another reviewed R8 jar, set `R8_JAR` or place it at `toolchain/r8.jar`.

R8 output is written to the ignored `.build/reports/` directory during the build and copied to `release/output/reports/` for the CI artifact. The mapping and usage reports are diagnostic files and should not be published as public release assets.

## Signing

The app signs with `signing/agentdroid-release.keystore`, a PKCS#12 file created on the first build. This key belongs only to AgentDroid and must not be shared with WebServer-Android or another application.

Back up the keystore and password. Replacing or losing the key prevents Android from treating future packages as an update to an installed APK signed with the old key.

For GitHub Actions, provide the persistent key using the repository secrets `AIBROWSER_SIGNING_KEYSTORE_BASE64`, `AIBROWSER_KEYSTORE_PASS` and optional `KEYSTORE_ALIAS`. Without a persistent key the workflow creates a temporary CI-only identity; those artifacts are for verification/testing and cannot be assumed to update one another.

## Outputs

The build output directory contains the signed APK, build metadata, signature verification, SHA-256 checksum and private diagnostic reports. CI uploads them as a time-limited GitHub Actions artifact for testing. The Android Build workflow does not create a GitHub Release.
