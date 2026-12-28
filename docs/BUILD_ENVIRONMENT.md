# Build environment

AgentDroid uses the installed Android SDK and a small shell build pipeline instead of checking Android toolchain binaries into source control.

| Stage | Tool | Input |
|---|---|---|
| Resources | Android Build Tools `aapt2` | `res/` and `AndroidManifest.xml` |
| Java compilation | JDK `javac` | Java source and platform `android.jar` |
| DEX | Android Build Tools D8 | Compiled `.class` files |
| Packaging | `zip` | Resource APK and DEX files |
| Signing | Android Build Tools `apksigner` | AgentDroid signing key |
| Verification | `apksigner verify` and ZIP integrity test | Newly generated APK |

## Local requirements

- JDK 17 or newer.
- Android SDK Platform 36.
- Android SDK Build Tools 36.0.0.
- `zip` and `unzip`.

The build script reads `ANDROID_SDK_ROOT` (or `ANDROID_HOME`), `ANDROID_API_LEVEL` and `ANDROID_BUILD_TOOLS_VERSION`. It does not install packages system-wide or download toolchains during a build.

## Signing

The application uses its own PKCS#12 signing keystore at `signing/ai-browser-release.keystore`. The build creates this identity on first use if no keystore exists. The signing directory is ignored by Git. Preserve the same keystore and password for all future release updates; a newly generated key cannot update an app signed by the old key.

GitHub Actions uses a temporary per-run key unless the repository is configured with `AIBROWSER_SIGNING_KEYSTORE_BASE64`, `AIBROWSER_KEYSTORE_PASS` and optionally `KEYSTORE_ALIAS` secrets. Temporary CI artifacts are for build/testing, not stable in-place updates across runs.
