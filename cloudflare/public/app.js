const state = {
  user: null,
  initializing: true,
};

let flashMessage = null;
let signingOut = false;

const main = document.getElementById("main");

const APK_URL =
  "https://github.com/mickeysnacth/IBOT/releases/latest/download/IBOT-Wallet-phase2-debug.apk";
const REPO_URL = "https://github.com/mickeysnacth/IBOT";

function esc(value) {
  return String(value == null ? "" : value).replace(/[&<>"']/g, (ch) => {
    switch (ch) {
      case "&":
        return "&amp;";
      case "<":
        return "&lt;";
      case ">":
        return "&gt;";
      case '"':
        return "&quot;";
      case "'":
        return "&#39;";
      default:
        return ch;
    }
  });
}

function formatDate(iso) {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "—";
  try {
    return new Intl.DateTimeFormat(undefined, {
      year: "numeric",
      month: "short",
      day: "numeric",
    }).format(date);
  } catch {
    return date.toISOString().slice(0, 10);
  }
}

function firstName(name) {
  const trimmed = String(name || "").trim();
  if (!trimmed) return "there";
  return trimmed.split(/\s+/)[0];
}

async function api(path, options = {}) {
  const headers = new Headers(options.headers || {});
  headers.set("Accept", "application/json");
  let body = options.body;
  if (body && typeof body !== "string" && !(body instanceof FormData)) {
    headers.set("Content-Type", "application/json");
    body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch(path, {
      method: options.method || "GET",
      headers,
      body,
      credentials: "same-origin",
    });
  } catch {
    const error = new Error("Network error. Check your connection and try again.");
    error.code = "NETWORK_ERROR";
    throw error;
  }
  let data = null;
  try {
    data = await response.json();
  } catch {
    data = null;
  }
  if (!response.ok) {
    const detail = data && data.error ? data.error : null;
    const error = new Error(detail && detail.message ? detail.message : "Something went wrong. Please try again.");
    error.code = detail && detail.code ? detail.code : "ERROR";
    error.status = response.status;
    throw error;
  }
  return data;
}

function routePath() {
  return location.pathname.replace(/\/+$/, "") || "/";
}

function safeNext(value) {
  if (typeof value !== "string") return "/account";
  if (!value.startsWith("/") || value.startsWith("//") || value.includes("\\")) {
    return "/account";
  }
  return value;
}

function navigate(path, options = {}) {
  if (options.replace) {
    history.replaceState({}, "", path);
  } else {
    history.pushState({}, "", path);
  }
  render();
  window.scrollTo(0, 0);
  if (main) main.focus({ preventScroll: true });
}

function scrollToHash() {
  if (!location.hash) return;
  const id = location.hash.slice(1);
  if (!id) return;
  const el = document.getElementById(id);
  if (el) {
    requestAnimationFrame(() => el.scrollIntoView({ behavior: "smooth", block: "start" }));
  }
}

function renderNav() {
  const nav = document.getElementById("nav");
  if (!nav) return;
  const links = `
    <a class="nav-link" href="/#how">How it works</a>
    <a class="nav-link" href="/#security">Security</a>
    <a class="nav-link" href="/#roadmap">Roadmap</a>
    <a class="nav-link" href="${APK_URL}" rel="noopener noreferrer">Download</a>`;
  if (state.user) {
    nav.innerHTML = `${links}
      <a class="nav-pill" href="/account" data-link>Account</a>
      <button type="button" class="nav-signout" id="nav-signout">Sign out</button>`;
  } else {
    nav.innerHTML = `${links}
      <a href="/login" data-link>Sign in</a>
      <a class="nav-cta" href="/signup" data-link>Create account</a>`;
  }
}

function showAlert(el, message, kind = "error") {
  if (!el) return;
  el.className = `alert alert-${kind}`;
  el.textContent = message;
  el.hidden = false;
}

function hideAlert(el) {
  if (!el) return;
  el.hidden = true;
  el.textContent = "";
}

function setBusy(button, busy, label) {
  if (!button) return;
  if (busy) {
    if (!button.dataset.idleLabel) button.dataset.idleLabel = button.textContent;
    button.disabled = true;
    button.textContent = label;
  } else {
    button.disabled = false;
    button.textContent = label || button.dataset.idleLabel || button.textContent;
  }
}

