package com.ibot.wallet;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ibot.wallet.core.IbotCrypto;
import com.ibot.wallet.core.IbotProtocol;
import com.ibot.wallet.core.IbotUnits;
import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.LocalDb;
import com.ibot.wallet.data.Vault;
import com.ibot.wallet.data.WalletSession;
import com.ibot.wallet.ui.ActivityScreen;
import com.ibot.wallet.ui.AuthScreens;
import com.ibot.wallet.ui.HomeScreen;
import com.ibot.wallet.ui.IconView;
import com.ibot.wallet.ui.MoreScreens;
import com.ibot.wallet.ui.ReceiveScreen;
import com.ibot.wallet.ui.Screen;
import com.ibot.wallet.ui.SendScreen;
import com.ibot.wallet.ui.Ui;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

public class MainActivity extends Activity {
    public static final int TAB_HOME = 0;
    public static final int TAB_SEND = 1;
    public static final int TAB_RECEIVE = 2;
    public static final int TAB_ACTIVITY = 3;
    public static final int TAB_MORE = 4;
    private static final long AUTO_LOCK_DELAY_MS = 45_000L;

    public App app;
    public WalletSession session;
    public Long balanceUnits;
    public Long nextNonce;
    public long lastBalanceAt;
    public String lastSyncError;
    public String walletStatus = "active";
    public int activeTab = TAB_HOME;

    private FrameLayout root;
    private LinearLayout topBar;
    private TextView topTitle;
    private FrameLayout contentArea;
    private LinearLayout bottomNav;
    private final Deque<Screen> stack = new ArrayDeque<>();
    private Screen current;
    private int[] navIcons;
    private int[] navLabels;
    private final Runnable autoLockTask = () -> {
        if (session != null && !isFinishing() && app.autoLock()) {
            lockWallet();
        }
    };

    public interface Done {
        void run(boolean ok, String error);
    }

    public interface CreateCb {
        void done(boolean ok, String message);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = (App) getApplication();
        buildShell();
        if (app.prefs.getString(Vault.PREF_VAULT_BLOB, null) != null) {
            openRoot(new AuthScreens.LoginScreen(this));
        } else {
            openRoot(new AuthScreens.WelcomeScreen(this));
        }
    }

