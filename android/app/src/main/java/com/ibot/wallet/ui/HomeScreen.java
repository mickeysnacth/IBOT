package com.ibot.wallet.ui;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.App;
import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.LocalDb;

import org.json.JSONObject;

import java.util.List;

public class HomeScreen extends Screen {
    private LinearLayout body;
    private boolean syncing = false;

    public HomeScreen(MainActivity a) {
        super(a);
    }

    @Override
    public String title() {
        return "Home";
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
        return MainActivity.TAB_HOME;
    }

    @Override
    public View build() {
        LinearLayout page = Ui.page(a);

        LinearLayout header = Ui.row(a);
        LinearLayout brand = Ui.col(a);
        TextView label = Ui.label(a, "IBOT WALLET");
        label.setTextColor(Ui.ACCENT);
        brand.addView(label);
        String name = displayName();
        brand.addView(Ui.bold(a, name.isEmpty() ? "My wallet" : name, 18, Ui.TEXT));
        header.addView(brand);
        header.addView(Ui.grow(a));
        IconView refresh = new IconView(a, IconView.REFRESH, 22, Ui.MUTED);
        refresh.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));
        refresh.setOnClickListener(v -> refreshNow());
        header.addView(refresh);
        IconView lock = new IconView(a, IconView.LOCK, 22, Ui.MUTED);
        lock.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));
        lock.setOnClickListener(v -> a.lockWallet());
        header.addView(lock);
        page.addView(header);
        page.addView(Ui.spacer(a, 16));

        body = Ui.col(a);
        page.addView(body);
        renderBody();
        return Ui.scroll(a, page);
    }

    private String displayName() {
        if (a.session == null) return "";
        try {
            return new JSONObject(a.session.profileJson).optString("display_name", "");
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public void onResume() {
        refreshNow();
    }

    private void refreshNow() {
        if (syncing) {
            return;
        }
        syncing = true;
        a.syncWallet((ok, error) -> {
            syncing = false;
            renderBody();
        });
    }

    private void renderBody() {
        if (body == null || a.session == null) {
            return;
        }
        body.removeAllViews();

        boolean pending = a.app.prefs.getBoolean(App.KEY_REG_PENDING, false);
        if (pending) {
            LinearLayout box = (LinearLayout) Ui.infoBox(a, "NOT YET REGISTERED ON THE LEDGER",
                    "This wallet exists only on this device so far. It registers automatically "
                            + "when the ledger is reachable."
                            + (a.registrationError() != null ? "\n\nLast error: " + a.registrationError() : ""),
                    Ui.AMBER, Ui.AMBER_BG);
            box.addView(Ui.spacer(a, 8));
            box.addView(Ui.smallButton(a, "Retry registration", true, v -> refreshNow()));
            body.addView(box);
            body.addView(Ui.spacer(a, 12));
        }

        if (a.lastSyncError != null) {
            LinearLayout box = (LinearLayout) Ui.infoBox(a, "LEDGER UNREACHABLE",
                    a.lastSyncError + (a.balanceUnits != null
                            ? "\n\nShowing the last cached balance. Nothing is updated until a sync succeeds."
                            : "\n\nPull refresh to try again."),
                    Ui.RED, Ui.RED_BG);
            box.addView(Ui.spacer(a, 8));
            box.addView(Ui.smallButton(a, "Try again", false, v -> refreshNow()));
            body.addView(box);
            body.addView(Ui.spacer(a, 12));
        }

        // Balance card
        LinearLayout balance = Ui.col(a);
        balance.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 20), Ui.LINE));
        balance.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
        LinearLayout topRow = Ui.row(a);
        topRow.addView(Ui.label(a, "AVAILABLE BALANCE"));
        topRow.addView(Ui.grow(a));
        topRow.addView(Ui.chip(a, "SANDBOX · SIMULATED", Ui.AMBER, Ui.AMBER_BG));
        balance.addView(topRow);
        balance.addView(Ui.spacer(a, 12));
        String balText = a.balanceUnits == null ? "—" : IbotUnits.formatIbt(a.balanceUnits);
        TextView big = Ui.bold(a, balText, 32, Ui.TEXT);
        big.setTextSize(30);
        balance.addView(big);
        LinearLayout unitRow = Ui.row(a);
        unitRow.addView(Ui.bold(a, "IBT", 14, Ui.MUTED));
        unitRow.addView(Ui.grow(a));
        if (a.balanceUnits != null && "active".equals(a.walletStatus)) {
            unitRow.addView(Ui.chip(a, "ACTIVE", Ui.ACCENT, Ui.ACCENT_BG));
        } else if ("frozen".equals(a.walletStatus)) {
            unitRow.addView(Ui.chip(a, "FROZEN", Ui.RED, Ui.RED_BG));
        }
        balance.addView(unitRow);
        balance.addView(Ui.spacer(a, 10));
        balance.addView(Ui.text(a, "Pending 0.00000000 IBT · transfers settle instantly in Phase 2",
                11.5f, Ui.MUTED));
        String updated;
        if (a.lastSyncError != null && a.balanceUnits != null && a.lastBalanceAt > 0) {
            updated = "Cached balance · last synced " + Ui.fmtEpoch(a.lastBalanceAt);
        } else if (a.lastBalanceAt > 0) {
            updated = "Last synced " + Ui.fmtEpoch(a.lastBalanceAt);
        } else {
            updated = "Not synced yet";
        }
        TextView upd = Ui.text(a, updated, 11.5f, Ui.MUTED);
        balance.addView(upd);
        body.addView(balance);
        body.addView(Ui.spacer(a, 14));

        // Quick actions
        LinearLayout actions = Ui.row(a);
        actions.addView(Ui.button(a, "Send", true, v -> a.goTab(MainActivity.TAB_SEND)),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(Ui.hSpacer(a, 10));
        actions.addView(Ui.button(a, "Receive", false, v -> a.goTab(MainActivity.TAB_RECEIVE)),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(actions);
        body.addView(Ui.spacer(a, 14));

        // Address card
        LinearLayout addrCard = Ui.col(a);
        addrCard.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 16), Ui.LINE));
        addrCard.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        addrCard.addView(Ui.label(a, "WALLET ADDRESS"));
        addrCard.addView(Ui.spacer(a, 4));
        LinearLayout addrRow = Ui.row(a);
        addrRow.addView(Ui.mono(a, Ui.shortAddr(a.session.walletId), 13, Ui.TEXT));
        addrRow.addView(Ui.grow(a));
        TextView copy = Ui.smallButton(a, "Copy", false,
                v -> Ui.copy(a, "Wallet address", a.session.walletId));
        addrRow.addView(copy);
        addrCard.addView(addrRow);
        body.addView(addrCard);
        body.addView(Ui.spacer(a, 14));

        // Totals
        long[] totals = a.app.db.totals();
        LinearLayout stats = Ui.row(a);
        stats.addView(statCard("RECEIVED", "+" + IbotUnits.formatIbt(totals[0]), Ui.ACCENT),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(Ui.hSpacer(a, 10));
        stats.addView(statCard("SENT", "−" + IbotUnits.formatIbt(totals[1]), Ui.TEXT),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(stats);
        body.addView(Ui.spacer(a, 20));

        // Recent activity
        LinearLayout recentHead = Ui.row(a);
        recentHead.addView(Ui.bold(a, "Recent activity", 17, Ui.TEXT));
        recentHead.addView(Ui.grow(a));
        recentHead.addView(Ui.link(a, "View all", v -> a.goTab(MainActivity.TAB_ACTIVITY)));
        body.addView(recentHead);
        body.addView(Ui.spacer(a, 4));

        List<LocalDb.TxRow> txs = a.app.db.listTransactions(null, 5);
        if (txs.isEmpty()) {
            LinearLayout empty = Ui.card(a, null);
            empty.addView(Ui.text(a, "No transactions yet.", 14, Ui.TEXT));
            empty.addView(Ui.spacer(a, 4));
            empty.addView(Ui.text(a, "Use Receive → sandbox faucet to get simulated IBT, "
                    + "or ask another wallet to send you some.", 12.5f, Ui.MUTED));
            body.addView(empty);
        } else {
            LinearLayout list = Ui.col(a);
            list.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 16), Ui.LINE));
            list.setPadding(Ui.dp(a, 14), Ui.dp(a, 4), Ui.dp(a, 14), Ui.dp(a, 4));
            for (int i = 0; i < txs.size(); i++) {
                if (i > 0) {
                    list.addView(Ui.divider(a));
                }
                list.addView(TxViews.row(a, txs.get(i), this::renderBody));
            }
            body.addView(list);
        }
        body.addView(Ui.spacer(a, 16));
        TextView foot = Ui.text(a, "Simulated IBT · no monetary value · 21,000,000 IBT fixed supply",
                11.5f, Ui.MUTED);
        foot.setGravity(Gravity.CENTER);
        body.addView(foot);
    }

    private View statCard(String label, String value, int valueColor) {
        LinearLayout card = Ui.col(a);
        card.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 16), Ui.LINE));
        card.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        card.addView(Ui.label(a, label));
        card.addView(Ui.spacer(a, 4));
        TextView v = Ui.bold(a, value, 14.5f, valueColor);
        v.setSingleLine(true);
        card.addView(v);
        return card;
    }
}
