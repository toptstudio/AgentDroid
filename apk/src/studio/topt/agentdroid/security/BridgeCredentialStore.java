package studio.topt.agentdroid.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class BridgeCredentialStore {
    private static final String STORE = "agentdroid_bridge_secure";
    private static final String KEY_ALIAS = "agentdroid_bridge_key_v1";
    private static final String CONTROL_CIPHER = "control_cipher";
    private static final String CONTROL_IV = "control_iv";
    private static final String DEVICE_CIPHER = "device_cipher";
    private static final String DEVICE_IV = "device_iv";
    private static final String WORKER_NAME_CIPHER = "cloudflare_worker_name_cipher";
    private static final String WORKER_NAME_IV = "cloudflare_worker_name_iv";
    private static final String WORKER_SETUP_CIPHER = "cloudflare_worker_setup_cipher";
    private static final String WORKER_SETUP_IV = "cloudflare_worker_setup_iv";
    private static final String CLOUDFLARE_ACCOUNT_CIPHER = "cloudflare_account_cipher";
    private static final String CLOUDFLARE_ACCOUNT_IV = "cloudflare_account_iv";
    private static final String CLOUDFLARE_API_TOKEN_CIPHER = "cloudflare_api_token_cipher";
    private static final String CLOUDFLARE_API_TOKEN_IV = "cloudflare_api_token_iv";

    private BridgeCredentialStore() { }

    public static void saveControlCode(Context context, String value) throws Exception {
        if (value == null || value.length() != 12) {
            throw new IllegalArgumentException("Control code must contain exactly 12 decimal digits.");
        }
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                throw new IllegalArgumentException("Control code must contain exactly 12 decimal digits.");
            }
        }
        save(context, CONTROL_CIPHER, CONTROL_IV, "AgentDroid:bridge-control:v1", value);
    }

    public static String readControlCode(Context context) throws Exception {
        return read(context, CONTROL_CIPHER, CONTROL_IV, "AgentDroid:bridge-control:v1");
    }

    public static void saveDeviceToken(Context context, String value) throws Exception {
        save(context, DEVICE_CIPHER, DEVICE_IV, "AgentDroid:bridge-device:v1", value);
    }

    public static String readDeviceToken(Context context) throws Exception {
        return read(context, DEVICE_CIPHER, DEVICE_IV, "AgentDroid:bridge-device:v1");
    }

    public static boolean hasControlCode(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return prefs.contains(CONTROL_CIPHER) && prefs.contains(CONTROL_IV);
    }

    public static boolean hasDeviceToken(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return prefs.contains(DEVICE_CIPHER) && prefs.contains(DEVICE_IV);
    }

    public static void saveCloudflareWorkerName(Context context, String value) throws Exception {
        if (value == null || !value.matches("[a-z0-9][a-z0-9-]{1,56}[a-z0-9]")) {
            throw new IllegalArgumentException("Invalid Cloudflare Worker name.");
        }
        save(context, WORKER_NAME_CIPHER, WORKER_NAME_IV,
                "AgentDroid:cloudflare-worker-name:v1", value);
    }

    public static String readCloudflareWorkerName(Context context) throws Exception {
        return read(context, WORKER_NAME_CIPHER, WORKER_NAME_IV,
                "AgentDroid:cloudflare-worker-name:v1");
    }

    public static void saveWorkerSetupSecret(Context context, String value) throws Exception {
        String secret = value == null ? "" : value.trim();
        if (secret.length() < 24 || secret.length() > 256) {
            throw new IllegalArgumentException("Worker SETUP_CODE must contain at least 24 characters.");
        }
        for (int i = 0; i < secret.length(); i++) {
            if (Character.isWhitespace(secret.charAt(i)) || Character.isISOControl(secret.charAt(i))) {
                throw new IllegalArgumentException("Worker SETUP_CODE must be one continuous value.");
            }
        }
        save(context, WORKER_SETUP_CIPHER, WORKER_SETUP_IV,
                "AgentDroid:cloudflare-worker-setup:v1", secret);
    }

    public static String readWorkerSetupSecret(Context context) throws Exception {
        return read(context, WORKER_SETUP_CIPHER, WORKER_SETUP_IV,
                "AgentDroid:cloudflare-worker-setup:v1");
    }

    public static boolean hasWorkerSetupSecret(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return prefs.contains(WORKER_SETUP_CIPHER) && prefs.contains(WORKER_SETUP_IV);
    }

    public static void clearWorkerSetupSecret(Context context) throws IOException {
        boolean removed = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .remove(WORKER_SETUP_CIPHER).remove(WORKER_SETUP_IV).commit();
        if (!removed) throw new IOException("Could not remove the saved Worker setup secret.");
    }

    public static void saveCloudflareCredentials(Context context, String accountId,
                                                 String apiToken) throws Exception {
        String account = accountId == null ? "" : accountId.trim().toLowerCase(java.util.Locale.ROOT);
        if (!account.matches("[a-f0-9]{32}")) {
            throw new IllegalArgumentException("Cloudflare Account ID must contain 32 hexadecimal characters.");
        }

        String token = apiToken == null ? "" : apiToken.trim();
        if (token.length() < 20 || token.length() > 512) {
            throw new IllegalArgumentException("Enter a valid Cloudflare API token.");
        }
        for (int i = 0; i < token.length(); i++) {
            if (Character.isWhitespace(token.charAt(i))) {
                throw new IllegalArgumentException("The Cloudflare API token must be one continuous value.");
            }
        }

        EncryptedValue encryptedAccount = null;
        EncryptedValue encryptedToken = null;
        try {
            encryptedAccount = encrypt("AgentDroid:cloudflare-account:v1", account);
            encryptedToken = encrypt("AgentDroid:cloudflare-api-token:v1", token);
            boolean saved = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                    .putString(CLOUDFLARE_ACCOUNT_CIPHER,
                            Base64.encodeToString(encryptedAccount.ciphertext, Base64.NO_WRAP))
                    .putString(CLOUDFLARE_ACCOUNT_IV,
                            Base64.encodeToString(encryptedAccount.iv, Base64.NO_WRAP))
                    .putString(CLOUDFLARE_API_TOKEN_CIPHER,
                            Base64.encodeToString(encryptedToken.ciphertext, Base64.NO_WRAP))
                    .putString(CLOUDFLARE_API_TOKEN_IV,
                            Base64.encodeToString(encryptedToken.iv, Base64.NO_WRAP))
                    .commit();
            if (!saved) throw new IOException("Could not persist the encrypted Cloudflare access settings.");
        } finally {
            if (encryptedAccount != null) encryptedAccount.clear();
            if (encryptedToken != null) encryptedToken.clear();
        }
    }

    public static String readCloudflareAccountId(Context context) throws Exception {
        return read(context, CLOUDFLARE_ACCOUNT_CIPHER, CLOUDFLARE_ACCOUNT_IV,
                "AgentDroid:cloudflare-account:v1");
    }

    public static String readCloudflareApiToken(Context context) throws Exception {
        return read(context, CLOUDFLARE_API_TOKEN_CIPHER, CLOUDFLARE_API_TOKEN_IV,
                "AgentDroid:cloudflare-api-token:v1");
    }

    public static boolean hasCloudflareCredentials(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return prefs.contains(CLOUDFLARE_ACCOUNT_CIPHER)
                && prefs.contains(CLOUDFLARE_ACCOUNT_IV)
                && prefs.contains(CLOUDFLARE_API_TOKEN_CIPHER)
                && prefs.contains(CLOUDFLARE_API_TOKEN_IV);
    }

    public static void clearCloudflareCredentials(Context context) throws IOException {
        boolean removed = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .remove(CLOUDFLARE_ACCOUNT_CIPHER)
                .remove(CLOUDFLARE_ACCOUNT_IV)
                .remove(CLOUDFLARE_API_TOKEN_CIPHER)
                .remove(CLOUDFLARE_API_TOKEN_IV)
                .commit();
        if (!removed) throw new IOException("Could not remove the saved Cloudflare credentials.");
    }

    public static void clear(Context context) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().clear().apply();
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS);
        } catch (Exception ignored) { }
    }

    private static EncryptedValue encrypt(String aadText, String value) throws Exception {
        byte[] plaintext = value.getBytes(StandardCharsets.UTF_8);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            cipher.updateAAD(aadText.getBytes(StandardCharsets.UTF_8));
            return new EncryptedValue(cipher.doFinal(plaintext), cipher.getIV());
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private static final class EncryptedValue {
        final byte[] ciphertext;
        final byte[] iv;

        EncryptedValue(byte[] ciphertext, byte[] iv) {
            this.ciphertext = ciphertext;
            this.iv = iv;
        }

        void clear() {
            Arrays.fill(ciphertext, (byte) 0);
            Arrays.fill(iv, (byte) 0);
        }
    }

    private static void save(Context context, String cipherKey, String ivKey, String aadText, String value) throws Exception {
        if (value == null || value.isEmpty()) {
            boolean removed = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                    .remove(cipherKey).remove(ivKey).commit();
            if (!removed) throw new IOException("Could not persist the credential removal.");
            return;
        }
        byte[] plaintext = value.getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = null;
        byte[] iv = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            cipher.updateAAD(aadText.getBytes(StandardCharsets.UTF_8));
            encrypted = cipher.doFinal(plaintext);
            iv = cipher.getIV();
            boolean saved = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                    .putString(cipherKey, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(ivKey, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .commit();
            if (!saved) throw new IOException("Could not persist the encrypted credential.");
        } finally {
            Arrays.fill(plaintext, (byte) 0);
            if (encrypted != null) Arrays.fill(encrypted, (byte) 0);
            if (iv != null) Arrays.fill(iv, (byte) 0);
        }
    }

    private static String read(Context context, String cipherKey, String ivKey, String aadText) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        String encryptedText = prefs.getString(cipherKey, null);
        String ivText = prefs.getString(ivKey, null);
        if (encryptedText == null || ivText == null) return "";
        byte[] encrypted = Base64.decode(encryptedText, Base64.NO_WRAP);
        byte[] iv = Base64.decode(ivText, Base64.NO_WRAP);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
            cipher.updateAAD(aadText.getBytes(StandardCharsets.UTF_8));
            byte[] plaintext = cipher.doFinal(encrypted);
            try {
                return new String(plaintext, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } finally {
            Arrays.fill(encrypted, (byte) 0);
            Arrays.fill(iv, (byte) 0);
        }
    }

    private static SecretKey getOrCreateKey() throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            throw new IllegalStateException("Bridge credential encryption requires Android 6.0 or later.");
        }
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) return (SecretKey) store.getKey(KEY_ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}
