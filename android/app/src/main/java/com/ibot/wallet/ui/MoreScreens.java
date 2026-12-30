package com.ibot.wallet.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.ibot.wallet.App;
import com.ibot.wallet.MainActivity;
import com.ibot.wallet.core.IbotCrypto;
import com.ibot.wallet.core.IbotProtocol;
import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.LocalDb;
import com.ibot.wallet.data.TxAuthorizer;
import com.ibot.wallet.data.Vault;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

public final class MoreScreens {
    private MoreScreens() {
    }

    private static LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private static String profileField(MainActivity a, String key) {
        try {
            return new JSONObject(a.session.profileJson).optString(key, "");
        } catch (Exception e) {
            return "";
        }
    }

    // -------------------------------------------------------------- more menu

    public static class MoreScreen extends Screen {
        public MoreScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "More";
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
            return MainActivity.TAB_MORE;
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.bold(a, "More", 24, Ui.TEXT));
            page.addView(Ui.spacer(a, 14));

            // Profile summary card
            LinearLayout profile = Ui.col(a);
            profile.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 18), Ui.LINE));
            profile.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
            LinearLayout nameRow = Ui.row(a);
            String name = profileField(a, "display_name");
            nameRow.addView(Ui.bold(a, name.isEmpty() ? "My wallet" : name, 18, Ui.TEXT));
            String type = profileField(a, "account_type");
            nameRow.addView(Ui.chip(a, "organisation".equals(type) ? "ORGANISATION" : "INDIVIDUAL",
                    Ui.MUTED, Ui.PANEL2));
            Ui.marginsDp(a, nameRow.getChildAt(1), 8, 0, 0, 0);
            profile.addView(nameRow);
            profile.addView(Ui.spacer(a, 6));
            profile.addView(Ui.mono(a, a.session == null ? "" : Ui.shortAddr(a.session.walletId),
                    12, Ui.MUTED));
            profile.addView(Ui.spacer(a, 10));
            LinearLayout badges = Ui.row(a);
            badges.addView(Ui.chip(a, "UNVERIFIED", Ui.AMBER, Ui.AMBER_BG));
            badges.addView(Ui.hSpacer(a, 8));
            badges.addView(Ui.chip(a, "PHASE 3 WALLET", Ui.MUTED, Ui.PANEL2));
            profile.addView(badges);
            profile.setClickable(true);
            profile.setOnClickListener(v -> a.push(new ProfileScreen(a)));
            page.addView(profile);
            page.addView(Ui.spacer(a, 14));

            // Menu
            LinearLayout menu = Ui.col(a);
            menu.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 18), Ui.LINE));
            menu.setPadding(Ui.dp(a, 8), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6));
            menu.addView(menuRow(IconView.SHIELD, "Verification", "Phase 7 · not available yet", "NOT VERIFIED",
                    Ui.AMBER, Ui.AMBER_BG, v -> a.push(new VerificationScreen(a))));
            menu.addView(Ui.divider(a));
            menu.addView(menuRow(IconView.HOME, "Directory", "Look up a wallet on the ledger", null, 0, 0,
                    v -> a.push(new DirectoryScreen(a))));
            menu.addView(Ui.divider(a));
            int unread = a.app.db.unreadCount();
            menu.addView(menuRow(IconView.BELL, "Notifications", "Incoming payment alerts",
                    unread > 0 ? String.valueOf(unread) : null, Ui.ON_ACCENT, Ui.ACCENT,
                    v -> a.push(new NotificationsScreen(a))));
            menu.addView(Ui.divider(a));
            menu.addView(menuRow(IconView.LOCK, "Security", "PIN, auto-lock, Keystore, server", null, 0, 0,
                    v -> a.push(new SecurityScreen(a))));
            menu.addView(Ui.divider(a));
            menu.addView(menuRow(IconView.DIR, "Profile", "Account details on this device", null, 0, 0,
                    v -> a.push(new ProfileScreen(a))));
            menu.addView(Ui.divider(a));
            menu.addView(menuRow(IconView.COPY, "Support", "FAQ, diagnostics, local drafts", null, 0, 0,
                    v -> a.push(new SupportScreen(a))));
            page.addView(menu);
            page.addView(Ui.spacer(a, 14));

            page.addView(Ui.button(a, "Lock wallet", false, v -> a.lockWallet()));
            page.addView(Ui.spacer(a, 16));

            page.addView(Ui.infoBox(a, "SIMULATED IBT ONLY",
                    "IBT in this app is simulated development money with no monetary value. "
                            + "Fixed supply cap: 21,000,000 IBT · 8 decimals. Trust the transaction, "
                            + "not the screenshot.", Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 16));
            TextView foot = Ui.text(a, "IBOT Wallet v0.3.0-phase3 · Phase 3 of 10", 11.5f, Ui.MUTED);
            foot.setGravity(Gravity.CENTER);
            page.addView(foot);
            return Ui.scroll(a, page);
        }

        private View menuRow(int iconKind, String title, String subtitle, String badge,
                             int badgeFg, int badgeBg, View.OnClickListener click) {
            LinearLayout row = Ui.row(a);
            row.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10));
            LinearLayout iconBg = new LinearLayout(a);
            iconBg.setOrientation(LinearLayout.HORIZONTAL);
            iconBg.setBackground(Ui.round(Ui.PANEL2, Ui.dp(a, 12), 0));
            iconBg.setGravity(Gravity.CENTER);
            IconView icon = new IconView(a, iconKind, 20, Ui.ACCENT);
            iconBg.addView(icon, new LinearLayout.LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20)));
            row.addView(iconBg, new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 38)));
            LinearLayout mid = Ui.col(a);
            mid.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Ui.marginsDp(a, mid, 12, 0, 8, 0);
            mid.addView(Ui.bold(a, title, 14.5f, Ui.TEXT));
            mid.addView(Ui.text(a, subtitle, 11.5f, Ui.MUTED));
            row.addView(mid);
            if (badge != null) {
                TextView b = Ui.chip(a, badge, badgeFg, badgeBg);
                row.addView(b);
                row.addView(Ui.hSpacer(a, 6));
            }
            IconView chevron = new IconView(a, IconView.CHEVRON, 16, Ui.MUTED);
            chevron.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 16), Ui.dp(a, 16)));
            row.addView(chevron);
            row.setBackground(Ui.ripple(0x00000000, Ui.dp(a, 12), 0));
            row.setClickable(true);
            row.setOnClickListener(click);
            return row;
        }
    }

    // ---------------------------------------------------------- verification

    public static class VerificationScreen extends Screen {
        private TextView checkResult;

        public VerificationScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Verification";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            LinearLayout status = Ui.col(a);
            status.setBackground(Ui.round(Ui.AMBER_BG, Ui.dp(a, 18), 0));
            status.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
            status.addView(Ui.chip(a, "NOT VERIFIED", Ui.AMBER, 0x00000000));
            status.addView(Ui.spacer(a, 8));
            status.addView(Ui.bold(a, "Identity verification is not available until Phase 7", 17, Ui.TEXT));
            status.addView(Ui.spacer(a, 6));
            status.addView(Ui.text(a, "There is no document upload, selfie check or submission here. "
                    + "This wallet is labelled UNVERIFIED everywhere in the app.", 13, Ui.TEXT));
            page.addView(status);
            page.addView(Ui.spacer(a, 16));

            page.addView(Ui.card(a, bullet("What Phase 7 will add",
                    "• Individuals: government ID, liveness selfie and proof of phone/email.\n"
                            + "• Organisations: registration documents, authorised representative "
                            + "and beneficial-ownership details.\n"
                            + "• Every verification decision is recorded in the ledger's audit log.\n"
                            + "• A verified badge appears only after compliance approval.")));
            page.addView(Ui.spacer(a, 12));

            LinearLayout check = Ui.card(a, null);
            check.addView(Ui.bold(a, "Current status", 15, Ui.TEXT));
            check.addView(Ui.spacer(a, 4));
            check.addView(Ui.text(a, "Account type: "
                    + profileField(a, "account_type") + "\nDisplay name: "
                    + profileField(a, "display_name"), 13, Ui.MUTED));
            check.addView(Ui.spacer(a, 10));
            check.addView(Ui.smallButton(a, "Check ledger presence", false, v -> checkPresence()));
            check.addView(Ui.spacer(a, 10));
            checkResult = Ui.text(a, "", 12.5f, Ui.TEXT);
            checkResult.setVisibility(View.GONE);
            check.addView(checkResult);
            page.addView(check);
            page.addView(Ui.spacer(a, 12));

            page.addView(Ui.infoBox(a, "PRESENCE IS NOT VERIFICATION",
                    "If your wallet is registered, it appears on the public ledger with a balance. "
                            + "That only proves a key exists — it does not mean IBOT has checked who "
                            + "owns it. Nobody is verified in Phase 3.", Ui.MUTED, Ui.PANEL));
            return Ui.scroll(a, page);
        }

        private View bullet(String title, String text) {
            LinearLayout l = Ui.col(a);
            l.addView(Ui.bold(a, title, 15, Ui.TEXT));
            l.addView(Ui.spacer(a, 8));
            l.addView(Ui.text(a, text, 13, Ui.MUTED));
            return l;
        }

        private void checkPresence() {
            if (a.session == null) {
                return;
            }
            checkResult.setVisibility(View.VISIBLE);
            checkResult.setText("Checking the ledger…");
            final String id = a.session.walletId;
            a.app.io.execute(() -> {
                String result;
                try {
                    JSONObject w = a.app.api.getWallet(id);
                    result = "Ledger presence: REGISTERED (" + w.optString("status", "active")
                            + " since " + Ui.fmtTime(w.optString("created_at")) + ").\n"
                            + "Verification status: NOT VERIFIED.";
                } catch (ApiClient.ApiException e) {
                    if ("UNKNOWN_ACCOUNT".equals(e.code)) {
                        result = "Ledger presence: NOT REGISTERED.\n"
                                + "This wallet exists on this device but not on the ledger yet.";
                    } else {
                        result = "Could not check: " + e.getMessage();
                    }
                } catch (Exception e) {
                    result = "Could not check: " + e.getMessage();
                }
                final String f = result;
                a.app.main.post(() -> {
                    if (checkResult != null) {
                        checkResult.setText(f);
                    }
                });
            });
        }
    }

    // --------------------------------------------------------------- directory

    public static class DirectoryScreen extends Screen {
        private EditText input;
        private LinearLayout result;

        public DirectoryScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Directory";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.infoBox(a, "WALLET LOOKUP — NOT A VERIFIED DIRECTORY",
                    "Look up an exact wallet address to see whether it is registered and active. "
                            + "Searching by name, verified badges and the verified directory are "
                            + "Phase 7.", Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 16));

            page.addView(Ui.label(a, "WALLET ADDRESS"));
            page.addView(Ui.spacer(a, 6));
            input = Ui.addressInput(a, "ibt1…");
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
            page.addView(input);
            page.addView(Ui.spacer(a, 10));

            LinearLayout buttons = Ui.row(a);
            buttons.addView(Ui.button(a, "Look up", true, v -> lookup()), new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            buttons.addView(Ui.hSpacer(a, 8));
            buttons.addView(Ui.smallButton(a, "Mine", false, v -> {
                if (a.session != null) {
                    input.setText(a.session.walletId);
                    lookup();
                }
            }));
            page.addView(buttons);
            page.addView(Ui.spacer(a, 14));

            result = Ui.col(a);
            page.addView(result);
            page.addView(Ui.spacer(a, 12));
            page.addView(Ui.text(a, "The directory never displays balances. Ledger presence does not "
                    + "mean the owner's identity has been verified.", 11.5f, Ui.MUTED));
            return Ui.scroll(a, page);
        }

        private void lookup() {
            result.removeAllViews();
            String id = input.getText().toString().trim().toLowerCase(java.util.Locale.US);
            if (!IbotCrypto.isValidAddress(id)) {
                result.addView(Ui.infoBox(a, "INVALID ADDRESS",
                        "That is not a valid IBOT address. Addresses start with ibt1, are 44 "
                                + "characters long and carry a checksum.", Ui.RED, Ui.RED_BG));
                return;
            }
            input.setText(id);
            result.addView(Ui.card(a, Ui.text(a, "Checking the ledger…", 13, Ui.MUTED)));
            a.app.io.execute(() -> {
                JSONObject w = null;
                String error = null;
                try {
                    w = a.app.api.getWallet(id);
                } catch (ApiClient.ApiException e) {
                    if ("UNKNOWN_ACCOUNT".equals(e.code)) {
                        error = "NOT_REGISTERED";
                    } else {
                        error = e.getMessage();
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final JSONObject fw = w;
                final String ferr = error;
                a.app.main.post(() -> renderResult(id, fw, ferr));
            });
        }

        private void renderResult(String id, JSONObject w, String error) {
            result.removeAllViews();
            if ("NOT_REGISTERED".equals(error)) {
                result.addView(Ui.infoBox(a, "NOT FOUND ON LEDGER",
                        "No registered wallet exists for this address. Ledger presence is required "
                                + "before IBT can be sent to it.", Ui.AMBER, Ui.AMBER_BG));
                return;
            }
            if (w == null) {
                result.addView(Ui.infoBox(a, "LOOKUP FAILED",
                        error == null ? "Unknown error" : error, Ui.RED, Ui.RED_BG));
                return;
            }
            LinearLayout inner = Ui.col(a);
            LinearLayout top = Ui.row(a);
            String label = w.optString("label", "");
            inner.addView(Ui.bold(a, label == null || label.isEmpty() ? "Unlabelled wallet" : label,
                    16, Ui.TEXT));
            top.addView(Ui.grow(a));
            boolean active = "active".equals(w.optString("status", "active"));
            top.addView(Ui.chip(a, active ? "ACTIVE" : "FROZEN",
                    active ? Ui.ACCENT : Ui.RED, active ? Ui.ACCENT_BG : Ui.RED_BG));
            inner.addView(top);
            inner.addView(Ui.spacer(a, 8));
            inner.addView(Ui.mono(a, w.optString("id"), 12, Ui.MUTED));
            inner.addView(Ui.spacer(a, 10));
            inner.addView(Ui.keyValue(a, "Registered", Ui.fmtTime(w.optString("created_at"))));
            inner.addView(Ui.keyValue(a, "Ledger status", active
                    ? "Active — can send and receive" : "Frozen — transfers blocked by the ledger"));
            inner.addView(Ui.spacer(a, 8));
            inner.addView(Ui.chip(a, "NOT IDENTITY-VERIFIED", Ui.AMBER, Ui.AMBER_BG));
            inner.addView(Ui.spacer(a, 8));
            inner.addView(Ui.text(a, "Balance is intentionally not shown in the directory. Verified "
                    + "badges and organisation search arrive in Phase 7.", 11.5f, Ui.MUTED));
            result.addView(Ui.card(a, inner));
        }
    }

    // ----------------------------------------------------------- notifications

    public static class NotificationsScreen extends Screen {
        public NotificationsScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Notifications";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            boolean granted = Build.VERSION.SDK_INT < 33
                    || a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
            LinearLayout perm = Ui.card(a, null);
            LinearLayout permTop = Ui.row(a);
            permTop.addView(Ui.bold(a, "System notifications", 15, Ui.TEXT));
            permTop.addView(Ui.grow(a));
            permTop.addView(Ui.chip(a, granted ? "ALLOWED" : "NOT ALLOWED",
                    granted ? Ui.ACCENT : Ui.AMBER,
                    granted ? Ui.ACCENT_BG : Ui.AMBER_BG));
            perm.addView(permTop);
            perm.addView(Ui.spacer(a, 8));
            perm.addView(Ui.text(a, granted
                            ? "Android allows IBOT Wallet to post payment notifications."
                            : "Android is blocking IBOT Wallet notifications. Allow the permission to "
                            + "receive incoming-payment alerts.",
                    12.5f, Ui.MUTED));
            if (!granted && Build.VERSION.SDK_INT >= 33) {
                perm.addView(Ui.spacer(a, 10));
                perm.addView(Ui.smallButton(a, "Allow notifications", true,
                        v -> a.requestPermissions(
                                new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001)));
            }
            page.addView(perm);
            page.addView(Ui.spacer(a, 12));

            LinearLayout toggleCard = Ui.card(a, null);
            LinearLayout toggleRow = Ui.row(a);
            LinearLayout toggleText = Ui.col(a);
            toggleText.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            toggleText.addView(Ui.bold(a, "Incoming payment alerts", 14.5f, Ui.TEXT));
            toggleText.addView(Ui.text(a, "Notify while the wallet syncs", 11.5f, Ui.MUTED));
            toggleRow.addView(toggleText);
            Switch sw = new Switch(a);
            sw.setChecked(a.app.notificationsEnabled());
            sw.setOnCheckedChangeListener((b, checked) -> a.app.prefs.edit()
                    .putBoolean(App.KEY_NOTIF_ENABLED, checked).apply());
            toggleRow.addView(sw);
            toggleCard.addView(toggleRow);
            toggleCard.addView(Ui.spacer(a, 8));
            toggleCard.addView(Ui.text(a, "There is no push service yet. IBOT notices incoming "
                    + "transfers when the wallet syncs — for example when you open the app or refresh.",
                    11.5f, Ui.MUTED));
            page.addView(toggleCard);
            page.addView(Ui.spacer(a, 18));

            List<LocalDb.NotificationRow> list = a.app.db.listNotifications(50);
            LinearLayout head = Ui.row(a);
            head.addView(Ui.bold(a, "Recent alerts", 16, Ui.TEXT));
            head.addView(Ui.grow(a));
            head.addView(Ui.link(a, "Mark all read", v -> {
                a.app.db.markAllNotificationsRead();
                a.refreshContent();
            }));
            page.addView(head);
            page.addView(Ui.spacer(a, 6));

            if (list.isEmpty()) {
                page.addView(Ui.card(a, Ui.text(a, "No notifications yet. Incoming transfers and "
                        + "sandbox issuances found during sync appear here.", 13, Ui.MUTED)));
            } else {
                LinearLayout card = Ui.col(a);
                card.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 16), Ui.LINE));
                card.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
                for (int i = 0; i < list.size(); i++) {
                    LocalDb.NotificationRow n = list.get(i);
                    if (i > 0) {
                        card.addView(Ui.divider(a));
                    }
                    LinearLayout row = Ui.row(a);
                    row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
                    LinearLayout col = Ui.col(a);
                    col.setLayoutParams(new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                    col.addView(Ui.bold(a, n.title, 13.5f, Ui.TEXT));
                    col.addView(Ui.text(a, n.body, 12.5f, Ui.MUTED));
                    col.addView(Ui.text(a, Ui.fmtEpoch(n.createdAt), 10.5f, Ui.MUTED));
                    row.addView(col);
                    if (!n.read) {
                        row.addView(Ui.chip(a, "NEW", Ui.ON_ACCENT, Ui.ACCENT));
                    }
                    card.addView(row);
                }
                page.addView(card);
                boolean anyUnread = false;
                for (LocalDb.NotificationRow n : list) {
                    if (!n.read) {
                        anyUnread = true;
                        break;
                    }
                }
                if (anyUnread) {
                    a.app.db.markAllNotificationsRead();
                }
            }
            return Ui.scroll(a, page);
        }
    }

    // ---------------------------------------------------------------- security

    public static class SecurityScreen extends Screen {
        public SecurityScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Security";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);

            LinearLayout keyCard = Ui.card(a, null);
            LinearLayout keyHead = Ui.row(a);
            keyHead.addView(Ui.bold(a, "Wallet key protection", 16, Ui.TEXT));
            keyHead.addView(Ui.grow(a));
            keyHead.addView(Ui.chip(a, "KEYSTORE", Ui.ACCENT, Ui.ACCENT_BG));
            keyCard.addView(keyHead);
            keyCard.addView(Ui.spacer(a, 8));
            keyCard.addView(Ui.mono(a, Vault.keySecuritySummary(), 11.5f, Ui.MUTED));
            keyCard.addView(Ui.spacer(a, 10));
            keyCard.addView(Ui.text(a, "Your Ed25519 seed is protected by two layers: a PIN-bound "
                    + "AES-256-GCM envelope (PBKDF2-HMAC-SHA256, 210,000 iterations) wrapped around a "
                    + "ciphertext held by a non-exportable Android Keystore key. A wrong PIN cannot "
                    + "unwrap the vault even if the app PIN check is bypassed. Phase 2 vaults migrate "
                    + "to this format on first unlock.", 12.5f, Ui.MUTED));
            keyCard.addView(Ui.spacer(a, 8));
            keyCard.addView(Ui.infoBox(a, "PHASE 3 HONEST LIMITS",
                    "A 6-digit PIN has low entropy and the Ed25519 seed is still a software key held "
                            + "in memory while the wallet is unlocked. Every send requires a fresh "
                            + "Keystore biometric authorization when available; otherwise the app falls "
                            + "back to explicit PIN confirmation. No seed export or recovery exists yet.",
                    Ui.AMBER, Ui.AMBER_BG));
            page.addView(keyCard);
            page.addView(Ui.spacer(a, 14));

            LinearLayout txCard = Ui.card(a, null);
            LinearLayout txHead = Ui.row(a);
            txHead.addView(Ui.bold(a, "Per-transaction authorization", 16, Ui.TEXT));
            txHead.addView(Ui.grow(a));
            boolean bio = TxAuthorizer.biometricReady(a);
            txHead.addView(Ui.chip(a, bio ? "BIOMETRIC" : "PIN FALLBACK",
                    bio ? Ui.ACCENT : Ui.AMBER, bio ? Ui.ACCENT_BG : Ui.AMBER_BG));
            txCard.addView(txHead);
            txCard.addView(Ui.spacer(a, 8));
            txCard.addView(Ui.mono(a, TxAuthorizer.keySecuritySummary(), 11.5f, Ui.MUTED));
            txCard.addView(Ui.spacer(a, 10));
            txCard.addView(Ui.text(a, "Every transfer needs fresh approval. With a secure lock screen "
                    + "and enrolled biometric on Android 11+, a non-exportable Keystore EC key signs "
                    + "the exact transaction challenge only after BiometricPrompt succeeds. On this "
                    + "device the active method is: " + PerTxAuth.methodLabel(a) + ".",
                    12.5f, Ui.MUTED));
            page.addView(txCard);
            page.addView(Ui.spacer(a, 14));

            // Security controls
            LinearLayout controls = Ui.card(a, null);
            controls.addView(Ui.bold(a, "Access controls", 16, Ui.TEXT));
            controls.addView(Ui.spacer(a, 10));

            LinearLayout pinRow = Ui.row(a);
            pinRow.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            pinRow.addView(Ui.bold(a, "Change PIN", 14, Ui.TEXT));
            pinRow.addView(Ui.grow(a));
            pinRow.addView(Ui.chip(a, "6 DIGITS", Ui.MUTED, Ui.PANEL2));
            pinRow.setClickable(true);
            pinRow.setOnClickListener(v -> changePin());
            controls.addView(pinRow);
            controls.addView(Ui.divider(a));

            LinearLayout autoRow = Ui.row(a);
            autoRow.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
            LinearLayout autoText = Ui.col(a);
            autoText.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            autoText.addView(Ui.bold(a, "Auto-lock", 14, Ui.TEXT));
            autoText.addView(Ui.text(a, "Lock 45 seconds after the app goes to background",
                    11.5f, Ui.MUTED));
            autoRow.addView(autoText);
            Switch sw = new Switch(a);
            sw.setChecked(a.app.autoLock());
            sw.setOnCheckedChangeListener((b, checked) -> a.app.prefs.edit()
                    .putBoolean(App.KEY_AUTO_LOCK, checked).apply());
            autoRow.addView(sw);
            controls.addView(autoRow);
            controls.addView(Ui.divider(a));

            LinearLayout lockRow = Ui.row(a);
            lockRow.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
            lockRow.addView(Ui.bold(a, "Lock wallet now", 14, Ui.TEXT));
            lockRow.addView(Ui.grow(a));
            lockRow.addView(Ui.smallButton(a, "Lock", false, v -> a.lockWallet()));
            controls.addView(lockRow);
            page.addView(controls);
            page.addView(Ui.spacer(a, 14));

            // Ledger verification
            LinearLayout ledger = Ui.card(a, null);
            ledger.addView(Ui.bold(a, "Ledger integrity", 16, Ui.TEXT));
            ledger.addView(Ui.spacer(a, 6));
            ledger.addView(Ui.text(a, "Ask the ledger to independently recompute its hash chains, "
                    + "balances, nonces, entries and audit log from stored rows.", 12.5f, Ui.MUTED));
            ledger.addView(Ui.spacer(a, 10));
            ledger.addView(Ui.button(a, "Verify ledger integrity", false, v -> verifyLedger()));
            page.addView(ledger);
            page.addView(Ui.spacer(a, 14));

            // Endpoint
            LinearLayout ep = Ui.card(a, null);
            ep.addView(Ui.bold(a, "Ledger endpoint", 16, Ui.TEXT));
            ep.addView(Ui.spacer(a, 6));
            ep.addView(Ui.mono(a, a.app.serverUrl(), 12, Ui.MUTED));
            ep.addView(Ui.spacer(a, 6));
            ep.addView(Ui.text(a, "This development build allows cleartext HTTP so it can reach a "
                    + "local Phase 1 ledger. Use HTTPS for any real deployment.", 11.5f, Ui.AMBER));
            ep.addView(Ui.spacer(a, 10));
            ep.addView(Ui.smallButton(a, "Change endpoint", false, v -> changeEndpoint()));
            page.addView(ep);
            page.addView(Ui.spacer(a, 14));
            page.addView(Ui.text(a, "Wallet v0.3.0-phase3 · Android " + Build.VERSION.RELEASE
                    + " · " + Build.MODEL, 11.5f, Ui.MUTED));
            return Ui.scroll(a, page);
        }

        private void changePin() {
            LinearLayout body = Ui.col(a);
            body.addView(Ui.label(a, "CURRENT PIN"));
            EditText cur = pinInput("Current 6-digit PIN");
            body.addView(Ui.spacer(a, 6));
            body.addView(cur);
            body.addView(Ui.spacer(a, 12));
            body.addView(Ui.label(a, "NEW PIN"));
            EditText nw = pinInput("New 6-digit PIN");
            body.addView(Ui.spacer(a, 6));
            body.addView(nw);
            body.addView(Ui.spacer(a, 12));
            body.addView(Ui.label(a, "CONFIRM NEW PIN"));
            EditText cf = pinInput("Repeat new PIN");
            body.addView(Ui.spacer(a, 6));
            body.addView(cf);
            Ui.customDialog(a, "Change PIN", body, "Cancel", "Save PIN", false, () -> {
                String current = cur.getText().toString();
                String next = nw.getText().toString();
                String confirm = cf.getText().toString();
                if (!Vault.isPinFormatValid(next)) {
                    Ui.toast(a, "New PIN must be exactly 6 digits");
                    return;
                }
                if (!next.equals(confirm)) {
                    Ui.toast(a, "New PINs do not match");
                    return;
                }
                if (Vault.lockUntil(a.app.prefs) > System.currentTimeMillis()) {
                    Ui.toast(a, "PIN entry is temporarily locked");
                    return;
                }
                a.app.io.execute(() -> {
                    String error = null;
                    try {
                        Vault.changePin(a.app.prefs, current, next);
                    } catch (Vault.BadPinException e) {
                        error = "The current PIN is incorrect. Attempts remaining: "
                                + e.remainingAttempts;
                    } catch (Vault.LockedException e) {
                        error = "PIN entry is temporarily locked. Try again shortly.";
                    } catch (Vault.VaultException e) {
                        error = e.getMessage() == null ? "PIN could not be changed" : e.getMessage();
                    } catch (Exception e) {
                        error = "PIN could not be changed on this device.";
                    }
                    final String fError = error;
                    a.app.main.post(() -> {
                        if (fError == null) {
                            Ui.toast(a, "PIN changed · vault re-wrapped");
                        } else {
                            Ui.dialog(a, "PIN not changed", fError, "OK", null);
                        }
                    });
                });
            });
        }

        private EditText pinInput(String hint) {
            EditText e = Ui.input(a, hint, InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
            e.setGravity(Gravity.CENTER);
            e.setTextSize(18);
            e.setLetterSpacing(0.3f);
            return e;
        }

        private void verifyLedger() {
            final AlertDialog progress = Ui.progress(a, "Verifying ledger");
            a.app.io.execute(() -> {
                JSONObject res = null;
                String err = null;
                try {
                    res = a.app.api.verifyLedger();
                } catch (Exception e) {
                    err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final JSONObject f = res;
                final String fe = err;
                a.app.main.post(() -> {
                    try {
                        progress.dismiss();
                    } catch (Exception ignored) {
                    }
                    if (f == null) {
                        Ui.dialog(a, "Verification failed",
                                "Could not verify the ledger:\n\n" + fe, "OK", null);
                        return;
                    }
                    boolean valid = f.optBoolean("valid", false);
                    LinearLayout body = Ui.col(a);
                    body.addView(Ui.chip(a, valid ? "LEDGER VALID" : "ISSUES FOUND",
                            valid ? Ui.ACCENT : Ui.RED, valid ? Ui.ACCENT_BG : Ui.RED_BG));
                    body.addView(Ui.spacer(a, 10));
                    JSONObject checked = f.optJSONObject("checked");
                    if (checked != null) {
                        body.addView(Ui.keyValue(a, "Checked",
                                checked.optInt("transactions") + " transactions · "
                                        + checked.optInt("accounts") + " accounts · "
                                        + checked.optInt("audit_events") + " audit events"));
                    }
                    body.addView(Ui.keyValue(a, "Supply",
                            f.optString("supply_ibt") + " / " + f.optString("max_supply_ibt") + " IBT"));
                    body.addView(Ui.keyValue(a, "Ledger tip hash", f.optString("ledger_tip_hash")));
                    body.addView(Ui.keyValue(a, "Audit tip hash", f.optString("audit_tip_hash")));
                    JSONArray issues = f.optJSONArray("issues");
                    if (issues != null && issues.length() > 0) {
                        body.addView(Ui.spacer(a, 8));
                        body.addView(Ui.infoBox(a, "ISSUES",
                                issues.toString(), Ui.RED, Ui.RED_BG));
                    }
                    Ui.customDialog(a, "Ledger verification", body, null, "Close", false, null);
                });
            });
        }

        private void changeEndpoint() {
            LinearLayout body = Ui.col(a);
            body.addView(Ui.text(a, "Enter the base URL of the IBOT ledger API, for example "
                    + "http://127.0.0.1:8787 or https://ledger.example.org.", 12.5f, Ui.MUTED));
            body.addView(Ui.spacer(a, 8));
            EditText e = Ui.input(a, "https://…",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            e.setText(a.app.serverUrl());
            body.addView(e);
            Ui.customDialog(a, "Ledger endpoint", body, "Cancel", "Save", false, () -> {
                String url = e.getText().toString().trim();
                while (url.endsWith("/")) {
                    url = url.substring(0, url.length() - 1);
                }
                if (!(url.startsWith("http://") || url.startsWith("https://"))
                        || url.length() < 10 || url.contains(" ")) {
                    Ui.toast(a, "Enter a valid http:// or https:// URL");
                    return;
                }
                a.app.prefs.edit().putString(App.KEY_SERVER_URL, url).apply();
                Ui.toast(a, "Endpoint saved");
                a.refreshContent();
            });
        }
    }

    // ----------------------------------------------------------------- profile

    public static class ProfileScreen extends Screen {
        public ProfileScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Profile";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            LinearLayout card = Ui.card(a, null);
            card.addView(Ui.bold(a, profileField(a, "display_name"), 19, Ui.TEXT));
            card.addView(Ui.spacer(a, 4));
            card.addView(Ui.text(a, "organisation".equals(profileField(a, "account_type"))
                    ? "Organisation wallet" : "Individual wallet", 12.5f, Ui.MUTED));
            card.addView(Ui.divider(a));
            if ("organisation".equals(profileField(a, "account_type"))) {
                card.addView(Ui.keyValue(a, "Organisation name",
                        emptyDash(profileField(a, "organisation_name"))));
                card.addView(Ui.keyValue(a, "Contact person",
                        emptyDash(profileField(a, "contact_name"))));
            }
            card.addView(Ui.keyValue(a, "Email", emptyDash(profileField(a, "email"))));
            card.addView(Ui.keyValue(a, "Phone", emptyDash(profileField(a, "phone"))));
            card.addView(Ui.keyValue(a, "City / town", emptyDash(profileField(a, "city"))));
            card.addView(Ui.keyValue(a, "Account type", profileField(a, "account_type")));
            page.addView(card);
            page.addView(Ui.spacer(a, 12));

            LinearLayout wallet = Ui.card(a, null);
            wallet.addView(Ui.bold(a, "Wallet identity", 15, Ui.TEXT));
            wallet.addView(Ui.spacer(a, 6));
            wallet.addView(Ui.keyValue(a, "Wallet address",
                    a.session == null ? "" : a.session.walletId));
            wallet.addView(Ui.keyValue(a, "Public key",
                    a.session == null ? "" : a.session.publicKeyB64u));
            wallet.addView(Ui.keyValue(a, "Wallet created",
                    a.session == null ? "" : Ui.fmtTime(a.session.createdAt)));
            wallet.addView(Ui.spacer(a, 8));
            wallet.addView(Ui.smallButton(a, "Copy wallet address", false, v -> {
                if (a.session != null) {
                    Ui.copy(a, "Wallet address", a.session.walletId);
                }
            }));
            page.addView(wallet);
            page.addView(Ui.spacer(a, 12));

            page.addView(Ui.infoBox(a, "LOCAL PROFILE — NOT VERIFIED",
                    "These details are stored only in the encrypted vault on this device and are not "
                            + "submitted to IBOT for review. Verified profiles, editing and directory "
                            + "submission arrive in Phase 7.", Ui.AMBER, Ui.AMBER_BG));
            return Ui.scroll(a, page);
        }

        private String emptyDash(String s) {
            return s == null || s.isEmpty() ? "—" : s;
        }
    }

    // ----------------------------------------------------------------- support

    public static class SupportScreen extends Screen {
        private LinearLayout draftsBox;
        private EditText subject;
        private EditText message;

        public SupportScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Support";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.card(a, faq()));
            page.addView(Ui.spacer(a, 14));

            // Diagnostics
            LinearLayout diag = Ui.card(a, null);
            diag.addView(Ui.bold(a, "Diagnostics", 16, Ui.TEXT));
            diag.addView(Ui.spacer(a, 6));
            diag.addView(Ui.text(a, "Share this with a developer if something goes wrong. It "
                    + "contains no seed, PIN or private key.", 12.5f, Ui.MUTED));
            diag.addView(Ui.spacer(a, 8));
            diag.addView(Ui.mono(a, diagnostics(a), 11, Ui.MUTED));
            diag.addView(Ui.spacer(a, 10));
            diag.addView(Ui.smallButton(a, "Copy diagnostics", false,
                    v -> Ui.copy(a, "IBOT diagnostics", diagnostics(a))));
            page.addView(diag);
            page.addView(Ui.spacer(a, 14));

            // Drafts
            LinearLayout draftCard = Ui.card(a, null);
            draftCard.addView(Ui.bold(a, "Support draft", 16, Ui.TEXT));
            draftCard.addView(Ui.spacer(a, 4));
            draftCard.addView(Ui.text(a, "There is no support backend in Phase 3. Drafts are saved "
                    + "only on this device and are never sent anywhere.", 12.5f, Ui.MUTED));
            draftCard.addView(Ui.spacer(a, 10));
            subject = Ui.input(a, "Subject", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            draftCard.addView(subject);
            draftCard.addView(Ui.spacer(a, 8));
            message = Ui.multiInput(a, "Describe the issue", 4);
            draftCard.addView(message);
            draftCard.addView(Ui.spacer(a, 10));
            draftCard.addView(Ui.smallButton(a, "Save draft on this device", true, v -> {
                String s = subject.getText().toString().trim();
                String m = message.getText().toString().trim();
                if (s.isEmpty() || m.isEmpty()) {
                    Ui.toast(a, "Enter a subject and message");
                    return;
                }
                a.app.db.saveSupportDraft(s, m);
                subject.setText("");
                message.setText("");
                Ui.toast(a, "Draft saved locally");
                renderDrafts();
            }));
            page.addView(draftCard);
            page.addView(Ui.spacer(a, 14));

            draftsBox = Ui.col(a);
            page.addView(draftsBox);
            renderDrafts();
            return Ui.scroll(a, page);
        }

        private View faq() {
            LinearLayout l = Ui.col(a);
            l.addView(Ui.bold(a, "Frequently asked", 16, Ui.TEXT));
            l.addView(Ui.spacer(a, 10));
            addQa(l, "Is IBT real money?",
                    "No. Phase 3 uses simulated IBT only. It has no monetary value, no exchange rate "
                            + "and is not connected to any bank account or payment provider.");
            addQa(l, "How do I get IBT to test with?",
                    "Open Receive and use the sandbox faucet. It issues simulated IBT to your wallet "
                            + "and is disabled when the ledger runs in production mode.");
            addQa(l, "Can I recover my wallet if I forget my PIN?",
                    "Not in Phase 3. There is no export, recovery phrase or backup. Resetting the "
                            + "wallet or losing the device makes this simulated wallet inaccessible. "
                            + "Recovery is planned for a later phase.");
            addQa(l, "Why did a payment not go through?",
                    "A transfer is only shown as settled after the ledger accepts it. If the ledger "
                            + "is unreachable or rejects the nonce, balance or recipient, nothing is "
                            + "sent and the app tells you the error code.");
            return l;
        }

        private void addQa(LinearLayout l, String q, String ans) {
            l.addView(Ui.bold(a, q, 13.5f, Ui.TEXT));
            l.addView(Ui.spacer(a, 3));
            l.addView(Ui.text(a, ans, 12.5f, Ui.MUTED));
            l.addView(Ui.spacer(a, 12));
        }

        private String diagnostics(MainActivity a) {
            StringBuilder sb = new StringBuilder();
            sb.append("IBOT Wallet 0.3.0-phase3\n");
            sb.append("Android ").append(Build.VERSION.RELEASE).append(" (SDK ")
                    .append(Build.VERSION.SDK_INT).append(") · ").append(Build.MANUFACTURER)
                    .append(" ").append(Build.MODEL).append("\n");
            sb.append("Endpoint: ").append(a.app.serverUrl()).append("\n");
            if (a.session != null) {
                sb.append("Wallet: ").append(Ui.shortAddr(a.session.walletId)).append("\n");
                sb.append("Account type: ").append(profileField(a, "account_type")).append("\n");
            }
            sb.append("Cached balance: ").append(a.balanceUnits == null ? "unknown"
                    : String.valueOf(a.balanceUnits)).append(" units\n");
            sb.append("Last synced: ").append(a.lastBalanceAt == 0 ? "never"
                    : Ui.fmtEpoch(a.lastBalanceAt)).append("\n");
            sb.append("Last sync error: ").append(a.lastSyncError == null ? "none"
                    : a.lastSyncError).append("\n");
            sb.append("Registration pending: ")
                    .append(a.app.prefs.getBoolean(App.KEY_REG_PENDING, false)).append("\n");
            sb.append("Cached transactions: ").append(a.app.db.listTransactions(null, 1000).size()).append("\n");
            sb.append("Keystore: ").append(Vault.keySecuritySummary().replace("\n", " · ")).append("\n");
            sb.append("Vault format: ").append(Vault.isPinProtectedVault(a.app.prefs)
                    ? "v2 PIN-bound envelope" : "v1 legacy (migrates on next unlock)").append("\n");
            sb.append("Per-tx auth: ").append(PerTxAuth.methodLabel(a)).append(" · ")
                    .append(TxAuthorizer.keySecuritySummary().replace("\n", " · ")).append("\n");
            sb.append("Ledger mode: sandbox (simulated IBT, no monetary value)");
            return sb.toString();
        }

        private void renderDrafts() {
            if (draftsBox == null) {
                return;
            }
            draftsBox.removeAllViews();
            List<LocalDb.DraftRow> drafts = a.app.db.listSupportDrafts();
            if (drafts.isEmpty()) {
                return;
            }
            draftsBox.addView(Ui.label(a, "Saved on this device"));
            draftsBox.addView(Ui.spacer(a, 6));
            for (LocalDb.DraftRow d : drafts) {
                LinearLayout card = Ui.col(a);
                card.setBackground(Ui.round(Ui.PANEL, Ui.dp(a, 14), Ui.LINE));
                card.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
                LinearLayout top = Ui.row(a);
                top.addView(Ui.bold(a, d.subject, 13.5f, Ui.TEXT));
                top.addView(Ui.grow(a));
                top.addView(Ui.smallButton(a, "Delete", false, v -> {
                    a.app.db.deleteSupportDraft(d.id);
                    renderDrafts();
                }));
                card.addView(top);
                card.addView(Ui.text(a, d.message, 12.5f, Ui.MUTED));
                card.addView(Ui.spacer(a, 4));
                card.addView(Ui.text(a, Ui.fmtEpoch(d.createdAt) + " · not sent", 10.5f, Ui.MUTED));
                draftsBox.addView(card);
                draftsBox.addView(Ui.spacer(a, 8));
            }
        }
    }
}
