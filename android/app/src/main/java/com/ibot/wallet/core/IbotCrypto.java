package com.ibot.wallet.core;

import org.bouncycastle.crypto.digests.Blake2bDigest;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Pure-Java IBOT cryptography: Ed25519 (BouncyCastle), canonical base64url,
 * blake2b-160 wallet addresses with checksums and RFC 4648 base32.
 * Mirrors backend/ibot/crypto.py byte for byte. No Android dependencies, so it
 * can be cross-tested on the JVM against the Python implementation.
 */
public final class IbotCrypto {

    public static final String ADDRESS_PREFIX = "ibt1";
    private static final int ADDRESS_VERSION = 0x1B;
    private static final int ADDRESS_HASH_BYTES = 20;
    private static final int ADDRESS_CHECKSUM_BYTES = 4;
    private static final int ADDRESS_PAYLOAD_BYTES = 1 + ADDRESS_HASH_BYTES + ADDRESS_CHECKSUM_BYTES;
    private static final int ADDRESS_BODY_CHARS = 40;
    private static final char[] BASE32 = "abcdefghijklmnopqrstuvwxyz234567".toCharArray();
    private static final byte[] ADDRESS_DOMAIN = "IBOT-ADDR-V1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private IbotCrypto() {
    }

    public static byte[] randomBytes(int length) {
        byte[] out = new byte[length];
        RANDOM.nextBytes(out);
        return out;
    }

    public static byte[] generateSeed() {
        return randomBytes(32);
    }

    public static String b64uEncode(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    public static byte[] b64uDecode(String text) {
        if (text == null) {
            throw new IllegalArgumentException("missing base64url value");
        }
        try {
            byte[] data = Base64.getUrlDecoder().decode(text);
            if (!b64uEncode(data).equals(text)) {
                throw new IllegalArgumentException("non-canonical base64url value");
            }
            return data;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid base64url value");
        }
    }

    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256Hex(byte[] data) {
        return hex(sha256(data));
    }

    public static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static byte[] unhex(String text) {
        if (text.length() % 2 != 0) {
            throw new IllegalArgumentException("invalid hex");
        }
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static byte[] publicKeyFromSeed(byte[] seed) {
        if (seed == null || seed.length != 32) {
            throw new IllegalArgumentException("Ed25519 seed must be 32 bytes");
        }
        return new Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().getEncoded();
    }

    public static String signB64u(byte[] seed, byte[] message) {
        Ed25519Signer signer = new Ed25519Signer();
        signer.init(true, new Ed25519PrivateKeyParameters(seed, 0));
        signer.update(message, 0, message.length);
        return b64uEncode(signer.generateSignature());
    }

    public static boolean verifyB64u(byte[] publicKey, byte[] message, String signatureB64u) {
        try {
            if (publicKey == null || publicKey.length != 32) {
                return false;
            }
            byte[] signature = b64uDecode(signatureB64u);
            if (signature.length != 64) {
                return false;
            }
            Ed25519Signer verifier = new Ed25519Signer();
            verifier.init(false, new Ed25519PublicKeyParameters(publicKey, 0));
            verifier.update(message, 0, message.length);
            return verifier.verifySignature(signature);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static byte[] blake2b160(byte[] data) {
        Blake2bDigest digest = new Blake2bDigest(ADDRESS_HASH_BYTES * 8);
        digest.update(data, 0, data.length);
        byte[] out = new byte[ADDRESS_HASH_BYTES];
        digest.doFinal(out, 0);
        return out;
    }

    public static String base32Encode(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(BASE32[(buffer >> (bits - 5)) & 0x1F]);
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(BASE32[(buffer << (5 - bits)) & 0x1F]);
        }
        return sb.toString();
    }

    public static byte[] base32Decode(String text) {
        byte[] out = new byte[text.length() * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int index = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int value;
            if (c >= 'a' && c <= 'z') {
                value = c - 'a';
            } else if (c >= '2' && c <= '7') {
                value = c - '2' + 26;
            } else {
                throw new IllegalArgumentException("invalid base32 character");
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                out[index++] = (byte) ((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        if (index != out.length) {
            throw new IllegalArgumentException("invalid base32 length");
        }
        return out;
    }

    public static String addressFromPublicKey(byte[] publicKey) {
        if (publicKey == null || publicKey.length != 32) {
            throw new IllegalArgumentException("Ed25519 public key must be 32 bytes");
        }
        byte[] body = new byte[1 + ADDRESS_HASH_BYTES];
        body[0] = (byte) ADDRESS_VERSION;
        System.arraycopy(blake2b160(publicKey), 0, body, 1, ADDRESS_HASH_BYTES);
        byte[] digest = sha256(concat(ADDRESS_DOMAIN, body));
        byte[] payload = new byte[ADDRESS_PAYLOAD_BYTES];
        System.arraycopy(body, 0, payload, 0, body.length);
        System.arraycopy(digest, 0, payload, body.length, ADDRESS_CHECKSUM_BYTES);
        return ADDRESS_PREFIX + base32Encode(payload);
    }

    public static boolean isValidAddress(String walletId) {
        return addressHash(walletId) != null;
    }

    /** Returns the 20-byte public-key hash, or null if the address is invalid. */
    public static byte[] addressHash(String walletId) {
        if (walletId == null || !walletId.startsWith(ADDRESS_PREFIX)) {
            return null;
        }
        String bodyText = walletId.substring(ADDRESS_PREFIX.length());
        if (bodyText.length() != ADDRESS_BODY_CHARS) {
            return null;
        }
        byte[] raw;
        try {
            raw = base32Decode(bodyText);
        } catch (RuntimeException e) {
            return null;
        }
        if (raw.length != ADDRESS_PAYLOAD_BYTES) {
            return null;
        }
        int bodyLen = raw.length - ADDRESS_CHECKSUM_BYTES;
        byte[] body = Arrays.copyOfRange(raw, 0, bodyLen);
        byte[] checksum = Arrays.copyOfRange(raw, bodyLen, raw.length);
        byte[] expected = Arrays.copyOf(sha256(concat(ADDRESS_DOMAIN, body)), ADDRESS_CHECKSUM_BYTES);
        if (!MessageDigest.isEqual(checksum, expected)) {
            return null;
        }
        if ((body[0] & 0xFF) != ADDRESS_VERSION) {
            return null;
        }
        if (!ADDRESS_PREFIX.equals(ADDRESS_PREFIX) || !walletId.equals(ADDRESS_PREFIX + base32Encode(raw))) {
            return null;
        }
        return Arrays.copyOfRange(body, 1, body.length);
    }

    public static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    public static void wipe(byte[]... arrays) {
        for (byte[] a : arrays) {
            if (a != null) {
                Arrays.fill(a, (byte) 0);
            }
        }
    }
}
