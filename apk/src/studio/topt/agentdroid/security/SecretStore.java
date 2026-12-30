package studio.topt.agentdroid.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class SecretStore {
    private static final String STORE = "agentdroid_secure";
    private static final String KEY_ALIAS = "agentdroid_api_key_v1";
    private static final String CIPHER_KEY = "api_key_ciphertext";
    private static final String IV_KEY = "api_key_iv";
    private static final byte[] AAD = "AgentDroid:model-api-key:v1".getBytes(StandardCharsets.UTF_8);

    private SecretStore() { }

    public static void saveApiKey(Context context, String value) throws Exception {
        if (value == null || value.trim().isEmpty()) {
            clearApiKey(context);
            return;
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        byte[] plaintext = value.trim().getBytes(StandardCharsets.UTF_8);
        byte[] encrypted;
        try {
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            cipher.updateAAD(AAD);
            encrypted = cipher.doFinal(plaintext);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
        byte[] iv = cipher.getIV();
        try {
            SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
            prefs.edit()
                    .putString(CIPHER_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(IV_KEY, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .apply();
        } finally {
            Arrays.fill(encrypted, (byte) 0);
            Arrays.fill(iv, (byte) 0);
        }
    }

    public static String readApiKey(Context context) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        String ciphertext = prefs.getString(CIPHER_KEY, null);
        String iv = prefs.getString(IV_KEY, null);
        if (ciphertext == null || iv == null) return "";
        byte[] data = Base64.decode(ciphertext, Base64.NO_WRAP);
        byte[] nonce = Base64.decode(iv, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        try {
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(AAD);
            byte[] plaintext = cipher.doFinal(data);
            try {
                return new String(plaintext, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } finally {
            Arrays.fill(data, (byte) 0);
            Arrays.fill(nonce, (byte) 0);
        }
    }

    public static void clearApiKey(Context context) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .remove(CIPHER_KEY).remove(IV_KEY).apply();
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            throw new IllegalStateException("Encrypted API-key storage requires Android 6.0 or later.");
        }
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