    private void buildShell() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            });
        }
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        IconView back = new IconView(this, IconView.BACK, 24, Ui.TEXT);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(v -> handleBack());
        topBar.addView(back);
        topTitle = Ui.bold(this, "", 18, Ui.TEXT);
        Ui.marginsDp(this, topTitle, 6, 0, 0, 0);
        topBar.addView(topTitle);
        column.addView(topBar);

        contentArea = new FrameLayout(this);
        column.addView(contentArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(Ui.PANEL);
        bottomNav.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 8));
        String[] labels = {"Home", "Send", "Receive", "Activity", "More"};
        int[] icons = {IconView.HOME, IconView.SEND, IconView.RECEIVE, IconView.ACTIVITY, IconView.MORE};
        int[] tabs = {TAB_HOME, TAB_SEND, TAB_RECEIVE, TAB_ACTIVITY, TAB_MORE};
        navLabels = new int[labels.length];
        navIcons = new int[icons.length];
        for (int i = 0; i < labels.length; i++) {
            final int tab = tabs[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
            IconView icon = new IconView(this, icons[i], 24, Ui.MUTED);
            icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
            TextView label = Ui.text(this, labels[i], 10.5f, Ui.MUTED);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, Ui.dp(this, 3), 0, 0);
            item.addView(icon);
            item.addView(label);
            item.setClickable(true);
            item.setOnClickListener(v -> goTab(tab));
            navIcons[i] = i;
            item.setTag(i);
            item.setForeground(getDrawable(android.R.drawable.list_selector_background));
            bottomNav.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        column.addView(bottomNav);
        root.addView(column);
        setContentView(root);
    }

    // --- navigation ---------------------------------------------------------

    public void openRoot(Screen screen) {
        stack.clear();
        stack.push(screen);
        current = screen;
        render();
    }

    public void push(Screen screen) {
        stack.push(screen);
        current = screen;
        render();
    }

    /** Rebuild the current screen in place (without re-running onResume). */
    public void refreshContent() {
        if (current == null) {
            return;
        }
        contentArea.removeAllViews();
        contentArea.addView(current.build());
        applyChrome();
    }

    public void goTab(int tab) {
        activeTab = tab;
        Screen screen;
        switch (tab) {
            case TAB_SEND:
                screen = new SendScreen(this);
                break;
            case TAB_RECEIVE:
                screen = new ReceiveScreen(this);
                break;
            case TAB_ACTIVITY:
                screen = new ActivityScreen(this);
                break;
            case TAB_MORE:
                screen = new MoreScreens.MoreScreen(this);
                break;
            case TAB_HOME:
            default:
                screen = new HomeScreen(this);
                break;
        }
        openRoot(screen);
    }

    private void applyChrome() {
        boolean top = current != null && current.showTopBar();
        topBar.setVisibility(top ? View.VISIBLE : View.GONE);
        if (top) {
            topTitle.setText(current.title());
        }
        boolean bottom = current != null && current.showBottomNav();
        bottomNav.setVisibility(bottom ? View.VISIBLE : View.GONE);
        if (bottom) {
            updateNavColors();
        }
    }

    private void updateNavColors() {
        if (navLabels == null) {
            return;
        }
        for (int i = 0; i < bottomNav.getChildCount(); i++) {
            LinearLayout item = (LinearLayout) bottomNav.getChildAt(i);
            boolean selected = (i == activeTab);
            IconView icon = (IconView) item.getChildAt(0);
            TextView label = (TextView) item.getChildAt(1);
            icon.setColor(selected ? Ui.ACCENT : Ui.MUTED);
            label.setTextColor(selected ? Ui.ACCENT : Ui.MUTED);
        }
    }

    private void render() {
        applyChrome();
        contentArea.removeAllViews();
        if (current != null) {
            contentArea.addView(current.build());
            current.onResume();
        }
    }

    public void handleBack() {
        if (current != null && current.onBack()) {
            return;
        }
        if (stack.size() > 1) {
            stack.pop();
            current = stack.peek();
            render();
            return;
        }
        if (session != null && activeTab != TAB_HOME) {
            goTab(TAB_HOME);
            return;
        }
        if (session != null) {
            moveTaskToBack(true);
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (app != null && app.main != null) {
            app.main.removeCallbacks(autoLockTask);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (session != null && app.autoLock()) {
            app.main.removeCallbacks(autoLockTask);
            app.main.postDelayed(autoLockTask, AUTO_LOCK_DELAY_MS);
        }
    }

    @Override
    protected void onDestroy() {
        if (app != null && app.main != null) {
            app.main.removeCallbacks(autoLockTask);
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001) {
            refreshContent();
        }
    }

    // --- wallet lifecycle ---------------------------------------------------

    /** Called after PIN verification. */
    public void enterWallet(WalletSession s) {
        session = s;
        String bal = app.prefs.getString(App.KEY_LAST_BALANCE_UNITS, null);
        balanceUnits = bal == null ? null : Long.parseLong(bal);
        lastBalanceAt = app.prefs.getLong(App.KEY_LAST_BALANCE_AT, 0L);
        nextNonce = null;
        lastSyncError = null;
        walletStatus = "active";
        activeTab = TAB_HOME;
        openRoot(new HomeScreen(this));
    }

    public void lockWallet() {
        if (session != null) {
            Arrays.fill(session.seed, (byte) 0);
        }
        session = null;
        balanceUnits = null;
        nextNonce = null;
        lastBalanceAt = 0L;
        lastSyncError = null;
        activeTab = TAB_HOME;
        app.main.removeCallbacks(autoLockTask);
        openRoot(new AuthScreens.LoginScreen(this));
    }

    private static String registrationLabel(String profileJson) {
        try {
            String label = new JSONObject(profileJson).optString("display_name", "").trim();
            if (label.length() > 64) {
                label = label.substring(0, 64);
            }
            return label.isEmpty() ? null : label;
        } catch (Exception e) {
            return null;
        }
    }

    public void createNewWallet(String profileJson, String pin, CreateCb cb) {
        app.io.execute(() -> {
            try {
                String label = registrationLabel(profileJson);
                byte[] seed = IbotCrypto.generateSeed();
                byte[] pub = IbotCrypto.publicKeyFromSeed(seed);
                String id = IbotCrypto.addressFromPublicKey(pub);
                String pubB64 = IbotCrypto.b64uEncode(pub);
                WalletSession s = new WalletSession(seed, id, pubB64, profileJson,
                        IbotProtocol.nowIso());
                String blob = Vault.encrypt(s.toJson());
                Vault.setPin(app.prefs, pin);
                String loginId = s.suggestedLoginId();
                app.prefs.edit()
                        .putString(Vault.PREF_VAULT_BLOB, blob)
                        .putString(App.KEY_LOGIN_ID, loginId)
                        .remove(App.KEY_PROFILE_DRAFT)
                        .putBoolean(App.KEY_REG_PENDING, true)
                        .remove(App.KEY_REG_ERROR)
                        .remove(App.KEY_LAST_BALANCE_UNITS)
                        .putLong(App.KEY_LAST_BALANCE_AT, 0L)
                        .putLong(App.KEY_NOTIF_LAST_SEQ, 0L)
                        .putBoolean(App.KEY_NOTIF_BASELINED, false)
                        .putBoolean(App.KEY_NOTIF_ENABLED, true)
                        .apply();
                app.db.wipeAll();
                String warning = null;
                try {
                    String sig = IbotProtocol.registrationSignature(seed, id, pubB64);
                    app.api.registerWallet(pubB64, sig, label);
                    app.prefs.edit().putBoolean(App.KEY_REG_PENDING, false).remove(App.KEY_REG_ERROR).apply();
                } catch (Exception e) {
                    warning = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    app.prefs.edit().putString(App.KEY_REG_ERROR, warning).apply();
                }
                final String fw = warning;
                app.main.post(() -> {
                    enterWallet(s);
                    cb.done(true, fw);
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                app.main.post(() -> cb.done(false, msg));
            }
        });
    }

    public void deleteLocalWallet() {
        if (session != null) {
            Arrays.fill(session.seed, (byte) 0);
        }
        session = null;
        balanceUnits = null;
        nextNonce = null;
        lastBalanceAt = 0L;
        lastSyncError = null;
        Vault.deleteKeystoreKey();
        app.prefs.edit().clear().apply();
        app.db.wipeAll();
        activeTab = TAB_HOME;
        openRoot(new AuthScreens.WelcomeScreen(this));
    }

    // --- sync + notifications ----------------------------------------------

    public void syncWallet(Done cb) {
        final WalletSession s = session;
        if (s == null) {
            if (cb != null) cb.run(false, "Wallet is locked");
            return;
        }
        app.io.execute(() -> {
            String error = null;
            boolean ok = false;
            try {
                if (app.prefs.getBoolean(App.KEY_REG_PENDING, false)) {
                    String label = registrationLabel(s.profileJson);
                    String sig = IbotProtocol.registrationSignature(s.seed, s.walletId, s.publicKeyB64u);
                    try {
                        app.api.registerWallet(s.publicKeyB64u, sig, label);
                        app.prefs.edit().putBoolean(App.KEY_REG_PENDING, false)
                                .remove(App.KEY_REG_ERROR).apply();
                    } catch (ApiClient.ApiException e) {
                        app.prefs.edit().putString(App.KEY_REG_ERROR, e.getMessage()).apply();
                        throw e;
                    }
                }
                JSONObject wallet = app.api.getWallet(s.walletId);
                JSONArray txs = app.api.getWalletTransactions(s.walletId, 100, null);
                long bal = wallet.optLong("balance_units", 0);
                long nonce = wallet.optLong("next_nonce", 0);
                String status = wallet.optString("status", "active");
                boolean baselined = app.prefs.getBoolean(App.KEY_NOTIF_BASELINED, false);
                long lastSeq = app.prefs.getLong(App.KEY_NOTIF_LAST_SEQ, 0L);
                long newMax = lastSeq;
                for (int i = 0; i < txs.length(); i++) {
                    JSONObject rec = txs.getJSONObject(i);
                    long seq = rec.optLong("seq", 0);
                    boolean inserted = app.db.upsertTransaction(rec, s.walletId);
                    if (baselined && inserted
                            && "in".equals(LocalDb.directionFor(rec, s.walletId))
                            && seq > lastSeq) {
                        long amt = rec.optLong("amount_units", 0);
                        String title;
                        String body;
                        if ("issue".equals(rec.optString("type"))) {
                            title = "Simulated IBT issued";
                            body = "+" + IbotUnits.formatIbt(amt) + " IBT (sandbox faucet)";
                        } else {
                            title = "Payment received";
                            body = "+" + IbotUnits.formatIbt(amt) + " IBT from "
                                    + IbotUnits.shortAddress(rec.optString("from", ""), 10, 6);
                        }
                        String key = "in:" + rec.optString("id");
                        if (app.db.addNotification(key, title, body, System.currentTimeMillis())) {
                            notifyIncoming(rec.optString("id"), title, body);
                        }
                    }
                    if (seq > newMax) newMax = seq;
                }
                long now = System.currentTimeMillis();
                app.prefs.edit()
                        .putBoolean(App.KEY_NOTIF_BASELINED, true)
                        .putLong(App.KEY_NOTIF_LAST_SEQ, newMax)
                        .putString(App.KEY_LAST_BALANCE_UNITS, String.valueOf(bal))
                        .putLong(App.KEY_LAST_BALANCE_AT, now)
                        .apply();
                final long fbal = bal;
                final long fnonce = nonce;
                final String fstatus = status;
                app.main.post(() -> {
                    if (session == s) {
                        balanceUnits = fbal;
                        nextNonce = fnonce;
                        walletStatus = fstatus;
                        lastBalanceAt = now;
                        lastSyncError = null;
                    }
                    if (cb != null) cb.run(true, null);
                });
                ok = true;
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            if (!ok) {
                final String ferr = error;
                app.main.post(() -> {
                    if (session == s) {
                        lastSyncError = ferr;
                    }
                    if (cb != null) cb.run(false, ferr);
                });
            }
        });
    }

    /** Caches a freshly returned ledger record (e.g. right after sending). */
    public void cacheRecord(JSONObject record) {
        if (session != null && record != null) {
            app.db.upsertTransaction(record, session.walletId);
        }
    }

    private void notifyIncoming(String txId, String title, String body) {
        if (!app.notificationsEnabled()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, App.CHANNEL_PAYMENTS)
                .setSmallIcon(R.drawable.ic_stat_ibot)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(txId == null ? 1 : Math.abs(txId.hashCode()), n);
        }
    }

    public String registrationError() {
        return app.prefs.getString(App.KEY_REG_ERROR, null);
    }
}