function togglePassword(button) {
  const targetId = button.getAttribute("data-target");
  const input = targetId ? document.getElementById(targetId) : null;
  if (!input) return;
  const show = input.type === "password";
  input.type = show ? "text" : "password";
  button.textContent = show ? "Hide" : "Show";
  button.setAttribute("aria-label", show ? "Hide password" : "Show password");
  button.setAttribute("aria-pressed", show ? "true" : "false");
  input.focus({ preventScroll: true });
}

function loadingView() {
  return `
    <section class="dashboard" aria-live="polite">
      <span class="eyebrow">LOADING</span>
      <h1>Opening IBOT</h1>
      <p class="muted">Checking your session securely…</p>
    </section>`;
}

function homeView() {
  const primaryCta = state.user
    ? `<a class="btn btn-primary" href="/account" data-link>Open your account</a>`
    : `<a class="btn btn-primary" href="/signup" data-link>Create free account</a>`;
  return `
    <section class="hero">
      <div class="hero-copy">
        <span class="eyebrow">Phase 3 · Simulated IBT</span>
        <h1>Trust the transaction, <span>not the screenshot.</span></h1>
        <p class="lead">IBOT is a self-custodial wallet and transparent ledger for simulated IBT — built around locally signed transfers, an open verification model and a fixed supply of 21 million IBT.</p>
        <div class="hero-actions">
          ${primaryCta}
          <a class="btn btn-ghost" href="${APK_URL}" rel="noopener noreferrer">Download Android APK</a>
        </div>
        <p class="hint">Website accounts save your email and a salted password hash on Cloudflare. IBT balances remain simulated development money with no monetary value.</p>
      </div>
      <div class="hero-card" aria-hidden="true">
        <div class="wallet-top">
          <div>
            <div class="wallet-label">Wallet balance</div>
            <div class="wallet-balance">0.00000000 <small>IBT</small></div>
          </div>
          <span class="chip">Simulated</span>
        </div>
        <div class="wallet-address">ibt1q9x4m2k7c5d8p3w6n1v0s9h2j4f7g8t5y6</div>
        <div class="wallet-rows">
          <div class="wallet-row"><span>Signing</span><span>Ed25519 · local</span></div>
          <div class="wallet-row"><span>Vault</span><span>PIN-bound + Keystore</span></div>
          <div class="wallet-row"><span>Supply cap</span><span>21,000,000 IBT</span></div>
        </div>
        <p class="wallet-note">Illustration only — balances and addresses on the live Android app are generated on your device.</p>
      </div>
    </section>

    <section class="stats" aria-label="Protocol facts">
      <div class="stat"><strong>21,000,000</strong><span>Fixed IBT supply</span></div>
      <div class="stat"><strong>Ed25519</strong><span>Locally signed transfers</span></div>
      <div class="stat"><strong>AES-256-GCM</strong><span>Android Keystore vault</span></div>
      <div class="stat"><strong>8 decimals</strong><span>Integer-only accounting</span></div>
    </section>

    <section class="section" id="how">
      <div class="section-head">
        <span class="eyebrow">How it works</span>
        <h2>A payment you can verify, not just a receipt you trust.</h2>
        <p>IBOT separates the wallet from the ledger. Keys stay on the user's device; the ledger records signed transactions and anyone can verify its integrity.</p>
      </div>
      <div class="steps">
        <article class="step">
          <span class="step-num">01</span>
          <h3>Create a wallet</h3>
          <p>An Ed25519 keypair is generated on the Android device. The seed is protected by a PIN-bound AES-256-GCM envelope over an Android Keystore key.</p>
        </article>
        <article class="step">
          <span class="step-num">02</span>
          <h3>Sign locally</h3>
          <p>Every transfer requires fresh biometric or PIN authorization, then is built and signed locally. The private seed never leaves the wallet.</p>
        </article>
        <article class="step">
          <span class="step-num">03</span>
          <h3>Submit to the ledger</h3>
          <p>The ledger checks the signature, nonce, balance and supply rules before settling the transfer.</p>
        </article>
        <article class="step">
          <span class="step-num">04</span>
          <h3>Verify independently</h3>
          <p>Ledger integrity can be checked from the audit chain. Later phases add encrypted .IBT envelopes and offline exchange.</p>
        </article>
      </div>
    </section>

    <section class="section" id="security">
      <div class="section-head">
        <span class="eyebrow">Security &amp; honest limits</span>
        <h2>Clear about what is protected — and what is not yet built.</h2>
        <p>Phase 3 is working development software, not a finished bank. These are the safeguards and the limits you should know.</p>
      </div>
      <div class="split">
        <article class="panel">
          <h3>What is in place</h3>
          <ul class="list">
            <li><strong>Wallet keys:</strong> generated on-device and protected by a PIN-bound PBKDF2 210k + AES-256-GCM envelope over a non-exportable Android Keystore key.</li>
            <li><strong>Local access:</strong> a 6-digit PIN is cryptographically required to unwrap the vault; attempts are rate-limited.</li>
            <li><strong>Per-transaction auth:</strong> sends require biometric authorization using a Keystore EC key on Android 11+ (or explicit PIN confirmation as fallback).</li>
            <li><strong>Website passwords:</strong> stored only as salted <strong>PBKDF2-SHA256</strong> hashes (100,000 iterations) in Cloudflare D1. Plaintext passwords are never stored or logged.</li>
            <li><strong>Website sessions:</strong> random session tokens are hashed in D1 and sent in <strong>HttpOnly, Secure, SameSite=Lax</strong> cookies.</li>
            <li><strong>Sign-in protection:</strong> repeated failed logins trigger a temporary lockout; password changes revoke other sessions.</li>
          </ul>
        </article>
        <div class="panel">
          <div class="info-box"><strong>Simulated money only.</strong> No IBT here is real money, and nothing on this site connects to a bank, card or payment provider.</div>
          <ul class="list">
            <li><strong>No recovery yet:</strong> Phase 3 has no seed export, recovery phrase or cloud backup for the Android wallet.</li>
            <li><strong>Separate accounts:</strong> this website account is not yet linked to an on-device wallet or ledger balance.</li>
            <li><strong>No email reset yet:</strong> password reset by email is not implemented. Change your password while signed in.</li>
            <li><strong>Later phases:</strong> verification, directory, admin portal, .IBT envelopes and offline transports are planned, not built.</li>
          </ul>
        </div>
      </div>
    </section>

    <section class="section" id="roadmap">
      <div class="section-head">
        <span class="eyebrow">Roadmap</span>
        <h2>Ten phases, built in the open.</h2>
        <p>Phase 1 delivered the ledger and protocol. Phase 2 added the Android wallet and this Cloudflare-hosted website. Phase 3 adds PIN-bound vault protection and per-transaction Keystore/biometric authorization.</p>
      </div>
      <div class="roadmap">
        <div class="road-item"><span class="road-phase">Phase 1</span><span class="road-title">Architecture, threat model, schema, monetary protocol &amp; reference ledger</span><span class="road-status done">Done</span></div>
        <div class="road-item"><span class="road-phase">Phase 2</span><span class="road-title">Android wallet using simulated IBT + Cloudflare website &amp; accounts</span><span class="road-status done">Done</span></div>
        <div class="road-item"><span class="road-phase">Phase 3</span><span class="road-title">PIN-bound vault envelope + per-transaction biometric/Keystore authorization</span><span class="road-status done">Done</span></div>
        <div class="road-item"><span class="road-phase">Phase 4</span><span class="road-title">Encrypted .IBT payment envelope generate / read UI + codec</span><span class="road-status current">Next</span></div>
        <div class="road-item"><span class="road-phase">Phase 5</span><span class="road-title">Receipt redemption, reservation / claim settlement, duplicate-spend controls</span><span class="road-status">Planned</span></div>
        <div class="road-item"><span class="road-phase">Phase 6</span><span class="road-title">Offline Bluetooth / NFC / QR exchange, limits and conflict resolution</span><span class="road-status">Planned</span></div>
        <div class="road-item"><span class="road-phase">Phase 7</span><span class="road-title">Verified individual &amp; organisation directory and verification workflow</span><span class="road-status">Planned</span></div>
        <div class="road-item"><span class="road-phase">Phase 8</span><span class="road-title">Administrator &amp; compliance portal with RBAC and audited actions</span><span class="road-status">Planned</span></div>
        <div class="road-item"><span class="road-phase">Phase 9</span><span class="road-title">Payment provider integrations with idempotent authoritative settlement</span><span class="road-status">Planned</span></div>
        <div class="road-item"><span class="road-phase">Phase 10</span><span class="road-title">Independent security testing and legal / compliance review</span><span class="road-status">Planned</span></div>
      </div>
    </section>

    <section class="section" id="download">
      <div class="download-panel">
        <div>
          <span class="eyebrow">Android wallet · Phase 3</span>
          <h2>Carry the simulated wallet on your phone.</h2>
          <p>The debug APK signs transfers locally, protects the seed with a PIN-bound envelope and Android Keystore, and requires biometric or PIN authorization per send. Source code is public on GitHub.</p>
        </div>
        <div class="download-actions">
          <a class="btn btn-primary" href="${APK_URL}" rel="noopener noreferrer">Download APK</a>
          <a class="btn btn-ghost" href="${REPO_URL}" rel="noopener noreferrer">View on GitHub</a>
        </div>
      </div>
    </section>`;
}

