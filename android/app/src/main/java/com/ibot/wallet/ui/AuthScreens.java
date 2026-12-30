package com.ibot.wallet.ui;

import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.ibot.wallet.App;
import com.ibot.wallet.MainActivity;
import com.ibot.wallet.data.Vault;
import com.ibot.wallet.data.WalletSession;

import org.json.JSONObject;

public final class AuthScreens {
    private AuthScreens() {
    }

    private static View logo(android.content.Context c, float sizeDp) {
        TextView t = Ui.bold(c, "IBT", sizeDp * 0.30f, Ui.ON_ACCENT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.round(Ui.ACCENT, Ui.dp(c, sizeDp * 0.5f), 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(c, sizeDp), Ui.dp(c, sizeDp));
        t.setLayoutParams(lp);
        return t;
    }

    private static String versionFooter() {
        return "IBOT Phase 2 · simulated IBT with no monetary value · v0.2.0";
    }

    // ---------------------------------------------------------------- welcome

    public static class WelcomeScreen extends Screen {
        public WelcomeScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Welcome";
        }

        @Override
        public boolean showTopBar() {
            return false;
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.setGravity(Gravity.CENTER_HORIZONTAL);
            page.addView(Ui.spacer(a, 44));
            page.addView(logo(a, 72));
            page.addView(Ui.spacer(a, 20));
            TextView title = Ui.bold(a, "IBOT Wallet", 30, Ui.TEXT);
            title.setGravity(Gravity.CENTER);
            page.addView(title);
            page.addView(Ui.spacer(a, 6));
            TextView tag = Ui.text(a, "Trust the transaction,\nnot the screenshot.", 15, Ui.ACCENT);
            tag.setGravity(Gravity.CENTER);
            tag.setLineSpacing(Ui.dp(a, 4), 1f);
            page.addView(tag);
            page.addView(Ui.spacer(a, 28));

            page.addView(Ui.infoBox(a,
                    "SIMULATED MONEY ONLY",
                    "This is Phase 2 of IBOT. IBT balances are simulated development "
                            + "money with no monetary value and no exchange rate. No bank "
                            + "account, real card or real funds are connected.",
                    Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 12));

            LinearLayout card = Ui.card(a, null);
            card.addView(Ui.bold(a, "Self-custodial wallet", 15, Ui.TEXT));
            card.addView(Ui.spacer(a, 8));
            card.addView(Ui.text(a, "• Your Ed25519 wallet keys are generated on this device.\n"
                    + "• The seed is encrypted with an AES-256-GCM key held in Android Keystore.\n"
                    + "• A 6-digit PIN gates access to the app.\n"
                    + "• Transfers are signed locally and verified by the ledger.", 13.5f, Ui.MUTED));
            page.addView(card);
            page.addView(Ui.spacer(a, 12));

            page.addView(Ui.infoBox(a,
                    "PHASE 2 SCOPE",
                    "Receiving simulated IBT from the sandbox faucet, sending signed transfers, "
                            + "and reading the ledger. Recovery/export, .IBT envelopes, offline "
                            + "exchange and identity verification are later phases.",
                    Ui.MUTED, Ui.PANEL));
            page.addView(Ui.spacer(a, 26));

            page.addView(Ui.button(a, "Create new wallet", true, v ->
                    a.push(new AccountTypeScreen(a))), full());
            page.addView(Ui.spacer(a, 20));
            TextView foot = Ui.text(a, versionFooter(), 11.5f, Ui.MUTED);
            foot.setGravity(Gravity.CENTER);
            page.addView(foot);
            return Ui.scroll(a, page);
        }
    }

    private static LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    // ----------------------------------------------------------- account type

    public static class AccountTypeScreen extends Screen {
        public AccountTypeScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Account type";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.bold(a, "Who is this wallet for?", 24, Ui.TEXT));
            page.addView(Ui.spacer(a, 6));
            page.addView(Ui.text(a, "This shapes your profile and the display name the ledger "
                    + "stores with your wallet. You can only pick one type per wallet in Phase 2.",
                    13.5f, Ui.MUTED));
            page.addView(Ui.spacer(a, 22));

