AgentDroid debug signing key

Source file: agentdroid-debug.keystore.b64
Build output: agentdroid-debug.keystore (generated locally; ignored by Git)
Type: PKCS#12
Alias: androiddebugkey
Store/key password: android
Certificate SHA-256: 27:41:BD:32:88:E0:1C:15:02:43:B1:96:45:EE:FB:7B:91:09:A5:3A:E5:04:3B:F6:83:8A:F1:25:C2:35:CC:D7

The Base64 source is checked in so local and CI builds reproduce exactly the same development signing identity. The decoded keystore is an ignored build-time file.

This public debug key is only for repeatable testing builds. Do not use it for production or Play Store distribution. Previously published APKs used temporary keys; migrating from those requires uninstalling the older APK, which deletes app-private data. Subsequent packages signed with this exact key are update-compatible.
