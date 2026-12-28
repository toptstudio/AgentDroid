# Build environment

AgentDroid uses a small shell build pipeline with the installed Android SDK. It does not rely on Gradle or check the SDK into the repository.

## Toolchain

| Stage | Tool | Input |
|---|---|---|
| Resource compilation/linking | Android Build Tools `aapt2` | `res/`, `AndroidManifest.xml` |
| Java compilation | JDK `javac` | Java source and platform `android.jar` |
| Shrinking/optimization/obfuscation/DEX | R8 8.1.56 | Compiled `.class` files |
| Packaging | `zip` | Resource APK and generated DEX |
| Signing | Android Build Tools `apksigner` | AgentDroid PKCS#12 key |
| Verification | `aapt2`, `unzip`, `apksigner verify` | Final APK |

## Requirements

- JDK 17 or newer.
- Android SDK Platform 37.
- Android SDK Build Tools 37.0.0.
- `zip`, `unzip`, `curl`, `sha256sum`.

The script reads `ANDROID_SDK_ROOT` (or `ANDROID_HOME`), `ANDROID_API_LEVEL` and `ANDROID_BUILD_TOOLS_VERSION`. The defaults target API 37 and Build Tools 37.0.0.

## R8

If `toolchain/r8.jar` exists, the build uses it directly. Otherwise it retrieves the pinned R8 8.1.56 artifact from Google's Maven repository over HTTPS. To use another reviewed R8 jar, set `R8_JAR` or place it at `toolchain/r8.jar`.

R8 output is written to the ignored `.build/reports/` directory during the build and copied to `release/output/reports/` for the CI artifact. The mapping and usage reports are diagnostic files and should not be published as public release assets.

## Signing

The app signs with `signing/agentdroid-release.keystore`, a PKCS#12 file created on the first build. This key belongs only to AgentDroid and must not be shared with WebServer-Android or another application.

Back up the keystore and password. Replacing or losing the key prevents Android from treating future packages as an update to an installed APK signed with the old key.

For GitHub Actions, provide the persistent key using the repository secrets `AIBROWSER_SIGNING_KEYSTORE_BASE64`, `AIBROWSER_KEYSTORE_PASS` and optional `KEYSTORE_ALIAS`. Without a persistent key the workflow creates a temporary CI-only identity; those artifacts are for verification/testing and cannot be assumed to update one another.

## Outputs

The release output directory contains the signed APK, build metadata, signature verification, SHA-256 checksum and private diagnostic reports. CI uploads them as an Actions artifact with limited retention. The public source repository does not contain a private signing key.
