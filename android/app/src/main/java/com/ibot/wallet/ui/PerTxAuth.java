package com.ibot.wallet.ui;

import android.annotation.TargetApi;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotProtocol;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.TxAuthorizer;
import com.ibot.wallet.data.Vault;

import java.nio.charset.StandardCharsets;

/**
 * Per-transaction user authorization for Phase 3.
 *
 * Preferred path (Android 11+, strong biometric enrolled, secure lock screen):
 * Android Keystore EC key with 0-second auth validity -> BiometricPrompt with
 * CryptoObject -> Keystore signature over the exact tx_id + canonical payload.
 * Fallback: explicit app PIN confirmation when biometric Keystore auth is not
 * available on this device. A transfer is never submitted without one of these.
 */
public final class PerTxAuth {
    private PerTxAuth() {
    }

    public interface Callback {
        void onAuthorized();

        void onDenied(String message);
    }

    public static void request(MainActivity a, IbotProtocol.TransferDraft draft, Callback cb) {
        if (TxAuthorizer.biometricReady(a)) {
            try {
                TxAuthorizer.Session session = TxAuthorizer.prepare();
                requestBiometric(a, session, draft, cb);
                return;
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                fallbackPin(a, draft, cb, "Biometric authorization could not start (" + msg
                        + "), so confirm with your wallet PIN.");
                return;
            }
        }
        fallbackPin(a, draft, cb, null);
    }

    @TargetApi(30)
    private static void requestBiometric(MainActivity a, TxAuthorizer.Session session,
                                         IbotProtocol.TransferDraft draft, Callback cb) {
        final byte[] challenge = (TxAuthorizer.AUTH_DOMAIN + draft.txId + "\n" + draft.canonical)
                .getBytes(StandardCharsets.UTF_8);
        final java.util.concurrent.atomic.AtomicBoolean finished =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        BiometricPrompt prompt;
        try {
            prompt = new BiometricPrompt.Builder(a)
                    .setTitle("Authorize transfer")
                    .setSubtitle(IbotUnits.formatIbt(draft.amountUnits) + " to "
                            + Ui.shortAddr(draft.to))
                    .setDescription("Confirm this exact transfer with your biometric. "
                            + "The Keystore key requires authentication for every transaction.")
                    .setNegativeButton("Cancel", a.getMainExecutor(), (dialog, which) -> {
                        if (finished.compareAndSet(false, true)) {
                            cb.onDenied("Transfer cancelled. Nothing was sent.");
                        }
                    })
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build();
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            fallbackPin(a, draft, cb, "Biometric prompt unavailable (" + msg
                    + "). Confirm with your wallet PIN.");
            return;
        }
        prompt.authenticate(new BiometricPrompt.CryptoObject(session.signature()),
                null, a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (!finished.compareAndSet(false, true)) {
                            return;
                        }
                        try {
                            session.signAndVerify(challenge);
                        } catch (Exception e) {
                            String msg = e.getMessage() == null
                                    ? e.getClass().getSimpleName() : e.getMessage();
                            cb.onDenied("Biometric authorization could not sign this transfer: " + msg);
                            return;
                        }
                        if (a.session == null) {
                            cb.onDenied("Wallet locked before signing. Nothing was sent.");
                            return;
                        }
                        cb.onAuthorized();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        if (!finished.compareAndSet(false, true)) {
                            return;
                        }
                        if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS
                                || errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                                || errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT
                                || errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL
                                || errorCode == BiometricPrompt.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED) {
                            fallbackPin(a, draft, cb, "Biometrics unavailable ("
                                    + (errString == null ? "error " + errorCode : errString.toString())
                                    + "). Confirm with your wallet PIN.");
                        } else {
                            String msg = errString == null ? "Authentication error " + errorCode
                                    : errString.toString();
                            cb.onDenied(msg + ". Nothing was sent.");
                        }
                    }

                    @Override
                    public void onAuthenticationFailed() {
                    }
                });
    }

    private static void fallbackPin(MainActivity a, IbotProtocol.TransferDraft draft,
                                    Callback cb, String reason) {
        LinearLayout body = Ui.col(a);
        if (reason != null && !reason.isEmpty()) {
            body.addView(Ui.infoBox(a, "BIOMETRIC UNAVAILABLE", reason, Ui.AMBER, Ui.AMBER_BG));
            body.addView(Ui.spacer(a, 12));
        }
        body.addView(Ui.text(a, "Enter your 6-digit wallet PIN to authorize this exact transfer. "
                + "Biometric Keystore authorization is unavailable or was declined, so this "
                + "fallback is an app-level PIN confirmation.", 12.5f, Ui.MUTED));
        body.addView(Ui.spacer(a, 10));
        body.addView(Ui.keyValue(a, "Amount", IbotUnits.formatIbt(draft.amountUnits)));
        body.addView(Ui.keyValue(a, "To", draft.to));
        body.addView(Ui.keyValue(a, "Tx ID", draft.txId));
        body.addView(Ui.spacer(a, 12));
        final EditText pin = Ui.input(a, "6-digit PIN",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        pin.setGravity(Gravity.CENTER);
        pin.setTextSize(20);
        pin.setLetterSpacing(0.3f);
        body.addView(pin);
        final java.util.concurrent.atomic.AtomicBoolean finished =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        android.app.AlertDialog dialog = Ui.customDialog(a, "Authorize with PIN", body, "Cancel",
                "Authorize", false, () -> {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            String entered = pin.getText().toString();
            if (!Vault.isPinFormatValid(entered)) {
                cb.onDenied("Enter all 6 PIN digits to authorize. Nothing was sent.");
                return;
            }
            if (Vault.lockUntil(a.app.prefs) > System.currentTimeMillis()) {
                cb.onDenied("PIN entry is temporarily locked. Nothing was sent.");
                return;
            }
            a.app.io.execute(() -> {
                boolean ok = Vault.verifyPin(a.app.prefs, entered);
                long until = Vault.lockUntil(a.app.prefs);
                int remaining = Vault.remainingAttempts(a.app.prefs);
                a.app.main.post(() -> {
                    if (a.session == null) {
                        cb.onDenied("Wallet locked before signing. Nothing was sent.");
                    } else if (ok) {
                        cb.onAuthorized();
                    } else if (until > System.currentTimeMillis()) {
                        cb.onDenied("Too many incorrect PIN attempts. Try again later. Nothing was sent.");
                    } else {
                        cb.onDenied("Incorrect PIN. " + remaining + " attempt"
                                + (remaining == 1 ? "" : "s") + " left. Nothing was sent.");
                    }
                });
            });
        }, () -> {
            if (finished.compareAndSet(false, true)) {
                cb.onDenied("Authorization cancelled. Nothing was sent.");
            }
        });
        dialog.setOnCancelListener(d -> {
            if (finished.compareAndSet(false, true)) {
                cb.onDenied("Authorization cancelled. Nothing was sent.");
            }
        });
    }

    /** Short status for Security and review screens. */
    public static String methodLabel(MainActivity a) {
        return TxAuthorizer.biometricReady(a)
                ? "Biometric (Keystore-bound per-use key)"
                : "Wallet PIN confirmation (biometric Keystore auth unavailable)";
    }
}
