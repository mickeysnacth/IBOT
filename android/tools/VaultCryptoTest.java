package com.ibot.wallet.core;

/** Desktop-JVM tests for the Phase 3 PIN-bound vault envelope. */
public final class VaultCryptoTest {
    private static int checks = 0;

    public static void main(String[] args) throws Exception {
        String pin = "123456";
        String payload = "{\"seed\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\",\"wallet_id\":\"ibt1test\"}";

        VaultCrypto.Envelope env = VaultCrypto.encrypt(pin, payload);
        check(env.iterations == VaultCrypto.ITERATIONS, "iteration count");
        check(env.serialize().startsWith("v2$210000$"), "envelope version and prefix");
        check(payload.equals(VaultCrypto.decrypt(pin, env)), "round-trip decrypt");
        check(payload.equals(VaultCrypto.decrypt(pin, env.serialize())), "round-trip parse+decrypt");
        check(VaultCrypto.verify(pin, env), "verify accepts correct PIN");
        check(!VaultCrypto.verify("654321", env), "verify rejects wrong PIN");
        expectBadPin(pin, env, "654321");
        expectBadPin("", env, "000000");

        VaultCrypto.Envelope second = VaultCrypto.encrypt(pin, payload);
        check(!env.serialize().equals(second.serialize()), "fresh salt and IV per envelope");
        check(payload.equals(VaultCrypto.decrypt(pin, second)), "second envelope round-trip");

        check("".equals(VaultCrypto.decrypt("000000", VaultCrypto.encrypt("000000", ""))),
                "empty plaintext");
        String unicode = "seed-\u00e9-\u4e2d\u6587-\ud83d\udd10";
        check(unicode.equals(VaultCrypto.decrypt("987654",
                VaultCrypto.encrypt("987654", unicode))), "unicode plaintext");

        String[] parts = env.serialize().split("\\$", -1);
        // Tamper ciphertext: verifier still matches, GCM tag must reject.
        String badCt = flipBytes(parts[5]);
        String tamperedCt = parts[0] + "$" + parts[1] + "$" + parts[2] + "$" + parts[3]
                + "$" + parts[4] + "$" + badCt;
        expectEnvelopeError(pin, tamperedCt, "tampered ciphertext");
        // Tamper verifier: constant-time check must reject as wrong PIN.
        String badVerifier = parts[0] + "$" + parts[1] + "$" + parts[2] + "$" + flipBytes(parts[3])
                + "$" + parts[4] + "$" + parts[5];
        boolean verifierAccepted;
        try {
            verifierAccepted = VaultCrypto.verify(pin, VaultCrypto.Envelope.parse(badVerifier));
        } catch (VaultCrypto.EnvelopeException e) {
            verifierAccepted = false;
        }
        check(!verifierAccepted, "tampered verifier rejected");
        try {
            VaultCrypto.decrypt(pin, badVerifier);
            throw new AssertionError("tampered verifier decrypted");
        } catch (VaultCrypto.BadPinException expected) {
            checks++;
        }
        // Tamper salt: derived key and verifier change.
        String badSalt = parts[0] + "$" + parts[1] + "$" + flipBytes(parts[2])
                + "$" + parts[3] + "$" + parts[4] + "$" + parts[5];
        boolean saltAccepted;
        try {
            saltAccepted = VaultCrypto.verify(pin, VaultCrypto.Envelope.parse(badSalt));
        } catch (VaultCrypto.EnvelopeException e) {
            saltAccepted = false;
        }
        check(!saltAccepted, "tampered salt rejected");
        // Tamper IV: GCM must reject.
        String badIv = parts[0] + "$" + parts[1] + "$" + parts[2] + "$" + parts[3]
                + "$" + flipBytes(parts[4]) + "$" + parts[5];
        expectEnvelopeError(pin, badIv, "tampered IV");
        // Unsupported version and out-of-range iterations must fail parsing.
        expectParseError("v1$210000$" + parts[2] + "$" + parts[3] + "$" + parts[4] + "$" + parts[5],
                "unsupported envelope version");
        expectParseError("v2$1000$" + parts[2] + "$" + parts[3] + "$" + parts[4] + "$" + parts[5],
                "too few iterations rejected");
        expectParseError("v2$9999999$" + parts[2] + "$" + parts[3] + "$" + parts[4] + "$" + parts[5],
                "too many iterations rejected");
        expectParseError("v2$210000$not-base64!$" + parts[3] + "$" + parts[4] + "$" + parts[5],
                "invalid base64 rejected");

        System.out.println("{\"ok\":true,\"checks\":" + checks + "}");
    }

    private static String flipBytes(String b64) {
        byte[] raw = IbotCrypto.b64uDecode(b64);
        raw[0] ^= 0x01;
        return IbotCrypto.b64uEncode(raw);
    }

    private static void expectBadPin(String pin, VaultCrypto.Envelope env, String wrong)
            throws Exception {
        try {
            VaultCrypto.decrypt(wrong, env);
            throw new AssertionError("wrong PIN decrypted");
        } catch (VaultCrypto.BadPinException expected) {
            checks++;
        }
    }

    private static void expectEnvelopeError(String pin, String serialized, String label)
            throws Exception {
        try {
            VaultCrypto.decrypt(pin, serialized);
            throw new AssertionError(label + " decrypted");
        } catch (VaultCrypto.EnvelopeException expected) {
            checks++;
        }
    }

    private static void expectParseError(String serialized, String label) {
        try {
            VaultCrypto.Envelope.parse(serialized);
            throw new AssertionError(label + " parsed");
        } catch (VaultCrypto.EnvelopeException expected) {
            checks++;
        }
    }

    private static void check(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError("FAILED: " + label);
        }
        checks++;
    }
}