function authAside() {
  return `
    <aside class="auth-aside">
      <div>
        <span class="eyebrow">IBOT website account</span>
        <h1>One secure login for the IBOT website.</h1>
        <p>Your account stores your name, email and a salted password hash on Cloudflare. It is separate from the self-custodial Android wallet, which keeps its keys on your device.</p>
        <ul class="list">
          <li><strong>Salted PBKDF2-SHA256</strong> password hashing — no plaintext passwords stored.</li>
          <li><strong>HttpOnly, Secure cookies</strong> for sessions, with throttled sign-in attempts.</li>
          <li><strong>Change password</strong> anytime from your dashboard; other sessions are signed out.</li>
        </ul>
      </div>
      <div class="info-box"><strong>Simulated money only.</strong> IBOT is Phase 3 development software. IBT has no monetary value and this account is not a bank account.</div>
    </aside>`;
}

function loginView() {
  const next = safeNext(new URLSearchParams(location.search).get("next"));
  return `
    <section class="auth-shell">
      ${authAside()}
      <div class="auth-card">
        <span class="eyebrow">Welcome back</span>
        <h2>Sign in to IBOT</h2>
        <p>Use the email and password for your IBOT website account.</p>
        <div id="login-error" class="alert alert-error" role="alert" hidden></div>
        <div id="forgot-note" class="alert alert-notice" role="status" hidden>
          Email password reset is not available yet in Phase 3. You can still change your password from the dashboard if you are signed in, or create a new account with another email.
        </div>
        <form id="login-form" novalidate>
          <label for="login-email">Email address</label>
          <input id="login-email" name="email" type="email" autocomplete="email" inputmode="email" placeholder="you@example.com" required>
          <label for="login-password">Password</label>
          <div class="password-field">
            <input id="login-password" name="password" type="password" autocomplete="current-password" placeholder="Your password" required>
            <button type="button" class="pw-toggle" data-target="login-password" aria-label="Show password" aria-pressed="false">Show</button>
          </div>
          <div class="form-row">
            <label class="check" for="login-remember">
              <input id="login-remember" name="remember" type="checkbox">
              <span>Keep me signed in for 30 days</span>
            </label>
            <button type="button" class="linklike" id="forgot-password">Forgot password?</button>
          </div>
          <button type="submit" class="btn btn-primary btn-block" id="login-submit">Sign in</button>
        </form>
        <p class="auth-switch">New to IBOT? <a href="/signup" data-link>Create an account</a></p>
        <p class="security-note">Passwords are salted and hashed before storage. Your password is never sent to us in plaintext logs or stored as plaintext.</p>
        <input type="hidden" id="login-next" value="${esc(next)}">
      </div>
    </section>`;
}

