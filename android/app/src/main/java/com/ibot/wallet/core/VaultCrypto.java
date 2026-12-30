package com.ibot.wallet.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Phase 3 PIN-bound vault envelope (pure Java, no Android dependencies).
 *
 * A random 16-byte salt is expanded with PBKDF2-HMAC-SHA256 (210,000 iterations)
 * into 64 bytes: the first 32 bytes are an AES-256-GCM key and the last 32 bytes
 * are a PIN verifier. The envelope stores the salt, verifier, IV and ciphertext
 * (which includes the GCM tag), never the PIN or the derived key.
 *
 * Format: v2$iterations$salt$verifier$iv$ciphertext (base64url, no padding).
 * A wrong PIN fails the constant-time verifier check before decryption; a
 * tampered salt, verifier, IV or ciphertext fails verification or the GCM tag.
 */
public final class VaultCrypto {
    public static final String VERSION = "v2";
    public static final int ITERATIONS = 210_000;
    public static final int MIN_ITERATIONS = 100_000;
    public static final int MAX_ITERATIONS = 1_000_000;
    public static final String AAD = "IBOT-VAULT-PIN-V2";

    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int KEY_BYTES = 32;
    private static final int VERIFIER_BYTES = 32;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultCrypto() {
    }

    public static final class BadPinException extends Exception {
        public BadPinException() {
            super("PIN verification failed");
        }
    }

    public static final class EnvelopeException extends Exception {
        public EnvelopeException(String message) {
            super(message);
        }
    }

    public static final class Envelope {
        public final int iterations;
        public final byte[] salt;
        public final byte[] verifier;
        public final byte[] iv;
        public final byte[] ciphertext;

        public Envelope(int iterations, byte[] salt, byte[] verifier, byte[] iv, byte[] ciphertext) {
            this.iterations = iterations;
            this.salt = salt;
            this.verifier = verifier;
            this.iv = iv;
            this.ciphertext = ciphertext;
        }

        public String serialize() {
            return VERSION + "$" + iterations
                    + "$" + IbotCrypto.b64uEncode(salt)
                    + "$" + IbotCrypto.b64uEncode(verifier)
                    + "$" + IbotCrypto.b64uEncode(iv)
                    + "$" + IbotCrypto.b64uEncode(ciphertext);
        }

        public static Envelope parse(String text) throws EnvelopeException {
            if (text == null) {
                throw new EnvelopeException("PIN envelope is missing");
            }
            String[] parts = text.split("\\$", -1);
            if (parts.length != 6 || !VERSION.equals(parts[0])) {
                throw new EnvelopeException("Unsupported PIN envelope format");
            }
            final int iterations;
            try {
                iterations = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                throw new EnvelopeException("Invalid PIN envelope iteration count");
            }
            if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) {
                throw new EnvelopeException("PIN envelope iteration count is out of range");
            }
            try {
                byte[] salt = IbotCrypto.b64uDecode(parts[2]);
                byte[] verifier = IbotCrypto.b64uDecode(parts[3]);
                byte[] iv = IbotCrypto.b64uDecode(parts[4]);
                byte[] ciphertext = IbotCrypto.b64uDecode(parts[5]);
                if (salt.length != SALT_BYTES) {
                    throw new EnvelopeException("PIN envelope salt has invalid length");
                }
                if (verifier.length != VERIFIER_BYTES) {
                    throw new EnvelopeException("PIN envelope verifier has invalid length");
                }
                if (iv.length != IV_BYTES) {
                    throw new EnvelopeException("PIN envelope IV has invalid length");
                }
                if (ciphertext.length < TAG_BITS / 8) {
                    throw new EnvelopeException("PIN envelope ciphertext is truncated");
                }
                return new Envelope(iterations, salt, verifier, iv, ciphertext);
            } catch (IllegalArgumentException e) {
                throw new EnvelopeException("PIN envelope contains invalid base64url");
            }
        }
    }

    public static Envelope encrypt(String pin, String plaintext) throws EnvelopeException {
        if (pin == null) {
            throw new EnvelopeException("PIN is required");
        }
        if (plaintext == null) {
            throw new EnvelopeException("Vault payload is missing");
        }
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);
        byte[] derived = null;
        byte[] encKey = null;
        byte[] verifier = null;
        try {
            derived = derive(pin, salt, ITERATIONS);
            encKey = Arrays.copyOfRange(derived, 0, KEY_BYTES);
            verifier = Arrays.copyOfRange(derived, KEY_BYTES, KEY_BYTES + VERIFIER_BYTES);
            byte[] ciphertext = gcm(true, encKey, iv, plaintext.getBytes(StandardCharsets.UTF_8));
            return new Envelope(ITERATIONS, salt, verifier, iv, ciphertext);
        } catch (Exception e) {
            throw new EnvelopeException("Could not build PIN envelope");
        } finally {
            wipe(derived, encKey);
        }
    }

    public static boolean verify(String pin, Envelope envelope) throws EnvelopeException {
        if (pin == null) {
            return false;
        }
        byte[] derived = null;
        try {
            derived = derive(pin, envelope.salt, envelope.iterations);
            byte[] actual = Arrays.copyOfRange(derived, KEY_BYTES, KEY_BYTES + VERIFIER_BYTES);
            return MessageDigest.isEqual(envelope.verifier, actual);
        } catch (Exception e) {
            throw new EnvelopeException("Could not verify PIN envelope");
        } finally {
            wipe(derived);
        }
    }

    public static String decrypt(String pin, String serialized)
            throws BadPinException, EnvelopeException {
        return decrypt(pin, Envelope.parse(serialized));
    }

    public static String decrypt(String pin, Envelope envelope)
            throws BadPinException, EnvelopeException {
        if (pin == null) {
            throw new BadPinException();
        }
        byte[] derived = null;
        byte[] encKey = null;
        try {
            derived = derive(pin, envelope.salt, envelope.iterations);
            byte[] actual = Arrays.copyOfRange(derived, KEY_BYTES, KEY_BYTES + VERIFIER_BYTES);
            boolean ok = MessageDigest.isEqual(envelope.verifier, actual);
            wipe(actual);
            if (!ok) {
                throw new BadPinException();
            }
            encKey = Arrays.copyOfRange(derived, 0, KEY_BYTES);
            byte[] plain = gcm(false, encKey, envelope.iv, envelope.ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (BadPinException e) {
            throw e;
        } catch (Exception e) {
            throw new EnvelopeException("PIN envelope could not be decrypted");
        } finally {
            wipe(derived, encKey);
        }
    }

    private static byte[] derive(String pin, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, iterations,
                (KEY_BYTES + VERIFIER_BYTES) * 8);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] gcm(boolean encrypt, byte[] key, byte[] iv, byte[] input) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                keySpec, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(AAD.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(input);
    }

    private static void wipe(byte[]... arrays) {
        for (byte[] a : arrays) {
            if (a != null) {
                Arrays.fill(a, (byte) 0);
            }
        }
    }
}
