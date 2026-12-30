package com.ibot.wallet.core;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * IBOT protocol v1 signing/ID derivation for the Android wallet.
 * Must produce byte-identical canonical JSON and signatures to
 * backend/ibot/protocol.py (see tools/verify_parity.py).
 */
public final class IbotProtocol {

    public static final String REGISTER_DOMAIN = "IBOT-WALLET-REGISTER-V1\n";
    public static final String TX_DOMAIN = "IBOT-TX-V1\n";
    public static final String TXID_DOMAIN = "IBOT-TXID-V1\n";
    public static final int PROTOCOL_VERSION = 1;

    private IbotProtocol() {
    }

    public static String nowIso() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    public static String registrationMessage(String walletId, String publicKeyB64u) {
        return REGISTER_DOMAIN + walletId + "\n" + publicKeyB64u;
    }

    public static String registrationSignature(byte[] seed, String walletId, String publicKeyB64u) {
        return IbotCrypto.signB64u(seed, utf8(registrationMessage(walletId, publicKeyB64u)));
    }

    public static String transferCanonical(
            String from, String to, long amountUnits, long feeUnits, long nonce, String createdAt) {
        return "{\"amount_units\":" + amountUnits
                + ",\"created_at\":" + jsonString(createdAt)
                + ",\"fee_units\":" + feeUnits
                + ",\"from\":" + jsonString(from)
                + ",\"nonce\":" + nonce
                + ",\"to\":" + jsonString(to)
                + ",\"type\":\"transfer\",\"v\":" + PROTOCOL_VERSION + "}";
    }

    public static String computeTransferId(String canonicalTx) {
        return "tx_" + IbotCrypto.sha256Hex(utf8(TXID_DOMAIN + canonicalTx));
    }

    /** A validated, unsigned transfer ready for per-transaction user authorization. */
    public static final class TransferDraft {
        public final String canonical;
        public final String txId;
        public final String createdAt;
        public final String from;
        public final String to;
        public final long amountUnits;
        public final long nonce;

        TransferDraft(String canonical, String txId, String createdAt, String from, String to,
                      long amountUnits, long nonce) {
            this.canonical = canonical;
            this.txId = txId;
            this.createdAt = createdAt;
            this.from = from;
            this.to = to;
            this.amountUnits = amountUnits;
            this.nonce = nonce;
        }
    }

    public static TransferDraft draftTransfer(
            String from, String to, long amountUnits, long nonce, String createdAt) {
        if (!IbotCrypto.isValidAddress(from)) {
            throw new IllegalArgumentException("Invalid sender wallet address");
        }
        if (!IbotCrypto.isValidAddress(to)) {
            throw new IllegalArgumentException("Invalid recipient wallet address");
        }
        if (from.equals(to)) {
            throw new IllegalArgumentException("Sender and recipient must be different wallets");
        }
        if (amountUnits <= 0 || amountUnits > IbotUnits.MAX_SUPPLY_UNITS) {
            throw new IllegalArgumentException("Amount must be positive and within the IBT supply cap");
        }
        if (nonce < 0) {
            throw new IllegalArgumentException("Invalid wallet nonce");
        }
        String canonical = transferCanonical(from, to, amountUnits, 0L, nonce, createdAt);
        String txId = computeTransferId(canonical);
        return new TransferDraft(canonical, txId, createdAt, from, to, amountUnits, nonce);
    }

    public static SignedTransfer signTransfer(byte[] seed, TransferDraft draft) {
        String signature = IbotCrypto.signB64u(seed, utf8(TX_DOMAIN + draft.canonical));
        return new SignedTransfer(draft.canonical, draft.txId, signature, draft.createdAt,
                draft.amountUnits, draft.nonce);
    }

    public static SignedTransfer buildTransfer(
            byte[] seed, String from, String to, long amountUnits, long nonce, String createdAt) {
        return signTransfer(seed, draftTransfer(from, to, amountUnits, nonce, createdAt));
    }

    public static final class SignedTransfer {
        public final String txCanonical;
        public final String txId;
        public final String signature;
        public final String createdAt;
        public final long amountUnits;
        public final long nonce;

        SignedTransfer(String txCanonical, String txId, String signature, String createdAt,
                       long amountUnits, long nonce) {
            this.txCanonical = txCanonical;
            this.txId = txId;
            this.signature = signature;
            this.createdAt = createdAt;
            this.amountUnits = amountUnits;
            this.nonce = nonce;
        }

        public String toEnvelopeJson() {
            return "{\"signature\":" + jsonString(signature)
                    + ",\"tx\":" + txCanonical
                    + ",\"tx_id\":" + jsonString(txId) + "}";
        }
    }

    public static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    public static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
