package com.ibot.wallet.data;

import org.json.JSONObject;

import java.util.Locale;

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

    /** Suggested login identifier for this wallet: email, then phone, then name, then wallet ID. */
    public String suggestedLoginId() {
        try {
            JSONObject p = new JSONObject(profileJson);
            String email = p.optString("email", "").trim();
            if (!email.isEmpty()) return email;
            String phone = p.optString("phone", "").trim();
            if (!phone.isEmpty()) return phone;
            String name = p.optString("display_name", "").trim();
            if (!name.isEmpty()) return name;
        } catch (Exception ignored) {
        }
        return walletId;
    }

    /** True if the typed identifier matches this wallet's email, phone, display name or wallet ID. */
    public boolean identifierMatches(String entered) {
        String e = norm(entered);
        if (e.isEmpty()) {
            return false;
        }
        if (e.equals(walletId.toLowerCase(Locale.US))) {
            return true;
        }
        try {
            JSONObject p = new JSONObject(profileJson);
            if (e.equals(norm(p.optString("email", "")))) return true;
            if (e.equals(norm(p.optString("display_name", "")))) return true;
            String typedPhone = phoneDigits(entered);
            String savedPhone = phoneDigits(p.optString("phone", ""));
            if (!typedPhone.isEmpty() && typedPhone.equals(savedPhone)) return true;
        } catch (Exception ignored) {
        }
        return false;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.US);
    }

    private static String phoneDigits(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= '0' && ch <= '9') || ch == '+') b.append(ch);
        }
        return b.toString();
    }
}
