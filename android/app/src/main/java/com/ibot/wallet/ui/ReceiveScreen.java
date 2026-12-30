package com.ibot.wallet.ui;

import android.content.Intent;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.Vault;

import org.json.JSONObject;

public class ReceiveScreen extends Screen {
    private TextView balanceLabel;
    private EditText faucetAmount;
    private TextView faucetButton;
    private boolean issuing;
    private boolean syncing;

    public ReceiveScreen(MainActivity a) {
        super(a);
    }

    @Override
    public String title() {
        return "Receive";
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
        return MainActivity.TAB_RECEIVE;
    }

    @Override
    public View build() {
        LinearLayout page = Ui.page(a);
        page.addView(Ui.bold(a, "Receive IBT", 24, Ui.TEXT));
        page.addView(Ui.spacer(a, 4));
        balanceLabel = Ui.text(a, balanceLine(), 12.5f, Ui.MUTED);
        page.addView(balanceLabel);
        page.addView(Ui.spacer(a, 18));

        // Address card
        LinearLayout addrCard = Ui.col(a);
        addrCard.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 20), Ui.LINE));
        addrCard.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
        addrCard.addView(Ui.label(a, "YOUR WALLET ADDRESS"));
        addrCard.addView(Ui.spacer(a, 8));
        TextView address = Ui.mono(a, a.session == null ? "" : a.session.walletId, 14.5f, Ui.TEXT);
        address.setTextIsSelectable(true);
        address.setLineSpacing(Ui.dp(a, 5), 1f);
        addrCard.addView(address);
        addrCard.addView(Ui.spacer(a, 12));
        LinearLayout actions = Ui.row(a);
        actions.addView(Ui.smallButton(a, "Copy address", true, v -> {
            if (a.session != null) {
                Ui.copy(a, "Wallet address", a.session.walletId);
            }
        }));
        actions.addView(Ui.hSpacer(a, 8));
        actions.addView(Ui.smallButton(a, "Share", false, v -> shareAddress()));
        addrCard.addView(actions);
        page.addView(addrCard);
        page.addView(Ui.spacer(a, 12));

        page.addView(Ui.infoBox(a,
                "HOW RECEIVING WORKS",
                "Anyone with this address can send you simulated IBT from a registered wallet. "
                        + "The payment appears here once the ledger settles it. This address is a "
                        + "wallet identifier derived from your public key — it contains no personal "
                        + "information. Offline .IBT envelopes are Phase 4.",
                Ui.MUTED, Ui.PANEL));
        page.addView(Ui.spacer(a, 18));

        // Sandbox faucet
        LinearLayout faucet = Ui.col(a);
        faucet.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 20), Ui.LINE));
        faucet.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
        LinearLayout head = Ui.row(a);
        head.addView(Ui.bold(a, "Sandbox faucet", 16, Ui.TEXT));
        head.addView(Ui.grow(a));
        head.addView(Ui.chip(a, "SIMULATED", Ui.AMBER, Ui.AMBER_BG));
        faucet.addView(head);
        faucet.addView(Ui.spacer(a, 8));
        faucet.addView(Ui.text(a, "Development helper that issues simulated IBT to your wallet so "
                + "you can test transfers. It is disabled when the ledger runs in production mode. "
                + "Issued IBT has no monetary value.", 12.5f, Ui.MUTED));
        faucet.addView(Ui.spacer(a, 12));
        faucet.addView(Ui.label(a, "AMOUNT TO ISSUE (IBT)"));
        faucet.addView(Ui.spacer(a, 6));
        faucetAmount = Ui.input(a, "10", InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        faucetAmount.setText("10");
        faucet.addView(faucetAmount);
        faucet.addView(Ui.spacer(a, 12));
        faucetButton = Ui.button(a, "Issue simulated IBT", false, v -> issue());
        faucet.addView(faucetButton);
        page.addView(faucet);
        page.addView(Ui.spacer(a, 16));
        page.addView(Ui.text(a, "Simulated IBT · no monetary value · sandbox issuance is audited "
                + "on the ledger as a system transaction", 11.5f, Ui.MUTED));
        return Ui.scroll(a, page);
    }

    private String balanceLine() {
        return a.balanceUnits == null ? "Current balance: — (sync pending)"
                : "Current balance: " + IbotUnits.formatIbt(a.balanceUnits) + " IBT";
    }

    @Override
    public void onResume() {
        if (syncing) {
            return;
        }
        syncing = true;
        a.syncWallet((ok, err) -> {
            syncing = false;
            if (balanceLabel != null) {
                balanceLabel.setText(balanceLine());
            }
        });
    }

    private void shareAddress() {
        if (a.session == null) {
            return;
        }
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "My IBOT wallet address");
            send.putExtra(Intent.EXTRA_TEXT, "Send IBT to my IBOT wallet:\n" + a.session.walletId
                    + "\n\n(IBOT Phase 2: simulated IBT only, no monetary value)");
            a.startActivity(Intent.createChooser(send, "Share wallet address"));
        } catch (Exception e) {
            Ui.copy(a, "Wallet address", a.session.walletId);
        }
    }

    private void issue() {
        if (issuing || a.session == null) {
            return;
        }
        long units;
        try {
            units = IbotUnits.parseIbt(faucetAmount.getText().toString().trim());
        } catch (IllegalArgumentException e) {
            Ui.dialog(a, "Invalid amount", e.getMessage(), "OK", null);
            return;
        }
        if (units <= 0) {
            Ui.dialog(a, "Invalid amount", "Enter an amount greater than zero.", "OK", null);
            return;
        }
        issuing = true;
        faucetButton.setEnabled(false);
        faucetButton.setAlpha(0.6f);
        final String amountText = faucetAmount.getText().toString().trim();
        final String walletId = a.session.walletId;
        final String issuanceId = "iss_" + Vault.randomHex(16);
        final long amountUnits = units;
        a.app.io.execute(() -> {
            JSONObject record = null;
            String code = null;
            String message = null;
            try {
                JSONObject resp = a.app.api.sandboxIssue(walletId, amountText, issuanceId);
                record = resp.getJSONObject("transaction");
            } catch (ApiClient.ApiException e) {
                code = e.code;
                message = e.getMessage();
            } catch (Exception e) {
                code = "LOCAL_ERROR";
                message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final JSONObject fRecord = record;
            final String fCode = code;
            final String fMsg = message;
            a.app.main.post(() -> {
                issuing = false;
                if (faucetButton != null) {
                    faucetButton.setEnabled(true);
                    faucetButton.setAlpha(1f);
                }
                if (fRecord != null) {
                    a.cacheRecord(fRecord);
                    if (a.balanceUnits != null) {
                        a.balanceUnits = Math.min(IbotUnits.MAX_SUPPLY_UNITS, a.balanceUnits + amountUnits);
                        a.lastBalanceAt = System.currentTimeMillis();
                        a.app.prefs.edit()
                                .putString(com.ibot.wallet.App.KEY_LAST_BALANCE_UNITS,
                                        String.valueOf(a.balanceUnits))
                                .putLong(com.ibot.wallet.App.KEY_LAST_BALANCE_AT, a.lastBalanceAt)
                                .apply();
                    }
                    if (balanceLabel != null) {
                        balanceLabel.setText(balanceLine());
                    }
                    showIssued(fRecord, amountUnits);
                } else if ("SANDBOX_ONLY".equals(fCode)) {
                    Ui.dialog(a, "Sandbox faucet disabled",
                            "This ledger is running in production mode, so simulated issuance is "
                                    + "disabled. Ask another funded wallet to send you simulated IBT.",
                            "OK", null);
                } else {
                    Ui.dialog(a, "Issuance failed",
                            (fMsg == null ? "Unknown error" : fMsg) + "\n\nNo IBT was issued.\n\n"
                                    + "Error code: " + fCode, "OK", null);
                }
            });
        });
    }

    private void showIssued(JSONObject record, long amountUnits) {
        LinearLayout body = Ui.col(a);
        body.addView(Ui.bold(a, "+" + IbotUnits.formatIbt(amountUnits) + " IBT", 26, Ui.ACCENT));
        body.addView(Ui.text(a, "Simulated issuance from the sandbox faucet", 12.5f, Ui.MUTED));
        body.addView(Ui.divider(a));
        body.addView(Ui.keyValue(a, "Transaction ID", record.optString("id")));
        body.addView(Ui.keyValue(a, "Issuance ID", record.optString("issuance_id")));
        body.addView(Ui.keyValue(a, "Ledger seq", String.valueOf(record.optLong("seq"))));
        body.addView(Ui.keyValue(a, "Ledger hash", record.optString("hash")));
        body.addView(Ui.keyValue(a, "Settled at", Ui.fmtTime(record.optString("committed_at"))));
        body.addView(Ui.spacer(a, 8));
        body.addView(Ui.text(a, "Simulated IBT has no monetary value and cannot be exchanged for "
                + "real money.", 11.5f, Ui.AMBER));
        Ui.customDialog(a, "Simulated IBT issued", body, null, "Done", false, () -> {
            if (a.session != null) {
                a.syncWallet((ok, err) -> {
                    if (balanceLabel != null) {
                        balanceLabel.setText(balanceLine());
                    }
                });
            }
        });
    }
}
