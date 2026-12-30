# Build environment

AgentDroid uses a small shell build pipeline with the installed Android SDK. It does not rely on Gradle or check the SDK into the repository. The UI provides separate Auto, Light and Dark appearance choices with vector icons. The Settings shortcut opens the Signal and Cloudflare settings screen, and the Activity handles status/navigation bar and display-cutout insets for Android 15+ edge-to-edge enforcement.

## Toolchain

| Stage | Tool | Input |
|---|---|---|
| Resource compilation/linking | Android Build Tools `aapt2` | `apk/res/`, `apk/AndroidManifest.xml` |
| Java compilation | JDK `javac` | Java source, Android `android.jar`, OkHttp/Okio/Kotlin runtime JARs |
| HTTPS transport | OkHttp 5.5.1 | HTTP/2 via ALPN with HTTP/1.1 fallback; shared connection pool |
| Shrinking/optimization/obfuscation/DEX | R8 8.1.56 | Compiled classes and pinned runtime JARs |
| Packaging | `zip` | Resource APK and generated DEX |
| Alignment | Android Build Tools `zipalign` | Unsigned APK before signing |
| Signing | Android Build Tools `apksigner` | AgentDroid PKCS#12 key |
| Verification | `aapt2`, `unzip`, `apksigner verify` | Final APK |

## Requirements

- JDK 17 or newer.
- Node.js 22 or newer and npm (for bundling/minifying the embedded browser scripts and Cloudflare Worker).
- Android SDK Platform 36.
- Android SDK Build Tools 36.0.0.
- `zip`, `unzip`, `curl`, `sha256sum`.

The script reads `ANDROID_SDK_ROOT` (or `ANDROID_HOME`), `ANDROID_API_LEVEL` and `ANDROID_BUILD_TOOLS_VERSION`. The defaults target API 36 and Build Tools 36.0.0.

## Local agent and private Signal bridge

The in-app model-provider connector has been removed. The browser workspace no longer contains model endpoint, model name, provider API-key or page-context-sharing controls, and it does not call an external model-provider API directly. Basic browser actions, page inspection, auditing and same-origin crawling run locally. More advanced remote AI requests remain available through the separate private Signal bridge after its one-time owner approval; that bridge is not a model-provider setting in the Android app. On first launch after upgrading, `LegacyModelSettingsCleanup` removes the old provider endpoint/model/sharing preferences and encrypted provider-key preferences.

## Production code and asset optimization

Java source files are stored as compact single-line source without inline comments and are compiled with the Android SDK/JDK. The source-policy test normalizes Java token whitespace before checking required security and hosting behaviors, so those checks do not depend on source formatting. R8 then performs release-mode shrinking, optimization, obfuscation and DEX conversion. The R8 rules preserve only the manifest component names, constructors and Android framework lifecycle callbacks; ordinary screen implementation methods remain eligible for optimization and obfuscation. The build verifies that all manifest entry-point class names remain stable.

The PageInspector.java source contains the app's two embedded browser scripts. Before Java compilation, apk/scripts/minify-page-inspector.js uses the pinned esbuild 0.28.2 dependency to minify those JavaScript payloads into a generated copy under apk/.build/. The committed Java source remains compact; this build step generates a separate compilation copy and does not rewrite the checked-in source. Both scripts are syntax-checked before the generated Java copy is compiled.

Wrangler minification is enabled in both Cloudflare configurations: the normal deployment configuration and the build-only configuration used to package the Worker inside the APK. Android XML/vector resources are compiled by AAPT2 into the APK resource table. This repository currently contains no standalone HTML or CSS source files, so no artificial HTML/CSS outputs are created; any future production HTML/CSS assets should be minified with a format-aware tool in their own build pipeline.

The .build/, release/ and node_modules/ directories are generated/local outputs and are not source files to commit.

## UI layout and window insets

The main browser/agent split adapts to available width, and the Settings and connection-history screens use narrower centered content gutters on larger windows. Interactive controls use touch-friendly minimum dimensions. On API 30 and newer, shared edge-to-edge layout handling reads system-bar and display-cutout insets through WindowInsets.Type; older Android versions use the compatible legacy inset path.

## Signal HTTPS transport

The Android app is an outbound HTTPS client, not an internet-facing server. The remote Signal API remains a Cloudflare Worker backed by D1. OkHttp 5.5.1 is compiled as Java-callable JVM bytecode with its pinned Okio and Kotlin runtime dependencies. It negotiates HTTP/2 using ALPN when supported and automatically falls back to HTTP/1.1. Redirects and automatic connection retries remain disabled so bearer credentials are never forwarded and stateful ASUP GET/POST operations are not replayed ambiguously. Signal operations run on background executors, use bounded timeouts, and cap response bodies.

The build downloads exact Maven Central artifacts and verifies every JAR against a separately reviewed, hard-coded SHA-256 digest before compilation and R8 processing. Dependency version and digest pins are maintained together in `apk/build.sh`; unexpected bytes fail the build.

## Browser agent and crawling

The browser agent uses structured live-DOM observations and a small allow-listed action set rather than unrestricted generated JavaScript. Same-site crawling is GET-only, restricted to the active page origin, capped at five HTML pages and one link depth, and excludes forms, scripts, hidden nodes and common secret-bearing URL parameters. Cross-origin links are reported but never fetched by the crawler. Page-context sharing with a cloud model is opt-in.

## R8

If `apk/toolchain/r8.jar` exists, the build uses it directly. Otherwise it retrieves the pinned R8 8.1.56 artifact from Google's Maven repository over HTTPS. To use another reviewed R8 jar, set `R8_JAR` or place it at `apk/toolchain/r8.jar`.

R8 output is written to the ignored `apk/.build/reports/` directory during the build and copied to `apk/release/output/reports/` for the CI artifact. The mapping and usage reports are diagnostic files and should not be published as public release assets.

## Signing

All builds use the fixed PKCS#12 debug keystore `apk/signing/agentdroid-debug.keystore.b64` (decoded to `apk/signing/agentdroid-debug.keystore` during a build), alias `androiddebugkey`, password `android`. It is checked into the repository for consistent local and CI signing. Certificate SHA-256: `27:41:BD:32:88:E0:1C:15:02:43:B1:96:45:EE:FB:7B:91:09:A5:3A:E5:04:3B:F6:83:8A:F1:25:C2:35:CC:D7`.

This is a public debug-only signing identity. Anyone with repository access can sign as AgentDroid. Do not use it for Play Store or production releases.

Previous published CI builds used temporary keys whose private files were discarded. They cannot be updated using this new identity. Migration requires one uninstall/reinstall, which deletes app-private data. Future builds signed by this keystore will update one another.

## Outputs

The local build output directory contains the signed APK, build metadata, signature verification, SHA-256 checksum and private diagnostic reports. CI uploads only the verified APK as a time-limited artifact. Successful pushes to `AI` also update the existing testing pre-release in place; the public release contains only the APK.
