package com.ibot.wallet.data;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/** Minimal HTTP client for the IBOT ledger API. No third-party libraries. */
public final class ApiClient {
    public static final class ApiException extends Exception {
        public final String code;
        public final int httpStatus;

        public ApiException(String code, String message, int httpStatus) {
            super(message);
            this.code = code;
            this.httpStatus = httpStatus;
        }
    }

    private final Supplier<String> baseUrl;

    public ApiClient(Supplier<String> baseUrl) {
        this.baseUrl = baseUrl;
    }

    private String base() {
        String url = baseUrl.get();
        while (url != null && url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url == null ? "" : url;
    }

    public JSONObject health() throws ApiException {
        return request("GET", "/health", null);
    }

    public JSONObject network() throws ApiException {
        return request("GET", "/v1/network", null);
    }

    public JSONObject registerWallet(String publicKeyB64u, String signatureB64u, String label)
            throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("public_key", publicKeyB64u);
            body.put("signature", signatureB64u);
            if (label != null && !label.isEmpty()) {
                body.put("label", label);
            }
            return request("POST", "/v1/wallets", body);
        } catch (JSONException e) {
            throw new ApiException("CLIENT_ERROR", e.getMessage(), 0);
        }
    }

    public JSONObject getWallet(String walletId) throws ApiException {
        return request("GET", "/v1/wallets/" + enc(walletId), null);
    }

    public JSONArray getWalletTransactions(String walletId, int limit, Long beforeSeq)
            throws ApiException {
        String path = "/v1/wallets/" + enc(walletId) + "/transactions?limit=" + limit;
        if (beforeSeq != null) {
            path += "&before_seq=" + beforeSeq;
        }
        try {
            return request("GET", path, null).getJSONArray("transactions");
        } catch (JSONException e) {
            throw new ApiException("BAD_RESPONSE", "Ledger returned an unexpected response", 0);
        }
    }

    public JSONObject submitTransfer(String envelopeJson) throws ApiException {
        try {
            return request("POST", "/v1/transactions", new JSONObject(envelopeJson));
        } catch (JSONException e) {
            throw new ApiException("CLIENT_ERROR", e.getMessage(), 0);
        }
    }

    public JSONObject sandboxIssue(String to, String amountIbt, String issuanceId)
            throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("to", to);
            body.put("amount_ibt", amountIbt);
            if (issuanceId != null) {
                body.put("issuance_id", issuanceId);
            }
            return request("POST", "/v1/sandbox/issue", body);
        } catch (JSONException e) {
            throw new ApiException("CLIENT_ERROR", e.getMessage(), 0);
        }
    }

    public JSONObject verifyLedger() throws ApiException {
        return request("GET", "/v1/ledger/verify", null);
    }

    private static String enc(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }

    private JSONObject request(String method, String path, JSONObject body) throws ApiException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(base() + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setUseCaches(false);
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(payload);
                }
            }
            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(stream);
            if (status >= 200 && status < 300) {
                try {
                    return new JSONObject(text);
                } catch (JSONException e) {
                    throw new ApiException("BAD_RESPONSE", "Server returned non-JSON data", status);
                }
            }
            String code = "HTTP_" + status;
            String message = "Request failed (HTTP " + status + ")";
            try {
                JSONObject err = new JSONObject(text).optJSONObject("error");
                if (err != null) {
                    code = err.optString("code", code);
                    message = err.optString("message", message);
                }
            } catch (Exception ignored) {
                if (text != null && !text.trim().isEmpty() && text.length() < 200) {
                    message = text.trim();
                }
            }
            throw new ApiException(code, message, status);
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw new ApiException("NETWORK",
                    "Cannot reach ledger at " + base() + " (" + msg + ")", 0);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    /** Encodes bytes for the sandbox issuance id helper (kept for clarity). */
    public static String base64(byte[] data) {
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }
}