function signupView() {
  return `
    <section class="auth-shell">
      ${authAside()}
      <div class="auth-card">
        <span class="eyebrow">Get started</span>
        <h2>Create your IBOT account</h2>
        <p>Save your login details on Cloudflare. You will be signed in automatically after creating the account.</p>
        <div id="signup-error" class="alert alert-error" role="alert" hidden></div>
        <form id="signup-form" novalidate>
          <label for="signup-name">Full name</label>
          <input id="signup-name" name="name" type="text" autocomplete="name" placeholder="e.g. Ada Okafor" maxlength="80" required>
          <label for="signup-email">Email address</label>
          <input id="signup-email" name="email" type="email" autocomplete="email" inputmode="email" placeholder="you@example.com" required>
          <label for="signup-password">Password</label>
          <div class="password-field">
            <input id="signup-password" name="password" type="password" autocomplete="new-password" placeholder="At least 8 characters" required>
            <button type="button" class="pw-toggle" data-target="signup-password" aria-label="Show password" aria-pressed="false">Show</button>
          </div>
          <p class="pw-rules">Use 8–128 characters, including at least one letter and one number.</p>
          <label for="signup-confirm">Confirm password</label>
          <div class="password-field">
            <input id="signup-confirm" name="confirm" type="password" autocomplete="new-password" placeholder="Repeat your password" required>
            <button type="button" class="pw-toggle" data-target="signup-confirm" aria-label="Show password" aria-pressed="false">Show</button>
          </div>
          <div class="form-row"></div>
          <button type="submit" class="btn btn-primary btn-block" id="signup-submit">Create account</button>
        </form>
        <p class="auth-switch">Already have an account? <a href="/login" data-link>Sign in</a></p>
        <p class="security-note">By creating an account you agree that IBT is simulated and carries no monetary value. Phase 3 has no email password reset.</p>
      </div>
    </section>`;
}

