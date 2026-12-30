package com.ibot.wallet.ui;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.MainActivity;
import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.LocalDb;

import org.json.JSONArray;

import java.util.List;

public class ActivityScreen extends Screen {
    private LinearLayout listBox;
    private TextView footer;
    private TextView loadOlder;
    private TextView chipAll;
    private TextView chipIn;
    private TextView chipOut;
    private String filter = null;
    private boolean syncing;
    private boolean loadingMore;
    private boolean exhausted;
    private int shownCount;

    public ActivityScreen(MainActivity a) {
        super(a);
    }

    @Override
    public String title() {
        return "Activity";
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
        return MainActivity.TAB_ACTIVITY;
    }

    @Override
    public View build() {
        LinearLayout page = Ui.page(a);

        LinearLayout head = Ui.row(a);
        head.addView(Ui.bold(a, "Activity", 24, Ui.TEXT));
        head.addView(Ui.grow(a));
        IconView refresh = new IconView(a, IconView.REFRESH, 22, Ui.MUTED);
        refresh.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));
        refresh.setOnClickListener(v -> syncNow());
        head.addView(refresh);
        page.addView(head);
        page.addView(Ui.spacer(a, 4));
        page.addView(Ui.text(a, "Settled transfers and sandbox issuances on the IBOT ledger",
                12.5f, Ui.MUTED));
        page.addView(Ui.spacer(a, 14));

        LinearLayout chips = Ui.row(a);
        chipAll = Ui.smallButton(a, "All", false, v -> setFilter(null));
        chipIn = Ui.smallButton(a, "Received", false, v -> setFilter("in"));
        chipOut = Ui.smallButton(a, "Sent", false, v -> setFilter("out"));
        chips.addView(chipAll);
        chips.addView(Ui.hSpacer(a, 8));
        chips.addView(chipIn);
        chips.addView(Ui.hSpacer(a, 8));
        chips.addView(chipOut);
        page.addView(chips);
        page.addView(Ui.spacer(a, 14));

        listBox = Ui.col(a);
        page.addView(listBox);

        page.addView(Ui.spacer(a, 12));
        loadOlder = Ui.button(a, "Load older transactions", false, v -> loadOlder());
        page.addView(loadOlder);
        page.addView(Ui.spacer(a, 10));
        footer = Ui.text(a, "", 11.5f, Ui.MUTED);
        footer.setGravity(Gravity.CENTER);
        page.addView(footer);

        applyFilterStyles();
        renderList();
        return Ui.scroll(a, page);
    }

    private void setFilter(String f) {
        filter = f;
        applyFilterStyles();
        renderList();
    }

    private void applyFilterStyles() {
        styleChip(chipAll, filter == null);
        styleChip(chipIn, "in".equals(filter));
        styleChip(chipOut, "out".equals(filter));
    }

    private void styleChip(TextView chip, boolean selected) {
        if (chip == null) return;
        chip.setTextColor(selected ? Ui.ON_ACCENT : Ui.TEXT);
        chip.setBackground(Ui.ripple(selected ? Ui.ACCENT : Ui.PANEL2, Ui.dp(a, 10), selected ? 0 : Ui.LINE));
    }

    @Override
    public void onResume() {
        syncNow();
    }

    private void syncNow() {
        if (syncing) {
            return;
        }
        syncing = true;
        a.syncWallet((ok, err) -> {
            syncing = false;
            renderList();
        });
    }

    private void renderList() {
        if (listBox == null || a.session == null) {
            return;
        }
        listBox.removeAllViews();
        List<LocalDb.TxRow> rows = a.app.db.listTransactions(filter, 100);
        shownCount = rows.size();
        if (rows.isEmpty()) {
            LinearLayout empty = Ui.card(a, null);
            empty.addView(Ui.bold(a, "No transactions yet", 15, Ui.TEXT));
            empty.addView(Ui.spacer(a, 4));
            empty.addView(Ui.text(a, filter == null
                    ? "Receive simulated IBT from the sandbox faucet or send some to see them here."
                    : "No " + ("in".equals(filter) ? "incoming" : "outgoing")
                    + " transactions in the local cache yet.", 12.5f, Ui.MUTED));
            listBox.addView(empty);
        } else {
            LinearLayout card = Ui.col(a);
            card.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 16), Ui.LINE));
            card.setPadding(Ui.dp(a, 14), Ui.dp(a, 4), Ui.dp(a, 14), Ui.dp(a, 4));
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0) {
                    card.addView(Ui.divider(a));
                }
                card.addView(TxViews.row(a, rows.get(i), () -> {
                }));
            }
            listBox.addView(card);
        }
        if (loadOlder != null) {
            if (exhausted || a.app.db.lowestSeq() <= 1) {
                loadOlder.setVisibility(View.GONE);
            } else {
                loadOlder.setVisibility(View.VISIBLE);
                loadOlder.setText("Load older transactions");
                loadOlder.setEnabled(true);
                loadOlder.setAlpha(1f);
            }
        }
        if (footer != null) {
            String s = "Showing " + shownCount + " cached transaction" + (shownCount == 1 ? "" : "s");
            if (a.lastSyncError != null) {
                s += " · offline: " + a.lastSyncError;
            } else if (a.lastBalanceAt > 0) {
                s += " · synced " + Ui.fmtEpoch(a.lastBalanceAt);
            }
            footer.setText(s + "\nOnly ledger-settled transactions are shown. Simulated IBT has no monetary value.");
        }
    }

    private void loadOlder() {
        if (loadingMore || a.session == null) {
            return;
        }
        long lowest = a.app.db.lowestSeq();
        if (lowest <= 1) {
            exhausted = true;
            renderList();
            return;
        }
        loadingMore = true;
        loadOlder.setEnabled(false);
        loadOlder.setAlpha(0.6f);
        loadOlder.setText("Loading…");
        final String walletId = a.session.walletId;
        a.app.io.execute(() -> {
            int count = -1;
            String error = null;
            try {
                JSONArray arr = a.app.api.getWalletTransactions(walletId, 50, lowest);
                for (int i = 0; i < arr.length(); i++) {
                    a.app.db.upsertTransaction(arr.getJSONObject(i), walletId);
                }
                count = arr.length();
            } catch (ApiClient.ApiException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final int fCount = count;
            final String fError = error;
            a.app.main.post(() -> {
                loadingMore = false;
                if (fCount < 0) {
                    Ui.toast(a, "Could not load older transactions: " + fError);
                } else if (fCount < 50) {
                    exhausted = true;
                }
                renderList();
            });
        });
    }
}
