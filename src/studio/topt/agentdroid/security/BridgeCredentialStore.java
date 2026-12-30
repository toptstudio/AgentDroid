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

    public static void clear(Context context) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().clear().apply();
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS);
        } catch (Exception ignored) { }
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
