package com.ibot.wallet.ui;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.LocalDb;

/** Shared transaction row + detail dialog. */
public final class TxViews {
    private TxViews() {
    }

    public static String titleFor(LocalDb.TxRow t) {
        if ("issue".equals(t.type)) {
            return "Simulated IBT issued";
        }
        return "in".equals(t.direction) ? "Received" : "Sent";
    }

    public static String counterpartyLabel(LocalDb.TxRow t) {
        if ("issue".equals(t.type)) {
            return "Sandbox faucet";
        }
        return "in".equals(t.direction) ? "from " : "to ";
    }

    public static View row(MainActivity a, LocalDb.TxRow t, Runnable onChanged) {
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));

        boolean incoming = "in".equals(t.direction);
        TextView icon = Ui.bold(a, incoming ? "↓" : "↑", 19, incoming ? Ui.ACCENT : Ui.TEXT);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Ui.round(incoming ? Ui.ACCENT_BG : Ui.PANEL2, Ui.dp(a, 20), 0));
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)));

        LinearLayout mid = Ui.col(a);
        mid.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Ui.marginsDp(a, mid, 12, 0, 8, 0);
        mid.addView(Ui.bold(a, titleFor(t), 14, Ui.TEXT));
        String sub;
        if ("issue".equals(t.type)) {
            sub = "Sandbox faucet · " + Ui.fmtTime(t.committedAt);
        } else {
            sub = (incoming ? "from " : "to ") + Ui.shortAddr(t.counterparty) + " · "
                    + Ui.fmtTime(t.committedAt);
        }
        TextView subView = Ui.text(a, sub, 11.5f, Ui.MUTED);
        subView.setSingleLine(true);
        mid.addView(subView);
        row.addView(mid);

        LinearLayout right = Ui.col(a);
        right.setGravity(Gravity.END);
        String amount = IbotUnits.formatIbt(t.amountUnits) + " IBT";
        right.addView(Ui.bold(a, (incoming ? "+" : "−") + amount, 14, incoming ? Ui.ACCENT : Ui.TEXT));
        TextView st = Ui.text(a, t.status.toUpperCase(), 10, Ui.MUTED);
        st.setLetterSpacing(0.08f);
        right.addView(st);
        row.addView(right);

        row.setBackground(Ui.ripple(0x00000000, Ui.dp(a, 10), 0));
        row.setClickable(true);
        row.setOnClickListener(v -> showDetail(a, t, onChanged));
        return row;
    }

    public static void showDetail(MainActivity a, LocalDb.TxRow t, Runnable onChanged) {
        LinearLayout body = Ui.col(a);
        boolean incoming = "in".equals(t.direction);
        TextView amount = Ui.bold(a, (incoming ? "+" : "−") + Ui.fmtIbt(t.amountUnits), 26,
                incoming ? Ui.ACCENT : Ui.TEXT);
        body.addView(amount);
        body.addView(Ui.spacer(a, 4));
        LinearLayout chips = Ui.row(a);
        chips.addView(Ui.chip(a, t.status.toUpperCase(), Ui.ACCENT, Ui.ACCENT_BG));
        chips.addView(Ui.hSpacer(a, 8));
        chips.addView(Ui.chip(a, "issue".equals(t.type) ? "SANDBOX ISSUANCE" : "TRANSFER",
                Ui.MUTED, Ui.PANEL2));
        body.addView(chips);
        body.addView(Ui.divider(a));
        body.addView(Ui.keyValue(a, "Direction", incoming ? "Incoming" : "Outgoing"));
        body.addView(Ui.keyValue(a, "Counterparty",
                "issue".equals(t.type) ? "Sandbox faucet (sys:issuance)" : t.counterparty));
        body.addView(Ui.keyValue(a, "Amount", Ui.fmtIbt(t.amountUnits)));
        body.addView(Ui.keyValue(a, "Fee", Ui.fmtIbt(t.feeUnits)));
        if (t.nonce != null) {
            body.addView(Ui.keyValue(a, "Sender nonce", String.valueOf(t.nonce)));
        }
        if (t.issuanceId != null) {
            body.addView(Ui.keyValue(a, "Issuance ID", t.issuanceId));
        }
        body.addView(Ui.keyValue(a, "Transaction ID", t.txId));
        body.addView(Ui.keyValue(a, "Ledger seq", String.valueOf(t.seq)));
        body.addView(Ui.keyValue(a, "Ledger hash", t.hash));
        body.addView(Ui.keyValue(a, "Previous hash", t.prevHash));
        body.addView(Ui.keyValue(a, "Client timestamp", Ui.fmtTime(t.clientCreatedAt)));
        body.addView(Ui.keyValue(a, "Committed at", Ui.fmtTime(t.committedAt)));
        body.addView(Ui.spacer(a, 10));

        LinearLayout buttons = Ui.row(a);
        TextView copyId = Ui.smallButton(a, "Copy tx ID", false,
                v -> Ui.copy(a, "Transaction ID", t.txId));
        buttons.addView(copyId);
        if (!"issue".equals(t.type)) {
            buttons.addView(Ui.hSpacer(a, 8));
            TextView copyCp = Ui.smallButton(a, "Copy counterparty", false,
                    v -> Ui.copy(a, "Counterparty address", t.counterparty));
            buttons.addView(copyCp);
        }
        body.addView(buttons);
        body.addView(Ui.spacer(a, 8));
        body.addView(Ui.text(a, "Settled on the IBOT ledger. Simulated IBT has no monetary value.",
                11.5f, Ui.MUTED));
        Ui.customDialog(a, titleFor(t), body, null, "Close", false, null);
    }
}