function accountView() {
  const user = state.user;
  const flash = flashMessage;
  flashMessage = null;
  return `
    <section class="dashboard">
      <div class="dash-head">
        <div>
          <span class="eyebrow">Account dashboard</span>
          <h1>Hello, ${esc(firstName(user.name))}</h1>
          <p>Signed in as ${esc(user.email)} · <span class="chip">Secure session</span></p>
        </div>
        <button type="button" class="btn btn-ghost" data-action="signout">Sign out</button>
      </div>
      ${flash ? `<div class="alert alert-success" role="status">${esc(flash)}</div>` : ""}
      <div class="dash-grid dash-grid-tight">
        <article class="panel">
          <h3>Profile</h3>
          <p>Your saved IBOT website account details.</p>
          <dl class="profile-list">
            <div class="profile-row"><dt>Name</dt><dd>${esc(user.name)}</dd></div>
            <div class="profile-row"><dt>Email</dt><dd>${esc(user.email)}</dd></div>
            <div class="profile-row"><dt>Account ID</dt><dd class="mono">${esc(user.id)}</dd></div>
            <div class="profile-row"><dt>Member since</dt><dd>${esc(formatDate(user.created_at))}</dd></div>
            <div class="profile-row"><dt>Password updated</dt><dd id="pw-updated">${esc(formatDate(user.password_changed_at))}</dd></div>
            <div class="profile-row"><dt>Status</dt><dd><span class="chip">Active</span></dd></div>
          </dl>
        </article>
        <article class="panel">
          <h3>Password &amp; security</h3>
          <p>Your password is stored as a salted PBKDF2-SHA256 hash in Cloudflare D1 — never plaintext. Updating it signs out your other sessions.</p>
          <div id="pw-error" class="alert alert-error" role="alert" hidden></div>
          <div id="pw-success" class="alert alert-success" role="status" hidden></div>
          <form id="pw-form" novalidate>
            <label for="pw-current">Current password</label>
            <div class="password-field">
              <input id="pw-current" name="current_password" type="password" autocomplete="current-password" placeholder="Your current password" required>
              <button type="button" class="pw-toggle" data-target="pw-current" aria-label="Show password" aria-pressed="false">Show</button>
            </div>
            <label for="pw-new">New password</label>
            <div class="password-field">
              <input id="pw-new" name="new_password" type="password" autocomplete="new-password" placeholder="At least 8 characters" required>
              <button type="button" class="pw-toggle" data-target="pw-new" aria-label="Show password" aria-pressed="false">Show</button>
            </div>
            <p class="pw-rules">Use 8–128 characters, including at least one letter and one number.</p>
            <label for="pw-confirm">Confirm new password</label>
            <div class="password-field">
              <input id="pw-confirm" name="confirm_password" type="password" autocomplete="new-password" placeholder="Repeat the new password" required>
              <button type="button" class="pw-toggle" data-target="pw-confirm" aria-label="Show password" aria-pressed="false">Show</button>
            </div>
            <div class="form-row"></div>
            <button type="submit" class="btn btn-primary btn-block" id="pw-submit">Update password</button>
          </form>
          <p class="security-note">No email password reset yet. Change your password here while signed in and keep it somewhere safe.</p>
        </article>
      </div>
      <div class="panel dash-cta">
        <div>
          <h3>Android wallet</h3>
          <p>The Phase 3 Android wallet keeps its Ed25519 keys on your device with PIN-bound vault protection and per-send biometric or PIN authorization. Website accounts and wallet keys are not linked yet.</p>
        </div>
        <a class="btn btn-ghost" href="${APK_URL}" rel="noopener noreferrer">Download APK</a>
      </div>
    </section>`;
}

