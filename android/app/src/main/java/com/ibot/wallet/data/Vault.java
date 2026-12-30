package com.ibot.wallet.data;

import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.ibot.wallet.core.IbotCrypto;
import com.ibot.wallet.core.VaultCrypto;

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
 * Local key protection for Phase 3.
 *
 * - The wallet seed + profile JSON is encrypted with AES-256-GCM under a
 *   non-exportable Android Keystore key (hardware-backed where available).
 * - That Keystore ciphertext is itself wrapped in a PIN-bound AES-256-GCM
 *   envelope (VaultCrypto v2): PBKDF2-HMAC-SHA256 with a random 16-byte salt,
 *   210,000 iterations, independent encryption key and verifier. The PIN is
 *   therefore cryptographically required to recover the seed, not just an app
 *   UI check.
 * - Delegated per-transaction authorization (biometric-bound Keystore key) lives
 *   in TxAuthorizer; plain AES Keystore operations here are for at-rest storage.
 * - Phase 2 vaults (Keystore-only blob + PBKDF2 PIN hash) are verified and
 *   migrated to the v2 PIN-bound envelope on first successful unlock.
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
    public static final String PREF_PIN_WRAP = "pin_wrap";
    public static final String PREF_VAULT_VERSION = "vault_version";
    public static final int VAULT_VERSION = 2;

    private static final int LEGACY_PBKDF2_ITERATIONS = 120_000;
    private static final int PIN_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Vault() {
    }

    // --- Exceptions ---------------------------------------------------------

    public static class VaultException extends Exception {
        public VaultException(String message) {
            super(message);
        }
    }

    public static final class BadPinException extends VaultException {
        public final int remainingAttempts;
        public final long lockUntilMillis;

        public BadPinException(int remainingAttempts, long lockUntilMillis) {
            super("Incorrect PIN");
            this.remainingAttempts = remainingAttempts;
            this.lockUntilMillis = lockUntilMillis;
        }
    }

    public static final class LockedException extends VaultException {
        public final long lockUntilMillis;

        public LockedException(long lockUntilMillis) {
            super("Too many incorrect PIN attempts");
            this.lockUntilMillis = lockUntilMillis;
        }
    }

    public static final class CorruptException extends VaultException {
        public CorruptException(String message) {
            super(message);
        }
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
        try {
            return new String(pt, java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(pt, (byte) 0);
        }
    }

    public static boolean isPinProtectedVault(SharedPreferences prefs) {
        return prefs.getString(PREF_PIN_WRAP, null) != null;
    }

    // --- PIN-bound vault lifecycle ------------------------------------------

    /** Creates a new v2 vault: PIN envelope outside a Keystore AES-GCM envelope. */
    public static synchronized void storeWallet(SharedPreferences prefs, String sessionJson, String pin)
            throws VaultException {
        if (!isPinFormatValid(pin)) {
            throw new VaultException("PIN must be exactly 6 digits");
        }
        if (sessionJson == null) {
            throw new VaultException("Wallet data is missing");
        }
        final String innerBlob;
        final String wrapped;
        try {
            innerBlob = encrypt(sessionJson);
            wrapped = VaultCrypto.encrypt(pin, innerBlob).serialize();
        } catch (Exception e) {
            throw new VaultException("Could not protect the wallet on this device");
        }
        prefs.edit()
                .putString(PREF_VAULT_BLOB, innerBlob)
                .putString(PREF_PIN_WRAP, wrapped)
                .putInt(PREF_VAULT_VERSION, VAULT_VERSION)
                .putInt(PREF_FAIL_COUNT, 0)
                .putLong(PREF_LOCK_UNTIL, 0L)
                .remove(PREF_PIN_SALT)
                .remove(PREF_PIN_HASH)
                .apply();
    }

    /**
     * Verifies the PIN, unwraps the PIN envelope, decrypts the Keystore blob and
     * returns the session JSON. Wrong PINs update the lockout counter. A legacy
     * Phase 2 vault is verified with its old hash and migrated on success.
     */
    public static synchronized String openWallet(SharedPreferences prefs, String pin)
            throws VaultException {
        long locked = lockUntil(prefs);
        if (locked > System.currentTimeMillis()) {
            throw new LockedException(locked);
        }
        if (!isPinFormatValid(pin)) {
            fail(prefs);
            throw badPin(prefs);
        }
        String wrapped = prefs.getString(PREF_PIN_WRAP, null);
        String innerBlob = prefs.getString(PREF_VAULT_BLOB, null);
        if (wrapped != null) {
            if (innerBlob == null) {
                throw new CorruptException("Stored wallet data is incomplete on this device");
            }
            final VaultCrypto.Envelope envelope;
            try {
                envelope = VaultCrypto.Envelope.parse(wrapped);
            } catch (VaultCrypto.EnvelopeException e) {
                throw new CorruptException("Stored PIN envelope is invalid: " + e.getMessage());
            }
            final String unwrapped;
            try {
                unwrapped = VaultCrypto.decrypt(pin, envelope);
            } catch (VaultCrypto.BadPinException e) {
                fail(prefs);
                throw badPin(prefs);
            } catch (VaultCrypto.EnvelopeException e) {
                throw new CorruptException("Stored PIN envelope could not be decrypted");
            }
            if (!MessageDigest.isEqual(
                    unwrapped.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    innerBlob.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                throw new CorruptException("Stored wallet layers do not match; refusing to open");
            }
            final String json;
            try {
                json = decrypt(unwrapped);
            } catch (Exception e) {
                throw new CorruptException("Stored wallet could not be decrypted by Android Keystore");
            }
            resetAttempts(prefs);
            return json;
        }

        // Legacy Phase 2 vault: Keystore-only blob + PBKDF2 PIN hash.
        if (innerBlob == null) {
            throw new CorruptException("No wallet is stored on this device");
        }
        if (!legacyPinMatches(prefs, pin)) {
            fail(prefs);
            throw badPin(prefs);
        }
        final String json;
        try {
            json = decrypt(innerBlob);
        } catch (Exception e) {
            throw new CorruptException("Stored wallet could not be decrypted by Android Keystore");
        }
        // Migrate both layers to the v2 PIN-bound envelope while unlocked.
        try {
            String migrated = VaultCrypto.encrypt(pin, innerBlob).serialize();
            prefs.edit()
                    .putString(PREF_PIN_WRAP, migrated)
                    .putInt(PREF_VAULT_VERSION, VAULT_VERSION)
                    .putInt(PREF_FAIL_COUNT, 0)
                    .putLong(PREF_LOCK_UNTIL, 0L)
                    .remove(PREF_PIN_SALT)
                    .remove(PREF_PIN_HASH)
                    .apply();
        } catch (VaultCrypto.EnvelopeException e) {
            throw new CorruptException("Could not migrate the wallet to PIN-bound protection");
        }
        resetAttempts(prefs);
        return json;
    }

    /**
     * Re-wraps the existing Keystore blob with a new PIN-derived envelope. The
     * current PIN is verified cryptographically by opening the wallet first.
     */
    public static synchronized void changePin(SharedPreferences prefs, String currentPin, String newPin)
            throws VaultException {
        if (!isPinFormatValid(newPin)) {
            throw new VaultException("New PIN must be exactly 6 digits");
        }
        if (currentPin != null && currentPin.equals(newPin)) {
            throw new VaultException("Choose a PIN different from the current one");
        }
        long locked = lockUntil(prefs);
        if (locked > System.currentTimeMillis()) {
            throw new LockedException(locked);
        }
        openWallet(prefs, currentPin);
        String innerBlob = prefs.getString(PREF_VAULT_BLOB, null);
        if (innerBlob == null) {
            throw new CorruptException("No wallet is stored on this device");
        }
        try {
            String wrapped = VaultCrypto.encrypt(newPin, innerBlob).serialize();
            prefs.edit()
                    .putString(PREF_PIN_WRAP, wrapped)
                    .putInt(PREF_VAULT_VERSION, VAULT_VERSION)
                    .putInt(PREF_FAIL_COUNT, 0)
                    .putLong(PREF_LOCK_UNTIL, 0L)
                    .remove(PREF_PIN_SALT)
                    .remove(PREF_PIN_HASH)
                    .apply();
        } catch (VaultCrypto.EnvelopeException e) {
            throw new VaultException("Could not protect the wallet with the new PIN");
        }
    }

    /** Human-readable description of the Keystore key backing the vault. */
    public static String keySecuritySummary() {
        try {
            SecretKey key = masterKey(false);
            if (key == null) {
                return "No wallet key created yet";
            }
            java.security.KeyFactory factory = java.security.KeyFactory.getInstance(
                    key.getAlgorithm(), KEYSTORE);
            KeyInfo info = factory.getKeySpec(key, KeyInfo.class);
            boolean hw = isInsideSecureHardware(info);
            String level = securityLevel(info);
            String label = hw ? "Hardware-backed" : "Software-backed (not in secure hardware)";
            return label + (level != null ? " · " + level : "")
                    + "\nAt-rest key: AES-256-GCM · alias " + ALIAS
                    + "\nVault: PIN-bound PBKDF2 " + VaultCrypto.ITERATIONS
                    + " + AES-256-GCM envelope (v" + VAULT_VERSION + ")";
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
        TxAuthorizer.deleteKey();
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

    /** Clears a failed PIN counter without changing the wallet PIN. */
    public static void resetAttempts(SharedPreferences prefs) {
        prefs.edit().putInt(PREF_FAIL_COUNT, 0).putLong(PREF_LOCK_UNTIL, 0L).apply();
    }

    /**
     * Verifies the PIN without decrypting the seed. Used as the fallback
     * confirmation dialog when biometric Keystore authorization is unavailable.
     */
    public static synchronized boolean verifyPin(SharedPreferences prefs, String pin) {
        if (lockUntil(prefs) > System.currentTimeMillis()) {
            return false;
        }
        String wrapped = prefs.getString(PREF_PIN_WRAP, null);
        boolean ok;
        if (wrapped != null) {
            try {
                ok = VaultCrypto.verify(pin == null ? "" : pin,
                        VaultCrypto.Envelope.parse(wrapped));
            } catch (Exception e) {
                return false;
            }
        } else {
            ok = legacyPinMatches(prefs, pin == null ? "" : pin);
        }
        if (ok) {
            resetAttempts(prefs);
        } else {
            fail(prefs);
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

    private static BadPinException badPin(SharedPreferences prefs) {
        return new BadPinException(remainingAttempts(prefs), lockUntil(prefs));
    }

    private static void fail(SharedPreferences prefs) {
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

    private static boolean legacyPinMatches(SharedPreferences prefs, String pin) {
        String saltB64 = prefs.getString(PREF_PIN_SALT, null);
        String hashB64 = prefs.getString(PREF_PIN_HASH, null);
        if (saltB64 == null || hashB64 == null) {
            return false;
        }
        byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
        byte[] expected = Base64.decode(hashB64, Base64.NO_WRAP);
        byte[] actual = legacyDerive(pin == null ? "" : pin, salt);
        boolean ok = MessageDigest.isEqual(expected, actual);
        Arrays.fill(actual, (byte) 0);
        return ok;
    }

    private static byte[] legacyDerive(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt,
                    LEGACY_PBKDF2_ITERATIONS, 256);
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
