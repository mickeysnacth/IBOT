package com.ibot.wallet.ui;

import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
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
        return "IBOT Phase 3 · simulated IBT with no monetary value · v0.3.0";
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
                    "This is Phase 3 of IBOT. IBT balances are simulated development "
                            + "money with no monetary value and no exchange rate. No bank "
                            + "account, real card or real funds are connected.",
                    Ui.AMBER, Ui.AMBER_BG));
            page.addView(Ui.spacer(a, 12));

            LinearLayout card = Ui.card(a, null);
            card.addView(Ui.bold(a, "Self-custodial wallet", 15, Ui.TEXT));
            card.addView(Ui.spacer(a, 8));
            card.addView(Ui.text(a, "• Your Ed25519 wallet keys are generated on this device.\n"
                    + "• The seed is protected by a PIN-bound envelope and an AES-256-GCM Android Keystore key.\n"
                    + "• You sign in with your email, phone or wallet ID and a 6-digit PIN.\n"
                    + "• Every send requires biometric or PIN authorization before local signing.", 13.5f, Ui.MUTED));
            page.addView(card);
            page.addView(Ui.spacer(a, 12));

            page.addView(Ui.infoBox(a,
                    "PHASE 3 SCOPE",
                    "PIN-bound vault protection, keystore-backed per-transaction authorization "
                            + "(biometric where available, wallet PIN fallback), sending signed "
                            + "simulated IBT transfers, and reading the ledger. Recovery/export, "
                            + ".IBT envelopes, offline exchange and identity verification are later phases.",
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
                    + "stores with your wallet. You can only pick one type per wallet in Phase 3.",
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

            page.addView(Ui.label(a, "Email (used as sign-in ID)"));
            email = Ui.input(a, "name@example.com", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            page.addView(Ui.spacer(a, 6));
            page.addView(email);
            page.addView(Ui.spacer(a, 14));

            page.addView(Ui.label(a, "Phone (used as sign-in ID)"));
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
            page.addView(Ui.text(a, "The PIN encrypts the wallet vault on this device with a "
                    + "PIN-bound AES-256-GCM envelope (PBKDF2-HMAC-SHA256) layered over Android "
                    + "Keystore encryption. It is never sent to the ledger.",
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
                    "NO RECOVERY IN PHASE 3",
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

    // ------------------------------------------------------------------ login

    public static class LoginScreen extends Screen {
        private EditText identifier;
        private EditText pin;
        private TextView status;
        private TextView unlock;
        private TextView toggle;
        private boolean pinVisible = false;
        private boolean busy = false;
        private final Handler ticker = new Handler(Looper.getMainLooper());
        private Runnable tick;

        public LoginScreen(MainActivity a) {
            super(a);
        }

        @Override
        public String title() {
            return "Sign in";
        }

        @Override
        public boolean showTopBar() {
            return false;
        }

        @Override
        public View build() {
            LinearLayout page = Ui.page(a);
            page.setGravity(Gravity.CENTER_HORIZONTAL);
            page.addView(Ui.spacer(a, 28));
            page.addView(logo(a, 60));
            page.addView(Ui.spacer(a, 14));
            TextView brand = Ui.bold(a, "IBOT Wallet", 26, Ui.TEXT);
            brand.setGravity(Gravity.CENTER);
            page.addView(brand);
            page.addView(Ui.spacer(a, 4));
            TextView tag = Ui.text(a, "Trust the transaction, not the screenshot.", 13.5f, Ui.ACCENT);
            tag.setGravity(Gravity.CENTER);
            page.addView(tag);
            page.addView(Ui.spacer(a, 20));

            LinearLayout card = Ui.card(a, null);
            card.addView(Ui.bold(a, "Sign in", 20, Ui.TEXT));
            card.addView(Ui.spacer(a, 4));
            card.addView(Ui.text(a, "Enter the email, phone, name or wallet ID saved on this "
                    + "device, then your 6-digit PIN.", 12.5f, Ui.MUTED));
            card.addView(Ui.spacer(a, 16));

            card.addView(Ui.label(a, "Email, phone, name or wallet ID"));
            identifier = Ui.input(a, "name@example.com or ibt1…",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            identifier.setSingleLine(true);
            identifier.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            identifier.setText(a.app.prefs.getString(App.KEY_LOGIN_ID, ""));
            card.addView(Ui.spacer(a, 6));
            card.addView(identifier);
            card.addView(Ui.spacer(a, 14));

            card.addView(Ui.label(a, "6-digit PIN"));
            card.addView(Ui.spacer(a, 6));
            LinearLayout pinRow = Ui.row(a);
            pinRow.setBackground(Ui.round(Ui.PANEL2, Ui.dp(a, 12), Ui.LINE));
            pinRow.setPadding(Ui.dp(a, 6), Ui.dp(a, 2), Ui.dp(a, 4), Ui.dp(a, 2));
            pin = Ui.input(a, "• • • • • •", InputType.TYPE_CLASS_NUMBER);
            pin.setBackground(null);
            pin.setPadding(Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10));
            pin.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            pin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
            pin.setTextSize(19);
            pin.setLetterSpacing(0.3f);
            pin.setTransformationMethod(PasswordTransformationMethod.getInstance());
            pin.setImeOptions(EditorInfo.IME_ACTION_DONE);
            pin.setOnEditorActionListener((v, actionId, event) -> {
                attemptLogin();
                return true;
            });
            pinRow.addView(pin);
            toggle = Ui.text(a, "SHOW", 12, Ui.ACCENT);
            toggle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            toggle.setPadding(Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12));
            toggle.setClickable(true);
            toggle.setOnClickListener(v -> togglePinVisibility());
            pinRow.addView(toggle);
            card.addView(pinRow);
            card.addView(Ui.spacer(a, 8));

            status = Ui.text(a, "", 13, Ui.RED);
            status.setMinHeight(Ui.dp(a, 20));
            card.addView(status);
            card.addView(Ui.spacer(a, 6));

            unlock = Ui.button(a, "Sign in", true, v -> attemptLogin());
            card.addView(unlock, full());
            card.addView(Ui.spacer(a, 4));

            LinearLayout forgotWrap = Ui.row(a);
            forgotWrap.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            TextView forgot = Ui.link(a, "Forgot PIN?", v -> showForgotPin());
            forgotWrap.addView(forgot);
            card.addView(forgotWrap);
            page.addView(card);
            page.addView(Ui.spacer(a, 14));

            LinearLayout newWrap = Ui.row(a);
            newWrap.setGravity(Gravity.CENTER);
            newWrap.addView(Ui.text(a, "New to IBOT? ", 13, Ui.MUTED));
            newWrap.addView(Ui.link(a, "Create a wallet", v -> confirmNewWallet()));
            page.addView(newWrap);
            page.addView(Ui.spacer(a, 14));

            TextView security = Ui.text(a, "PIN-bound vault encryption + Android Keystore\n"
                    + "Your PIN is never sent to the ledger. Sends require biometric or PIN "
                    + "authorization on this device.", 11.5f, Ui.MUTED);
            security.setGravity(Gravity.CENTER);
            security.setLineSpacing(Ui.dp(a, 3), 1f);
            page.addView(security);
            page.addView(Ui.spacer(a, 12));
            TextView foot = Ui.text(a, versionFooter(), 11.5f, Ui.MUTED);
            foot.setGravity(Gravity.CENTER);
            page.addView(foot);
            return Ui.scroll(a, page);
        }

        private void togglePinVisibility() {
            pinVisible = !pinVisible;
            pin.setTransformationMethod(pinVisible ? null
                    : PasswordTransformationMethod.getInstance());
            toggle.setText(pinVisible ? "HIDE" : "SHOW");
            if (pin.getText() != null) {
                pin.setSelection(pin.getText().length());
            }
        }

        private void showForgotPin() {
            Ui.dialog(a, "Forgot PIN?",
                    "There is no PIN recovery in Phase 3. Resetting the local wallet permanently "
                            + "erases the encrypted wallet, its Keystore keys and cached transactions "
                            + "on this device, and its simulated IBT becomes inaccessible. This cannot "
                            + "be undone.",
                    "Reset wallet", () -> {
                        ticker.removeCallbacksAndMessages(null);
                        a.deleteLocalWallet();
                    }, "Cancel", null);
        }

        private void confirmNewWallet() {
            Ui.dialog(a, "Replace this local wallet?",
                    "Creating a new wallet erases the existing wallet on this device, including its "
                            + "encrypted seed, PIN and cached history. Phase 3 has no backup or recovery, "
                            + "so the current simulated IBT would be inaccessible.",
                    "Erase & continue", () -> {
                        ticker.removeCallbacksAndMessages(null);
                        a.deleteLocalWallet();
                        a.push(new AccountTypeScreen(a));
                    }, "Cancel", null);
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
                            unlock.setText("Sign in");
                        }
                        ticker.postDelayed(this, 500);
                    } else {
                        if (unlock != null && !busy) {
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

        private void attemptLogin() {
            if (pin == null || identifier == null || busy) {
                return;
            }
            if (Vault.lockUntil(a.app.prefs) > System.currentTimeMillis()) {
                startTicker();
                return;
            }
            String idText = identifier.getText().toString().trim();
            if (idText.isEmpty()) {
                status.setText("Enter your email, phone, name or wallet ID");
                identifier.requestFocus();
                return;
            }
            String entered = pin.getText().toString();
            if (!Vault.isPinFormatValid(entered)) {
                status.setText("Enter all 6 digits");
                pin.requestFocus();
                return;
            }
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) a.getSystemService(
                                android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(pin.getWindowToken(), 0);
                }
            } catch (Exception ignored) {
            }
            status.setText("");
            busy = true;
            unlock.setEnabled(false);
            unlock.setAlpha(0.6f);
            unlock.setText("Signing in…");
            a.app.io.execute(() -> {
                boolean pinOk = false;
                WalletSession s = null;
                String err = null;
                boolean corrupt = false;
                boolean lockedNow = false;
                boolean idOk = false;
                try {
                    String json = Vault.openWallet(a.app.prefs, entered);
                    pinOk = true;
                    WalletSession candidate = WalletSession.fromJson(json);
                    idOk = candidate.identifierMatches(idText);
                    if (idOk) {
                        s = candidate;
                    } else {
                        err = "That email, phone, name or wallet ID does not match the "
                                + "wallet saved on this device.";
                    }
                } catch (Vault.LockedException e) {
                    lockedNow = true;
                } catch (Vault.BadPinException e) {
                    lockedNow = e.lockUntilMillis > System.currentTimeMillis();
                } catch (Vault.CorruptException e) {
                    corrupt = true;
                    err = e.getMessage();
                } catch (Exception e) {
                    corrupt = true;
                    err = "The stored wallet could not be opened on this device. "
                            + (e.getMessage() == null ? "" : e.getMessage());
                }
                final boolean fPinOk = pinOk;
                final WalletSession fs = s;
                final String ferr = err;
                final boolean fCorrupt = corrupt;
                final boolean fLockedNow = lockedNow;
                final boolean fIdOk = idOk;
                final String typedId = idText;
                final int remaining = Vault.remainingAttempts(a.app.prefs);
                final long lockUntil = Vault.lockUntil(a.app.prefs);
                a.app.main.post(() -> {
                    busy = false;
                    if (unlock != null) {
                        unlock.setText("Sign in");
                        unlock.setAlpha(lockUntil > System.currentTimeMillis() ? 0.5f : 1f);
                        unlock.setEnabled(lockUntil <= System.currentTimeMillis());
                    }
                    if (a.session != null || pin == null) {
                        return;
                    }
                    if (fs != null) {
                        ticker.removeCallbacksAndMessages(null);
                        pin.setText("");
                        try {
                            if (a.app.prefs.getString(App.KEY_LOGIN_ID, "").isEmpty()) {
                                a.app.prefs.edit()
                                        .putString(App.KEY_LOGIN_ID, typedId)
                                        .apply();
                            }
                        } catch (Exception ignored) {
                        }
                        a.enterWallet(fs);
                        return;
                    }
                    pin.setText("");
                    if (fPinOk && !fIdOk) {
                        status.setText("Identifier does not match this wallet");
                    } else if (fCorrupt) {
                        status.setText(ferr == null ? "Wallet cannot be opened" : ferr);
                        Ui.dialog(a, "Wallet cannot be opened", (ferr == null
                                ? "The stored wallet could not be decrypted on this device."
                                : ferr)
                                + "\n\nYou can reset the local wallet and start over. Phase 3 has "
                                + "no recovery.", "Reset local wallet",
                                () -> a.deleteLocalWallet(), "Cancel", null);
                    } else if (fLockedNow || lockUntil > System.currentTimeMillis()) {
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