            page.addView(typeCard("Individual",
                    "Personal wallet for one person.\nProfile: full name, email, phone, city.",
                    "individual"));
            page.addView(Ui.spacer(a, 12));
            page.addView(typeCard("Organisation",
                    "Wallet for a business, church, cooperative or NGO.\n"
                            + "Profile: display name, organisation name, contact person, email, phone, city.",
                    "organisation"));
            page.addView(Ui.spacer(a, 22));
            page.addView(Ui.infoBox(a,
                    "VERIFICATION IS PHASE 7",
                    "Nothing you enter here is submitted for KYC. It is stored in an encrypted "
                            + "draft on this device so you can finish onboarding.",
                    Ui.MUTED, Ui.PANEL));
            return Ui.scroll(a, page);
        }

        private View typeCard(String title, String subtitle, String type) {
            LinearLayout inner = Ui.col(a);
            LinearLayout top = Ui.row(a);
            top.addView(Ui.bold(a, title, 17, Ui.TEXT));
            top.addView(Ui.grow(a));
            IconView chevron = new IconView(a, IconView.CHEVRON, 18, Ui.MUTED);
            chevron.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18)));
            top.addView(chevron);
            inner.addView(top);
            inner.addView(Ui.spacer(a, 6));
            inner.addView(Ui.text(a, subtitle, 13, Ui.MUTED));
            return Ui.clickableCard(a, inner, v -> a.push(new ProfileScreen(a, type)));
        }
    }

    // ---------------------------------------------------------------- profile

    public static class ProfileScreen extends Screen {
        private final String type;
        private EditText displayName;
        private EditText orgName;
        private EditText contactName;
        private EditText email;
        private EditText phone;
        private EditText city;
        private boolean loaded = false;
        private final Handler saver = new Handler(Looper.getMainLooper());
        private final Runnable saveTask = this::saveDraft;

        public ProfileScreen(MainActivity a, String type) {
            super(a);
            this.type = type;
        }

        @Override
        public String title() {
            return "organisation".equals(type) ? "Organisation profile" : "Individual profile";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.bold(a, "organisation".equals(type) ? "Organisation details"
                    : "Your details", 24, Ui.TEXT));
            page.addView(Ui.spacer(a, 6));
            page.addView(Ui.text(a, "organisation".equals(type)
                    ? "Use the name people know your organisation by on the ledger."
                    : "Your display name is shown to people who look up your wallet address.",
                    13.5f, Ui.MUTED));
            page.addView(Ui.spacer(a, 18));

            page.addView(Ui.label(a, "organisation".equals(type) ? "Display name *" : "Full name *"));
            displayName = Ui.input(a, "organisation".equals(type) ? "e.g. Grace Chapel" : "e.g. Ada Okafor",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            page.addView(Ui.spacer(a, 6));
            page.addView(displayName);
            page.addView(Ui.spacer(a, 14));

            if ("organisation".equals(type)) {
                page.addView(Ui.label(a, "Organisation name *"));
                orgName = Ui.input(a, "Registered or trading name",
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                page.addView(Ui.spacer(a, 6));
                page.addView(orgName);
                page.addView(Ui.spacer(a, 14));

                page.addView(Ui.label(a, "Contact person (optional)"));
                contactName = Ui.input(a, "Who runs this wallet?",
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                page.addView(Ui.spacer(a, 6));
                page.addView(contactName);
                page.addView(Ui.spacer(a, 14));
            }

            page.addView(Ui.label(a, "Email (optional)"));
            email = Ui.input(a, "name@example.com", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            page.addView(Ui.spacer(a, 6));
            page.addView(email);
            page.addView(Ui.spacer(a, 14));

            page.addView(Ui.label(a, "Phone (optional)"));
            phone = Ui.input(a, "+234…", InputType.TYPE_CLASS_PHONE);
            page.addView(Ui.spacer(a, 6));
            page.addView(phone);
            page.addView(Ui.spacer(a, 14));

            page.addView(Ui.label(a, "City / town (optional)"));
            city = Ui.input(a, "e.g. Lagos", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            page.addView(Ui.spacer(a, 6));
            page.addView(city);
            page.addView(Ui.spacer(a, 18));

            page.addView(Ui.infoBox(a,
                    "LOCAL PROFILE — NOT VERIFIED",
                    "This profile is saved as an encrypted draft on this device. It is not a KYC "
                            + "submission and does not make you a verified IBOT user; verification "
                            + "workflows arrive in Phase 7.",
                    Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 20));

            page.addView(Ui.button(a, "Continue", true, v -> onContinue()), full());
            page.addView(Ui.spacer(a, 14));

            if (!loaded) {
                loaded = true;
                restoreDraft();
            }
            TextWatcher watcher = new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    saver.removeCallbacks(saveTask);
                    saver.postDelayed(saveTask, 500);
                }
            };
            displayName.addTextChangedListener(watcher);
            email.addTextChangedListener(watcher);
            phone.addTextChangedListener(watcher);
            city.addTextChangedListener(watcher);
            if (orgName != null) orgName.addTextChangedListener(watcher);
            if (contactName != null) contactName.addTextChangedListener(watcher);
            return Ui.scroll(a, page);
        }

        private String val(EditText e) {
            return e == null ? "" : e.getText().toString().trim();
        }

        private JSONObject buildProfile() throws Exception {
            JSONObject p = new JSONObject();
            p.put("account_type", type);
            p.put("display_name", val(displayName));
            p.put("organisation_name", "organisation".equals(type) ? val(orgName) : "");
            p.put("contact_name", "organisation".equals(type) ? val(contactName) : "");
            p.put("email", val(email));
            p.put("phone", val(phone));
            p.put("city", val(city));
            return p;
        }

        private void saveDraft() {
            try {
                String enc = Vault.encrypt(buildProfile().toString());
                a.app.prefs.edit().putString(App.KEY_PROFILE_DRAFT, enc).apply();
            } catch (Exception ignored) {
            }
        }

        private void restoreDraft() {
            String enc = a.app.prefs.getString(App.KEY_PROFILE_DRAFT, null);
            if (enc == null) {
                return;
            }
            try {
                JSONObject p = new JSONObject(Vault.decrypt(enc));
                if (!type.equals(p.optString("account_type"))) {
                    return;
                }
                displayName.setText(p.optString("display_name", ""));
                if (orgName != null) orgName.setText(p.optString("organisation_name", ""));
                if (contactName != null) contactName.setText(p.optString("contact_name", ""));
                email.setText(p.optString("email", ""));
                phone.setText(p.optString("phone", ""));
                city.setText(p.optString("city", ""));
            } catch (Exception ignored) {
            }
        }

        private void onContinue() {
            String name = val(displayName);
            if (name.isEmpty()) {
                Ui.toast(a, "Enter a display name");
                displayName.requestFocus();
                return;
            }
            if ("organisation".equals(type) && val(orgName).isEmpty()) {
                Ui.toast(a, "Enter the organisation name");
                orgName.requestFocus();
                return;
            }
            String mail = val(email);
            if (!mail.isEmpty() && (!mail.contains("@") || mail.startsWith("@") || mail.endsWith("@"))) {
                Ui.toast(a, "Enter a valid email address or leave it blank");
                email.requestFocus();
                return;
            }
            try {
                JSONObject profile = buildProfile();
                saveDraft();
                a.push(new CreatePinScreen(a, profile.toString()));
            } catch (Exception e) {
                Ui.toast(a, "Could not read the profile form");
            }
        }

        @Override
        public boolean onBack() {
            saveDraft();
            return false;
        }
    }

    // -------------------------------------------------------------- create PIN

    public static class CreatePinScreen extends Screen {
        private final String profileJson;

        public CreatePinScreen(MainActivity a, String profileJson) {
            super(a);
            this.profileJson = profileJson;
        }

        @Override
        public String title() {
            return "Create PIN";
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.addView(Ui.bold(a, "Set a 6-digit PIN", 24, Ui.TEXT));
            page.addView(Ui.spacer(a, 6));
            page.addView(Ui.text(a, "The PIN gates this wallet on this device. It is verified "
                    + "against a salted PBKDF2 hash and is never sent to the ledger.",
                    13.5f, Ui.MUTED));
            page.addView(Ui.spacer(a, 20));

            page.addView(Ui.label(a, "New PIN"));
            final EditText pin = pinField("• • • • • •");
            page.addView(Ui.spacer(a, 6));
            page.addView(pin);
            page.addView(Ui.spacer(a, 14));

            page.addView(Ui.label(a, "Confirm PIN"));
            final EditText confirm = pinField("Re-enter 6 digits");
            page.addView(Ui.spacer(a, 6));
            page.addView(confirm);
            page.addView(Ui.spacer(a, 18));

            page.addView(Ui.infoBox(a,
                    "NO RECOVERY IN PHASE 2",
                    "There is no seed export, recovery phrase or cloud backup yet. If you forget "
                            + "the PIN, reset the wallet or lose this device, the wallet cannot be "
                            + "restored — and its simulated IBT is lost. Export/recovery is planned "
                            + "for a later phase.",
                    Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 22));

            page.addView(Ui.button(a, "Create wallet", true, v -> {
                String p1 = pin.getText().toString();
                String p2 = confirm.getText().toString();
                if (!Vault.isPinFormatValid(p1)) {
                    Ui.toast(a, "PIN must be exactly 6 digits");
                    return;
                }
                if (!p1.equals(p2)) {
                    Ui.toast(a, "PINs do not match");
                    return;
                }
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) a.getSystemService(
                                android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(confirm.getWindowToken(), 0);
                }
                final android.app.AlertDialog progress = Ui.progress(a, "Creating your wallet");
                a.createNewWallet(profileJson, p1, (ok, message) -> {
                    try {
                        progress.dismiss();
                    } catch (Exception ignored) {
                    }
                    if (!ok) {
                        Ui.dialog(a, "Wallet not created",
                                "Something went wrong while creating the wallet:\n\n" + message,
                                "OK", null);
                        return;
                    }
                    if (message != null) {
                        Ui.dialog(a, "Saved on this device",
                                "The wallet is encrypted and ready on this device, but it could not "
                                        + "register on the ledger yet:\n\n" + message
                                        + "\n\nIt will register automatically the next time the "
                                        + "wallet can reach the ledger.",
                                "OK", null);
                    }
                });
            }), full());
            return Ui.scroll(a, page);
        }

        private EditText pinField(String hint) {
            EditText e = Ui.input(a, hint, InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
            e.setGravity(Gravity.CENTER);
            e.setTextSize(22);
            e.setLetterSpacing(0.35f);
            e.setImeOptions(EditorInfo.IME_ACTION_DONE);
            return e;
        }
    }

    // ------------------------------------------------------------------- lock

    public static class LockScreen extends Screen {
        private EditText pin;
        private TextView status;
        private TextView unlock;
        private final Handler ticker = new Handler(Looper.getMainLooper());
        private Runnable tick;

        public LockScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Unlock";
        }

        @Override
        public boolean showTopBar() {
            return false;
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            LinearLayout top = Ui.col(a);
            top.setGravity(Gravity.CENTER_HORIZONTAL);
            top.addView(Ui.spacer(a, 42));
            top.addView(logo(a, 64));
            top.addView(Ui.spacer(a, 18));
            TextView title = Ui.bold(a, "Welcome back", 26, Ui.TEXT);
            title.setGravity(Gravity.CENTER);
            top.addView(title);
            top.addView(Ui.spacer(a, 8));
            top.addView(Ui.chip(a, "WALLET LOCKED", Ui.AMBER, Ui.AMBER_BG));
            top.addView(Ui.spacer(a, 10));
            TextView hint = Ui.text(a, "Enter your 6-digit PIN to unlock this wallet",
                    13.5f, Ui.MUTED);
            hint.setGravity(Gravity.CENTER);
            top.addView(hint);
            page.addView(top);
            page.addView(Ui.spacer(a, 26));

            pin = Ui.input(a, "• • • • • •", InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            pin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
            pin.setGravity(Gravity.CENTER);
            pin.setTextSize(24);
            pin.setLetterSpacing(0.4f);
            pin.setImeOptions(EditorInfo.IME_ACTION_DONE);
            pin.setOnEditorActionListener((v, actionId, event) -> {
                attemptUnlock();
                return true;
            });
            page.addView(pin);
            page.addView(Ui.spacer(a, 10));

            status = Ui.text(a, "", 13, Ui.RED);
            status.setGravity(Gravity.CENTER);
            status.setMinHeight(Ui.dp(a, 22));
            page.addView(status);
            page.addView(Ui.spacer(a, 10));

            unlock = Ui.button(a, "Unlock", true, v -> attemptUnlock());
            page.addView(unlock, full());
            page.addView(Ui.spacer(a, 20));

            TextView reset = Ui.link(a, "Reset local wallet", v ->
                    Ui.dialog(a, "Reset local wallet?",
                            "This permanently erases the encrypted wallet, its Keystore key and "
                                    + "cached transactions on this device.\n\nPhase 2 has no export or "
                                    + "recovery, so its simulated IBT will be inaccessible. This cannot "
                                    + "be undone.",
                            "Reset", () -> a.deleteLocalWallet(), "Cancel", null));
            LinearLayout resetWrap = Ui.row(a);
            resetWrap.setGravity(Gravity.CENTER);
            resetWrap.addView(reset);
            page.addView(resetWrap);
            page.addView(Ui.spacer(a, 12));
            TextView foot = Ui.text(a, versionFooter(), 11.5f, Ui.MUTED);
            foot.setGravity(Gravity.CENTER);
            page.addView(foot);
            return Ui.scroll(a, page);
        }

        @Override
        public void onResume() {
            startTicker();
        }

        private void startTicker() {
            if (tick != null) {
                ticker.removeCallbacks(tick);
            }
            tick = new Runnable() {
                @Override
                public void run() {
                    long until = Vault.lockUntil(a.app.prefs);
                    if (until > System.currentTimeMillis()) {
                        long secs = (until - System.currentTimeMillis() + 999) / 1000;
                        if (status != null) {
                            status.setText("Too many attempts. Try again in " + secs + "s");
                        }
                        if (unlock != null) {
                            unlock.setAlpha(0.5f);
                            unlock.setEnabled(false);
                        }
                        ticker.postDelayed(this, 500);
                    } else {
                        if (unlock != null) {
                            unlock.setAlpha(1f);
                            unlock.setEnabled(true);
                        }
                        if (status != null && status.getText().toString().startsWith("Too many")) {
                            status.setText("");
                        }
                    }
                }
            };
            ticker.post(tick);
        }

        private void attemptUnlock() {
            if (pin == null) {
                return;
            }
            long until = Vault.lockUntil(a.app.prefs);
            if (until > System.currentTimeMillis()) {
                return;
            }
            String entered = pin.getText().toString();
            if (!Vault.isPinFormatValid(entered)) {
                status.setText("Enter all 6 digits");
                return;
            }
            status.setText("");
            unlock.setEnabled(false);
            unlock.setAlpha(0.6f);
            a.app.io.execute(() -> {
                boolean pinOk = Vault.verifyPin(a.app.prefs, entered);
                WalletSession s = null;
                String err = null;
                if (pinOk) {
                    try {
                        String blob = a.app.prefs.getString(Vault.PREF_VAULT_BLOB, null);
                        if (blob == null) {
                            err = "No wallet is stored on this device.";
                        } else {
                            s = WalletSession.fromJson(Vault.decrypt(blob));
                        }
                    } catch (Exception e) {
                        err = "The stored wallet could not be decrypted on this device. "
                                + (e.getMessage() == null ? "" : e.getMessage());
                    }
                }
                final boolean ok = pinOk;
                final WalletSession fs = s;
                final String ferr = err;
                final int remaining = Vault.remainingAttempts(a.app.prefs);
                final long lockUntil = Vault.lockUntil(a.app.prefs);
                a.app.main.post(() -> {
                    if (a.session != null || pin == null) {
                        return;
                    }
                    unlock.setEnabled(true);
                    unlock.setAlpha(1f);
                    if (fs != null) {
                        ticker.removeCallbacksAndMessages(null);
                        pin.setText("");
                        a.enterWallet(fs);
                        return;
                    }
                    pin.setText("");
                    if (ferr != null) {
                        status.setText(ferr);
                        Ui.dialog(a, "Wallet cannot be opened", ferr
                                + "\n\nYou can reset the local wallet and start over. Phase 2 has "
                                + "no recovery.", "Reset local wallet",
                                () -> a.deleteLocalWallet(), "Cancel", null);
                    } else if (ok) {
                        status.setText(ferr == null ? "Unlock failed" : ferr);
                    } else if (lockUntil > System.currentTimeMillis()) {
                        startTicker();
                    } else {
                        status.setText("Incorrect PIN · " + remaining + " attempt"
                                + (remaining == 1 ? "" : "s") + " left");
                    }
                });
            });
        }

        @Override
        public boolean onBack() {
            ticker.removeCallbacksAndMessages(null);
            return false;
        }
    }
}
