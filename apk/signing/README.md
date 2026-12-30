AgentDroid debug signing key

File: agentdroid-debug.keystore
Type: PKCS#12
Alias: androiddebugkey
Store/key password: android
Certificate SHA-256: 27:41:BD:32:88:E0:1C:15:02:43:B1:96:45:EE:FB:7B:91:09:A5:3A:E5:04:3B:F6:83:8A:F1:25:C2:35:CC:D7

This public debug key is included only to make local and CI development APKs use one stable signing identity. Do not use it for production or Play Store distribution.

APK packages signed by the previous temporary CI keys cannot be updated using this key. Migrating from one of those packages requires uninstalling it first, which deletes app-private data. All subsequent packages signed by this exact key are update-compatible.