function notFoundView() {
  return `
    <section class="dashboard">
      <span class="eyebrow">404</span>
      <h1>Page not found</h1>
      <p class="muted">That page does not exist on IBOT. Try the home page or your account dashboard.</p>
      <div class="hero-actions notfound-actions">
        <a class="btn btn-primary" href="/" data-link>Back to home</a>
        <a class="btn btn-ghost" href="/account" data-link>Account</a>
      </div>
    </section>`;
}

function bindLogin() {
  const form = document.getElementById("login-form");
  if (!form) return;
  const errorEl = document.getElementById("login-error");
  const submit = document.getElementById("login-submit");
  const forgot = document.getElementById("forgot-password");
  const note = document.getElementById("forgot-note");
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    hideAlert(errorEl);
    const email = document.getElementById("login-email").value.trim();
    const password = document.getElementById("login-password").value;
    const remember = document.getElementById("login-remember").checked;
    if (!email || !password) {
      showAlert(errorEl, "Enter your email and password.");
      return;
    }
    setBusy(submit, true, "Signing in…");
    try {
      const data = await api("/api/auth/login", {
        method: "POST",
        body: { email, password, remember },
      });
      state.user = data.user;
      flashMessage = `Welcome back, ${firstName(data.user.name)}.`;
      renderNav();
      const next = safeNext(document.getElementById("login-next").value);
      navigate(next, { replace: true });
    } catch (error) {
      showAlert(errorEl, error.message);
      setBusy(submit, false, "Sign in");
    }
  });
  if (forgot && note) {
    forgot.addEventListener("click", () => {
      note.hidden = !note.hidden;
    });
  }
}

function bindSignup() {
  const form = document.getElementById("signup-form");
  if (!form) return;
  const errorEl = document.getElementById("signup-error");
  const submit = document.getElementById("signup-submit");
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    hideAlert(errorEl);
    const name = document.getElementById("signup-name").value.trim();
    const email = document.getElementById("signup-email").value.trim();
    const password = document.getElementById("signup-password").value;
    const confirm = document.getElementById("signup-confirm").value;
    if (name.length < 2) {
      showAlert(errorEl, "Enter your full name (at least 2 characters).");
      return;
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      showAlert(errorEl, "Enter a valid email address.");
      return;
    }
    if (password.length < 8) {
      showAlert(errorEl, "Password must be at least 8 characters.");
      return;
    }
    if (password.length > 128) {
      showAlert(errorEl, "Password must be 128 characters or fewer.");
      return;
    }
    if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
      showAlert(errorEl, "Password must include at least one letter and one number.");
      return;
    }
    if (password !== confirm) {
      showAlert(errorEl, "Passwords do not match.");
      return;
    }
    setBusy(submit, true, "Creating account…");
    try {
      const data = await api("/api/auth/signup", {
        method: "POST",
        body: { name, email, password },
      });
      state.user = data.user;
      flashMessage = "Your account was created and you are now signed in.";
      renderNav();
      navigate("/account", { replace: true });
    } catch (error) {
      showAlert(errorEl, error.message);
      setBusy(submit, false, "Create account");
    }
  });
}

