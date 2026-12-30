package com.ibot.wallet.ui;

import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotCrypto;
import com.ibot.wallet.core.IbotProtocol;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.WalletSession;

import org.json.JSONObject;

public class SendScreen extends Screen {
    private EditText toInput;
    private EditText amountInput;
    private LinearLayout recipientBox;
    private TextView balanceLabel;
    private JSONObject verified;
    private String recipientError;
    private boolean sending;

    public SendScreen(MainActivity a) {
        super(a);
    }

    @Override
    public String title() {
        return "Send";
    }

    @Override
    public boolean showTopBar() {
        return false;
    }

    @Override
    public boolean showBottomNav() {
        return true;
    }

    @Override
    public int tab() {
        return MainActivity.TAB_SEND;
    }

    @Override
    public View build() {
        LinearLayout page = Ui.page(a);
        page.addView(Ui.bold(a, "Send IBT", 24, Ui.TEXT));
        page.addView(Ui.spacer(a, 4));
        balanceLabel = Ui.text(a, balanceLine(), 12.5f, Ui.MUTED);
        page.addView(balanceLabel);
        page.addView(Ui.spacer(a, 20));

        page.addView(Ui.label(a, "RECIPIENT WALLET ADDRESS"));
        page.addView(Ui.spacer(a, 6));
        toInput = Ui.addressInput(a, "ibt1…");
        toInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        page.addView(toInput);
        page.addView(Ui.spacer(a, 10));
        page.addView(Ui.button(a, "Verify recipient", false, v -> verifyRecipient()));
        page.addView(Ui.spacer(a, 12));

        recipientBox = Ui.col(a);
        page.addView(recipientBox);

        page.addView(Ui.spacer(a, 8));
        page.addView(Ui.label(a, "AMOUNT (IBT)"));
        page.addView(Ui.spacer(a, 6));
        LinearLayout amountRow = Ui.row(a);
        amountInput = Ui.input(a, "0.00000000",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amountInput.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        amountRow.addView(amountInput);
        amountRow.addView(Ui.hSpacer(a, 8));
        TextView max = Ui.smallButton(a, "MAX", false, v -> {
            if (a.balanceUnits == null) {
                Ui.toast(a, "Balance not loaded yet — sync first");
                return;
            }
            amountInput.setText(IbotUnits.formatIbt(a.balanceUnits, true));
            amountInput.setSelection(amountInput.getText().length());
        });
        amountRow.addView(max);
        page.addView(amountRow);
        page.addView(Ui.spacer(a, 6));
        page.addView(Ui.text(a, "Fee: 0 IBT · 8 decimals max · instant settlement on the IBOT ledger",
                11.5f, Ui.MUTED));
        page.addView(Ui.spacer(a, 22));

        page.addView(Ui.button(a, "Review transfer", true, v -> review()), full());
        page.addView(Ui.spacer(a, 16));
        page.addView(Ui.infoBox(a,
                "WHAT HAPPENS WHEN YOU SEND",
                "The recipient is checked against the ledger first. On confirmation your wallet "
                        + "fetches its latest nonce, signs the transfer locally with your Ed25519 key, "
                        + "and submits it. A receipt is shown only after the ledger returns a settled "
                        + "transaction record.",
                Ui.MUTED, Ui.PANEL));

        toInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String typed = s.toString().trim().toLowerCase(java.util.Locale.US);
                if (verified != null && !verified.optString("id").equals(typed)) {
                    verified = null;
                    recipientError = null;
                    renderRecipient();
                }
            }
        });
        return Ui.scroll(a, page);
    }

    private String balanceLine() {
        return a.balanceUnits == null ? "Available balance: — (sync pending)"
                : "Available balance: " + IbotUnits.formatIbt(a.balanceUnits) + " IBT";
    }

    private static LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private void verifyRecipient() {
        String to = toInput.getText().toString().trim().toLowerCase(java.util.Locale.US);
        recipientError = null;
        verified = null;
        if (!IbotCrypto.isValidAddress(to)) {
            recipientError = "That is not a valid IBOT wallet address. Addresses start with ibt1 and "
                    + "are 44 characters long with a built-in checksum.";
            renderRecipient();
            return;
        }
        if (a.session != null && to.equals(a.session.walletId)) {
            recipientError = "You cannot send IBT to your own wallet.";
            renderRecipient();
            return;
        }
        recipientBox.removeAllViews();
        LinearLayout loading = Ui.card(a, Ui.text(a, "Checking recipient on the ledger…", 13, Ui.MUTED));
        recipientBox.addView(loading);
        final String target = to;
        a.app.io.execute(() -> {
            JSONObject rec = null;
            String error = null;
            try {
                rec = a.app.api.getWallet(target);
            } catch (ApiClient.ApiException e) {
                if ("UNKNOWN_ACCOUNT".equals(e.code)) {
                    error = "This address is not registered on the ledger. Ask the recipient to open "
                            + "their IBOT wallet and sync first.";
                } else {
                    error = e.getMessage();
                }
            }
            final JSONObject fRec = rec;
            final String fErr = error;
            a.app.main.post(() -> {
                if (a.session == null) return;
                String current = toInput.getText().toString().trim().toLowerCase(java.util.Locale.US);
                if (!current.equals(target)) {
                    return;
                }
                verified = fRec;
                recipientError = fErr;
                renderRecipient();
            });
        });
    }

    private void renderRecipient() {
        recipientBox.removeAllViews();
        if (recipientError != null) {
            recipientBox.addView(Ui.infoBox(a, "RECIPIENT CHECK FAILED", recipientError,
                    Ui.RED, Ui.RED_BG));
            return;
        }
        if (verified == null) {
            return;
        }
        LinearLayout inner = Ui.col(a);
        LinearLayout top = Ui.row(a);
        String label = verified.optString("label", "");
        inner.addView(Ui.bold(a, label == null || label.isEmpty() ? "Registered wallet" : label,
                15, Ui.TEXT));
        top.addView(Ui.grow(a));
        boolean active = "active".equals(verified.optString("status", "active"));
        top.addView(Ui.chip(a, active ? "ACTIVE" : "FROZEN",
                active ? Ui.ACCENT : Ui.RED, active ? Ui.ACCENT_BG : Ui.RED_BG));
        inner.addView(top);
        inner.addView(Ui.spacer(a, 6));
        TextView addr = Ui.mono(a, verified.optString("id"), 12, Ui.MUTED);
        addr.setTextIsSelectable(true);
        inner.addView(addr);
        inner.addView(Ui.spacer(a, 8));
        inner.addView(Ui.text(a, "Ledger presence checked — this confirms the wallet exists and is "
                + "active, not who owns it. Identity verification is Phase 7.", 11.5f, Ui.MUTED));
        if (!active) {
            inner.addView(Ui.spacer(a, 8));
            inner.addView(Ui.infoBox(a, "RECIPIENT WALLET IS FROZEN",
                    "The ledger will reject transfers to this wallet.",
                    Ui.RED, Ui.RED_BG));
        }
        recipientBox.addView(Ui.card(a, inner));
    }

    private void review() {
        if (sending) {
            return;
        }
        if (verified == null) {
            Ui.toast(a, "Verify the recipient address first");
            return;
        }
        if (!"active".equals(verified.optString("status", "active"))) {
            Ui.dialog(a, "Recipient is frozen",
                    "This wallet is frozen on the ledger, so it cannot receive transfers.", "OK", null);
            return;
        }
        long units;
        try {
            units = IbotUnits.parseIbt(amountInput.getText().toString().trim());
        } catch (IllegalArgumentException e) {
            Ui.dialog(a, "Invalid amount", e.getMessage(), "OK", null);
            return;
        }
        if (units <= 0) {
            Ui.dialog(a, "Invalid amount", "Enter an amount greater than zero.", "OK", null);
            return;
        }
        if (a.balanceUnits != null && units > a.balanceUnits) {
            Ui.dialog(a, "Insufficient balance",
                    "You entered " + IbotUnits.formatIbt(units) + " IBT but the available balance is "
                            + IbotUnits.formatIbt(a.balanceUnits) + " IBT.", "OK", null);
            return;
        }
        final String to = verified.optString("id");
        final String toLabel = verified.optString("label", "");
        final long amount = units;

        LinearLayout body = Ui.col(a);
        body.addView(Ui.bold(a, IbotUnits.formatIbt(amount) + " IBT", 28, Ui.TEXT));
        body.addView(Ui.text(a, "You are about to send simulated IBT.", 12.5f, Ui.MUTED));
        body.addView(Ui.divider(a));
        body.addView(Ui.keyValue(a, "To",
                (toLabel.isEmpty() ? "Registered wallet" : toLabel) + "\n" + to));
        if (a.session != null) {
            body.addView(Ui.keyValue(a, "From", a.session.walletId));
        }
        body.addView(Ui.keyValue(a, "Amount", IbotUnits.formatIbt(amount) + " IBT"));
        body.addView(Ui.keyValue(a, "Fee", "0 IBT"));
        body.addView(Ui.keyValue(a, "Network", "IBOT ledger · sandbox · simulated IBT"));
        body.addView(Ui.keyValue(a, "Authorization", PerTxAuth.methodLabel(a)));
        body.addView(Ui.spacer(a, 6));
        body.addView(Ui.text(a, "After reviewing, you must authorize this exact transfer with a "
                + "fresh biometric or wallet PIN confirmation. Signing happens on this device and "
                + "the transfer is final once the ledger settles it.", 11.5f, Ui.AMBER));

        Ui.customDialog(a, "Review transfer", body, "Cancel", "Sign & send", false,
                () -> submit(to, amount));
    }

    private void submit(String to, long amountUnits) {
        if (sending || a.session == null) {
            return;
        }
        sending = true;
        final String myId = a.session.walletId;
        final android.app.AlertDialog preparing = Ui.progress(a, "Preparing transfer");
        a.app.io.execute(() -> {
            IbotProtocol.TransferDraft draft = null;
            String errorCode = null;
            String errorMessage = null;
            try {
                JSONObject wallet = a.app.api.getWallet(myId);
                long freshBalance = wallet.optLong("balance_units", 0);
                long nonce = wallet.optLong("next_nonce", 0);
                if (freshBalance < amountUnits) {
                    errorCode = "INSUFFICIENT_FUNDS";
                    errorMessage = "Your available balance is " + IbotUnits.formatIbt(freshBalance)
                            + " IBT, which is less than " + IbotUnits.formatIbt(amountUnits) + " IBT.";
                } else {
                    draft = IbotProtocol.draftTransfer(
                            myId, to, amountUnits, nonce, IbotProtocol.nowIso());
                }
            } catch (ApiClient.ApiException e) {
                errorCode = e.code;
                errorMessage = e.getMessage();
            } catch (Exception e) {
                errorCode = "LOCAL_ERROR";
                errorMessage = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final IbotProtocol.TransferDraft fDraft = draft;
            final String fCode = errorCode;
            final String fMsg = errorMessage;
            a.app.main.post(() -> {
                try {
                    preparing.dismiss();
                } catch (Exception ignored) {
                }
                if (fDraft == null) {
                    sending = false;
                    onFailed(fCode == null ? "LOCAL_ERROR" : fCode, fMsg);
                    return;
                }
                if (a.session == null) {
                    sending = false;
                    Ui.dialog(a, "Wallet locked",
                            "The wallet locked before authorization. Nothing was sent.", "OK", null);
                    return;
                }
                try {
                    PerTxAuth.request(a, fDraft, new PerTxAuth.Callback() {
                        @Override
                        public void onAuthorized() {
                            signAndSubmit(fDraft);
                        }

                        @Override
                        public void onDenied(String message) {
                            sending = false;
                            Ui.dialog(a, "Transfer not authorized",
                                    (message == null ? "Authorization was not completed." : message)
                                            + "\n\nNo transaction was submitted.", "OK", null);
                        }
                    });
                } catch (Exception e) {
                    sending = false;
                    Ui.dialog(a, "Transfer not authorized",
                            "Authorization could not start: " + e.getMessage()
                                    + "\n\nNo transaction was submitted.", "OK", null);
                }
            });
        });
    }

    private void signAndSubmit(IbotProtocol.TransferDraft draft) {
        if (a.session == null) {
            sending = false;
            Ui.dialog(a, "Wallet locked",
                    "The wallet locked before signing. Nothing was sent.", "OK", null);
            return;
        }
        final WalletSession ws = a.session;
        final android.app.AlertDialog progress = Ui.progress(a, "Signing & sending");
        a.app.io.execute(() -> {
            JSONObject record = null;
            String errorCode = null;
            String errorMessage = null;
            try {
                if (a.session != ws || a.session == null) {
                    throw new IllegalStateException("Wallet locked before signing");
                }
                IbotProtocol.SignedTransfer tx = IbotProtocol.signTransfer(ws.seed, draft);
                JSONObject resp = a.app.api.submitTransfer(tx.toEnvelopeJson());
                record = resp.getJSONObject("transaction");
            } catch (ApiClient.ApiException e) {
                errorCode = e.code;
                errorMessage = e.getMessage();
            } catch (Exception e) {
                errorCode = "LOCAL_ERROR";
                errorMessage = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final JSONObject fRecord = record;
            final String fCode = errorCode;
            final String fMsg = errorMessage;
            a.app.main.post(() -> {
                sending = false;
                try {
                    progress.dismiss();
                } catch (Exception ignored) {
                }
                if (fRecord != null) {
                    onSettled(fRecord, draft.to, draft.amountUnits);
                } else {
                    onFailed(fCode, fMsg);
                }
            });
        });
    }

    private void onSettled(JSONObject record, String to, long amountUnits) {
        a.cacheRecord(record);
        if (a.balanceUnits != null) {
            a.balanceUnits = Math.max(0, a.balanceUnits - amountUnits);
            a.lastBalanceAt = System.currentTimeMillis();
            a.app.prefs.edit()
                    .putString(com.ibot.wallet.App.KEY_LAST_BALANCE_UNITS, String.valueOf(a.balanceUnits))
                    .putLong(com.ibot.wallet.App.KEY_LAST_BALANCE_AT, a.lastBalanceAt)
                    .apply();
        }
        if (balanceLabel != null) {
            balanceLabel.setText(balanceLine());
        }
        toInput.setText("");
        amountInput.setText("");
        verified = null;
        recipientError = null;
        renderRecipient();

        String txId = record.optString("id");
        long seq = record.optLong("seq");
        String hash = record.optString("hash");
        String committed = record.optString("committed_at");

        LinearLayout body = Ui.col(a);
        LinearLayout checkRow = Ui.row(a);
        TextView check = Ui.bold(a, "✓", 20, Ui.ACCENT);
        check.setGravity(Gravity.CENTER);
        check.setBackground(Ui.round(Ui.ACCENT_BG, Ui.dp(a, 20), 0));
        checkRow.addView(check, new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)));
        checkRow.addView(Ui.hSpacer(a, 10));
        LinearLayout checkText = Ui.col(a);
        checkText.addView(Ui.bold(a, "Transfer settled", 17, Ui.TEXT));
        checkText.addView(Ui.chip(a, "SETTLED ON LEDGER", Ui.ACCENT, Ui.ACCENT_BG));
        checkRow.addView(checkText);
        body.addView(checkRow);
        body.addView(Ui.spacer(a, 16));
        body.addView(Ui.bold(a, "−" + IbotUnits.formatIbt(amountUnits) + " IBT", 26, Ui.TEXT));
        body.addView(Ui.divider(a));
        body.addView(Ui.keyValue(a, "To", to));
        body.addView(Ui.keyValue(a, "Fee", "0 IBT"));
        body.addView(Ui.keyValue(a, "Transaction ID", txId));
        body.addView(Ui.keyValue(a, "Ledger seq", String.valueOf(seq)));
        body.addView(Ui.keyValue(a, "Ledger hash", hash));
        body.addView(Ui.keyValue(a, "Settled at", Ui.fmtTime(committed)));
        body.addView(Ui.spacer(a, 8));
        body.addView(Ui.smallButton(a, "Copy transaction ID", false,
                v -> Ui.copy(a, "Transaction ID", txId)));
        body.addView(Ui.spacer(a, 8));
        body.addView(Ui.text(a, "Receipt evidence is the ledger transaction above. Simulated IBT "
                + "has no monetary value.", 11.5f, Ui.MUTED));

        Ui.customDialog(a, null, body, null, "Done", false, () -> {
            if (a.session != null) {
                a.syncWallet((ok, err) -> {
                    if (balanceLabel != null) {
                        balanceLabel.setText(balanceLine());
                    }
                });
            }
        });
    }

    private void onFailed(String code, String message) {
        String title = "Transfer not sent";
        String body;
        boolean refresh = false;
        if ("NONCE_MISMATCH".equals(code) || "CONCURRENT_MODIFICATION".equals(code)) {
            title = "Wallet state changed";
            body = "Another transaction updated your wallet before this transfer could settle. "
                    + "Nothing was sent. Your balance and nonce are being refreshed — please review "
                    + "the transfer and try again.";
            refresh = true;
        } else if ("INSUFFICIENT_FUNDS".equals(code)) {
            title = "Insufficient balance";
            body = message + "\n\nNothing was sent.";
            refresh = true;
        } else if ("NETWORK".equals(code)) {
            body = "The ledger could not be reached, so the transfer was NOT submitted. Nothing was "
                    + "sent. Check the server endpoint under More → Security and try again.\n\n"
                    + (message == null ? "" : message);
        } else if ("UNKNOWN_ACCOUNT".equals(code)) {
            body = "The ledger rejected the transfer because a wallet no longer exists or is not "
                    + "registered.\n\n" + (message == null ? "" : message);
        } else if ("ACCOUNT_FROZEN".equals(code)) {
            body = "A wallet involved in this transfer is frozen on the ledger.\n\n"
                    + (message == null ? "" : message);
        } else {
            body = (message == null ? "Unknown error" : message) + "\n\nNothing was sent.";
        }
        Ui.dialog(a, title, body + "\n\nError code: " + code, "OK", null);
        if (refresh && a.session != null) {
            a.syncWallet((ok, err) -> {
                if (balanceLabel != null) {
                    balanceLabel.setText(balanceLine());
                }
            });
        }
    }
}
