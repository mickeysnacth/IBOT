package com.ibot.wallet.data;

/** In-memory unlocked wallet session. The seed is wiped on lock. */
public final class WalletSession {
    public final byte[] seed;
    public final String walletId;
    public final String publicKeyB64u;
    public final String profileJson;
    public final String createdAt;

    public WalletSession(byte[] seed, String walletId, String publicKeyB64u,
                         String profileJson, String createdAt) {
        this.seed = seed;
        this.walletId = walletId;
        this.publicKeyB64u = publicKeyB64u;
        this.profileJson = profileJson;
        this.createdAt = createdAt;
    }

    public String toJson() {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("seed", com.ibot.wallet.core.IbotCrypto.b64uEncode(seed));
            o.put("wallet_id", walletId);
            o.put("public_key", publicKeyB64u);
            o.put("profile", new org.json.JSONObject(profileJson));
            o.put("created_at", createdAt);
            return o.toString();
        } catch (org.json.JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static WalletSession fromJson(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            byte[] seed = com.ibot.wallet.core.IbotCrypto.b64uDecode(o.getString("seed"));
            if (seed.length != 32) {
                throw new IllegalArgumentException("stored seed has invalid length");
            }
            String walletId = o.getString("wallet_id");
            String pub = o.getString("public_key");
            String profile = o.getJSONObject("profile").toString();
            String createdAt = o.optString("created_at", "");
            String derivedId = com.ibot.wallet.core.IbotCrypto.addressFromPublicKey(
                    com.ibot.wallet.core.IbotCrypto.publicKeyFromSeed(seed));
            if (!derivedId.equals(walletId)) {
                throw new IllegalArgumentException("stored wallet identity does not match its seed");
            }
            return new WalletSession(seed, walletId, pub, profile, createdAt);
        } catch (org.json.JSONException | IllegalArgumentException e) {
            throw new IllegalStateException("Stored wallet data is invalid: " + e.getMessage());
        }
    }
}