function bindAccount() {
  const form = document.getElementById("pw-form");
  if (!form) return;
  const errorEl = document.getElementById("pw-error");
  const successEl = document.getElementById("pw-success");
  const submit = document.getElementById("pw-submit");
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    hideAlert(errorEl);
    hideAlert(successEl);
    const current = document.getElementById("pw-current").value;
    const next = document.getElementById("pw-new").value;
    const confirm = document.getElementById("pw-confirm").value;
    if (!current) {
      showAlert(errorEl, "Enter your current password.");
      return;
    }
    if (next.length < 8 || next.length > 128) {
      showAlert(errorEl, "New password must be 8–128 characters.");
      return;
    }
    if (!/[A-Za-z]/.test(next) || !/[0-9]/.test(next)) {
      showAlert(errorEl, "New password must include at least one letter and one number.");
      return;
    }
    if (next !== confirm) {
      showAlert(errorEl, "New passwords do not match.");
      return;
    }
    if (next === current) {
      showAlert(errorEl, "Choose a new password that is different from the current one.");
      return;
    }
    setBusy(submit, true, "Updating…");
    try {
      const data = await api("/api/auth/change-password", {
        method: "POST",
        body: { current_password: current, new_password: next },
      });
      state.user = data.user;
      showAlert(successEl, "Password updated. Your other sessions have been signed out.", "success");
      form.reset();
      const updated = document.getElementById("pw-updated");
      if (updated) updated.textContent = formatDate(data.user.password_changed_at);
    } catch (error) {
      if (error.code === "UNAUTHENTICATED") {
        state.user = null;
        renderNav();
        navigate("/login?next=/account", { replace: true });
        return;
      }
      showAlert(errorEl, error.message);
    } finally {
      setBusy(submit, false, "Update password");
    }
  });
}

async function signOut() {
  if (signingOut) return;
  signingOut = true;
  try {
    await api("/api/auth/logout", { method: "POST", body: {} });
  } catch {
    // Clear local UI even if the network request fails.
  } finally {
    signingOut = false;
    state.user = null;
    flashMessage = null;
    renderNav();
    navigate("/", { replace: true });
  }
}

function render() {
  if (!main) return;
  if (state.initializing) {
    main.innerHTML = loadingView();
    return;
  }
  renderNav();
  const path = routePath();

  if (path === "/account") {
    if (!state.user) {
      history.replaceState({}, "", "/login?next=" + encodeURIComponent("/account"));
      location.hash = "";
      main.innerHTML = loginView();
      bindLogin();
      return;
    }
    main.innerHTML = accountView();
    bindAccount();
    document.title = "Account · IBOT";
    return;
  }

  if (path === "/login" || path === "/signup") {
    if (state.user) {
      history.replaceState({}, "", "/account");
      main.innerHTML = accountView();
      bindAccount();
      document.title = "Account · IBOT";
      return;
    }
    main.innerHTML = path === "/login" ? loginView() : signupView();
    if (path === "/login") {
      document.title = "Sign in · IBOT";
      bindLogin();
    } else {
      document.title = "Create account · IBOT";
      bindSignup();
    }
    return;
  }

  if (path === "/") {
    main.innerHTML = homeView();
    document.title = "IBOT — Trust the transaction, not the screenshot";
    scrollToHash();
    return;
  }

  main.innerHTML = notFoundView();
  document.title = "Page not found · IBOT";
}

document.addEventListener("click", (event) => {
  const link = event.target.closest("a[data-link]");
  if (
    link &&
    !event.defaultPrevented &&
    event.button === 0 &&
    !event.metaKey &&
    !event.ctrlKey &&
    !event.shiftKey &&
    !event.altKey
  ) {
    event.preventDefault();
    const href = link.getAttribute("href");
    if (href) navigate(href);
    return;
  }
  const signout = event.target.closest("#nav-signout, [data-action='signout']");
  if (signout) {
    event.preventDefault();
    signOut();
    return;
  }
  const toggle = event.target.closest(".pw-toggle");
  if (toggle) {
    togglePassword(toggle);
  }
});

window.addEventListener("popstate", render);
window.addEventListener("hashchange", () => {
  if (routePath() === "/") scrollToHash();
});

(async function init() {
  if (main) main.innerHTML = loadingView();
  try {
    const data = await api("/api/auth/me");
    state.user = data.user;
  } catch {
    state.user = null;
  }
  state.initializing = false;
  render();
})();
