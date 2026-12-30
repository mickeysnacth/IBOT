package com.ibot.wallet.core;

import java.util.Locale;

/** Desktop-JVM self test used to cross-check the Android core against Python. */
public final class SelfTest {
    public static void main(String[] args) {
        byte[] seedA = IbotCrypto.unhex("0101010101010101010101010101010101010101010101010101010101010101");
        byte[] seedB = IbotCrypto.unhex("0202020202020202020202020202020202020202020202020202020202020202");
        byte[] pubA = IbotCrypto.publicKeyFromSeed(seedA);
        byte[] pubB = IbotCrypto.publicKeyFromSeed(seedB);
        String addrA = IbotCrypto.addressFromPublicKey(pubA);
        String addrB = IbotCrypto.addressFromPublicKey(pubB);
        String createdAt = "2026-12-30T12:00:00.000Z";
        IbotProtocol.SignedTransfer tx = IbotProtocol.buildTransfer(seedA, addrA, addrB, 125_500_000_00L, 0L, createdAt);
        String regSig = IbotProtocol.registrationSignature(seedA, addrA, IbotCrypto.b64uEncode(pubA));
        System.out.println(String.format(Locale.US,
                "{\"address_a\":\"%s\",\"pub_a\":\"%s\",\"address_b\":\"%s\",\"reg_sig\":\"%s\","
                        + "\"tx_canonical\":\"%s\",\"tx_id\":\"%s\",\"tx_sig\":\"%s\",\"envelope\":%s}",
                addrA, IbotCrypto.b64uEncode(pubA), addrB, regSig,
                tx.txCanonical.replace("\"", "\\\""), tx.txId, tx.signature, tx.toEnvelopeJson()));
    }
}
