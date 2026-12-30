package com.ibot.wallet.data;

import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.ibot.wallet.core.IbotCrypto;

import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/**
 * Local key protection for Phase 2.
 *
 * - The wallet seed + profile are encrypted with AES-256-GCM using a
 *   non-exportable key held in the Android Keystore (hardware-backed where the
 *   device provides it).
 * - A 6-digit PIN gates the app. The PIN is verified against a salted
 *   PBKDF2-HMAC-SHA256 hash. The PIN is NOT a Keystore user-authentication
 *   factor in Phase 2; binding keys to biometrics/PIN is Phase 3.
 */
public final class Vault {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "ibot_vault_master_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    public static final String PREF_PIN_SALT = "pin_salt";
    public static final String PREF_PIN_HASH = "pin_hash";
    public static final String PREF_FAIL_COUNT = "pin_fail_count";
    public static final String PREF_LOCK_UNTIL = "pin_lock_until";
    public static final String PREF_VAULT_BLOB = "vault_blob";

    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int PIN_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Vault() {
    }

    // --- Keystore-backed encryption ----------------------------------------

    private static synchronized SecretKey masterKey(boolean create) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            return (SecretKey) keyStore.getKey(ALIAS, null);
        }
        if (!create) {
            return null;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build();
        generator.init(spec);
        return generator.generateKey();
    }

    public static boolean hasKeystoreKey() {
        try {
            return masterKey(false) != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static synchronized String encrypt(String plaintext) throws Exception {
        SecretKey key = masterKey(true);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        byte[] ct = cipher.doFinal(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    public static synchronized String decrypt(String blob) throws Exception {
        SecretKey key = masterKey(false);
        if (key == null) {
            throw new IllegalStateException("Keystore key is missing");
        }
        byte[] raw = Base64.decode(blob, Base64.NO_WRAP);
        if (raw.length <= IV_BYTES) {
            throw new IllegalArgumentException("Encrypted blob is truncated");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES));
        byte[] pt = cipher.doFinal(raw, IV_BYTES, raw.length - IV_BYTES);
        return new String(pt, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Human-readable description of the Keystore key backing the vault. */
    public static String keySecuritySummary() {
        try {
            SecretKey key = masterKey(false);
            if (key == null) {
                return "No wallet key created yet";
            }
            // KeyFactory is the supported path to KeyInfo.
            java.security.KeyFactory factory = java.security.KeyFactory.getInstance(
                    key.getAlgorithm(), KEYSTORE);
            KeyInfo info = factory.getKeySpec(key, KeyInfo.class);
            boolean hw = isInsideSecureHardware(info);
            String level = securityLevel(info);
            String label = hw ? "Hardware-backed" : "Software-backed (not in secure hardware)";
            return label + (level != null ? " · " + level : "")
                    + "\nAES-256-GCM · alias " + ALIAS;
        } catch (Exception e) {
            return "Keystore status unavailable: " + e.getClass().getSimpleName();
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isInsideSecureHardware(KeyInfo info) {
        if (Build.VERSION.SDK_INT >= 31) {
            return info.getSecurityLevel() != KeyProperties.SECURITY_LEVEL_SOFTWARE;
        }
        try {
            return info.isInsideSecureHardware();
        } catch (Exception e) {
            return false;
        }
    }

    private static String securityLevel(KeyInfo info) {
        if (Build.VERSION.SDK_INT >= 31) {
            switch (info.getSecurityLevel()) {
                case KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT:
                    return "Trusted Execution Environment";
                case KeyProperties.SECURITY_LEVEL_STRONGBOX:
                    return "StrongBox";
                case KeyProperties.SECURITY_LEVEL_SOFTWARE:
                    return "Software keystore";
                default:
                    return "Security level " + info.getSecurityLevel();
            }
        }
        return null;
    }

    public static synchronized void deleteKeystoreKey() {
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);
            if (keyStore.containsAlias(ALIAS)) {
                keyStore.deleteEntry(ALIAS);
            }
        } catch (Exception ignored) {
        }
    }

    // --- PIN ----------------------------------------------------------------

    public static boolean isPinFormatValid(String pin) {
        if (pin == null || pin.length() != PIN_LENGTH) {
            return false;
        }
        for (int i = 0; i < pin.length(); i++) {
            if (pin.charAt(i) < '0' || pin.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    public static void setPin(SharedPreferences prefs, String pin) {
        if (!isPinFormatValid(pin)) {
            throw new IllegalArgumentException("PIN must be exactly 6 digits");
        }
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = derive(pin, salt);
        prefs.edit()
                .putString(PREF_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString(PREF_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                .putInt(PREF_FAIL_COUNT, 0)
                .putLong(PREF_LOCK_UNTIL, 0L)
                .apply();
    }

    /** Verifies the PIN and updates the attempt counter / lockout window. */
    public static boolean verifyPin(SharedPreferences prefs, String pin) {
        String saltB64 = prefs.getString(PREF_PIN_SALT, null);
        String hashB64 = prefs.getString(PREF_PIN_HASH, null);
        if (saltB64 == null || hashB64 == null) {
            return false;
        }
        byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
        byte[] expected = Base64.decode(hashB64, Base64.NO_WRAP);
        byte[] actual = derive(pin == null ? "" : pin, salt);
        boolean ok = MessageDigest.isEqual(expected, actual);
        Arrays.fill(actual, (byte) 0);
        if (ok) {
            prefs.edit().putInt(PREF_FAIL_COUNT, 0).putLong(PREF_LOCK_UNTIL, 0L).apply();
        } else {
            int fails = prefs.getInt(PREF_FAIL_COUNT, 0) + 1;
            SharedPreferences.Editor ed = prefs.edit().putInt(PREF_FAIL_COUNT, fails);
            if (fails >= MAX_ATTEMPTS) {
                int extra = fails - MAX_ATTEMPTS;
                long seconds = Math.min(300L, 30L << Math.min(extra, 5));
                ed.putLong(PREF_LOCK_UNTIL, System.currentTimeMillis() + seconds * 1000L)
                        .putInt(PREF_FAIL_COUNT, 0);
            }
            ed.apply();
        }
        return ok;
    }

    public static int remainingAttempts(SharedPreferences prefs) {
        return Math.max(0, MAX_ATTEMPTS - prefs.getInt(PREF_FAIL_COUNT, 0));
    }

    public static long lockUntil(SharedPreferences prefs) {
        long until = prefs.getLong(PREF_LOCK_UNTIL, 0L);
        return until > System.currentTimeMillis() ? until : 0L;
    }

    public static void resetAttempts(SharedPreferences prefs) {
        prefs.edit().putInt(PREF_FAIL_COUNT, 0).putLong(PREF_LOCK_UNTIL, 0L).apply();
    }

    private static byte[] derive(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] out = factory.generateSecret(spec).getEncoded();
            spec.clearPassword();
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("PIN hashing unavailable", e);
        }
    }

    public static String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        RANDOM.nextBytes(data);
        return IbotCrypto.hex(data);
    }
}
