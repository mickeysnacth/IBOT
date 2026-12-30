# Phase 2 — Android Wallet (simulated IBT)

The Phase 2 wallet is a native Android app (`com.ibot.wallet`) that holds a
self-custodial Ed25519 identity on the device and talks to the Phase 1 ledger
API. **All IBT in this app is simulated development money with no monetary
value.**

> **Phase 3 update:** key protection has been upgraded. Phase 2 vaults migrate on
> first unlock to a PIN-bound envelope and sends now require per-transaction
> biometric or PIN authorization. See
> [`phase3-keystore-and-auth.md`](phase3-keystore-and-auth.md); the Phase 2 key
> management description below is retained as historical baseline.

> Trust the transaction, not the screenshot. A transfer is shown as settled
> only when the ledger returns a settled transaction record with a tx ID, ledger
> sequence number and hash — never from a local guess or a shared image.

## Build decision

The roadmap sketched Kotlin + Jetpack Compose. This device environment has no
Kotlin/Compose Gradle plugins cached offline and limited storage, so Phase 2 is
implemented as **native Java with programmatic Android Views** (no AndroidX, no
Compose, no WebView). The only bundled dependency is BouncyCastle
(`bcprov-jdk18on-1.77.jar`) for Ed25519 and BLAKE2b. Everything else is platform
API (`AndroidKeyStore`, `SQLiteOpenHelper`, `HttpURLConnection`, `org.json`).

The crypto/protocol core (`java/com/ibot/wallet/core`) is pure Java with no
Android imports, so it is cross-tested on the desktop JVM against the Python
reference implementation by `android/tools/verify_parity.py`.

## What the app does

| Feature | Behaviour |
|---|---|
| Onboarding | Welcome → account type (Individual / Organisation) → profile → 6-digit PIN → wallet created locally, registered on the ledger when reachable |
| Login screen | Email, phone, display name or wallet ID plus a 6-digit PIN, show/hide toggle, inline errors, lockout countdown (5 wrong PINs → 30 s), forged-PIN reset flow, guarded replace-wallet path, 45 s auto-lock in background |
| Home | Live balance from the ledger, cached balance marked as cached when offline, wallet address, received/sent totals from cached settled txs, recent activity |
| Send | Validates the address checksum, checks the recipient exists/active on the ledger, fetches fresh balance + nonce, signs locally with Ed25519, submits, shows the ledger receipt; handles nonce mismatch / insufficient funds / frozen / offline honestly |
| Receive | Full address with copy/share; **sandbox faucet** issues simulated IBT (dev-only, clearly labelled, disabled in production ledger mode) |
| Activity | Local cache of ledger-settled transactions with All/Received/Sent filters, "load older" pagination via `before_seq`, full evidence dialog (tx ID, seq, hash, prev hash, nonce, timestamps, counterparty) |
| More | Verification status, Directory lookup, Notifications, Security, Profile, Support, Lock |
| Security | Keystore key info, change PIN, auto-lock toggle, lock now, `GET /v1/ledger/verify` result dialog, configurable ledger endpoint (HTTP allowed for dev with warning) |
| Notifications | In-app list + system notification channel "Payments" for incoming txs noticed during sync; runtime permission request; generated only while syncing (no push service yet) |
| Support | FAQ, copyable diagnostics (no secrets), local-only support drafts |

### Deliberately not built in Phase 2

- **Verification workflow** (Phase 7): the app labels the wallet **UNVERIFIED**,
  shows no fake upload UI or submission success, and states that verification is
  Phase 7.
- **Verified directory** (Phase 7): Directory does an exact-address ledger
  lookup only (registered / active / frozen, registered date, label). It never
  displays balances and states that ledger presence is not identity verification.
- **`.IBT` encrypted envelopes** (Phase 4): Receive only shares the wallet address.
- **Recovery / export**: there is no seed export, recovery phrase or backup.
  Resetting the wallet or losing the device loses the simulated wallet.
- **Biometric / hardware-bound unlock and per-transaction auth** (Phase 3).
- **Offline transports** (Phase 6), **admin portal** (Phase 8), **payment
  providers** (Phase 9).

## Key management and local encryption

```
Ed25519 seed (32 random bytes, generated on device)
   │
   ├── public key → wallet id  ibt1 + base32(0x1B || blake2b-160(pubkey) || checksum)
   │
   └── vault JSON {seed, wallet_id, public_key, profile, created_at}
          encrypted with AES-256-GCM under AndroidKeyStore alias `ibot_vault_master_v1`
          (non-exportable key; hardware-backed when the device provides it)
          stored as base64(iv || ciphertext) in SharedPreferences
```

- The **PIN** is a 6-digit app gate. It is stored only as a random-salt
  PBKDF2-HMAC-SHA256 hash (120,000 iterations) and rate-limited (5 attempts,
  then escalating 30 s → 300 s lockouts). The PIN is never sent anywhere.
- **Honest limitation:** in Phase 2 the Keystore key is not bound to the PIN or
  biometrics (`setUserAuthenticationRequired(false)`), so a compromised unlocked
  app process or root access could use the decrypted seed. Phase 3 changes this.
- Signing uses the seed in memory only while unlocked; `lockWallet()` zeroes the
  in-memory seed array and the app returns to the PIN screen.
- Profile drafts are encrypted with the same Keystore key before being stored.
- Server responses are never trusted for keys: the app re-derives its address
  from the seed when opening the vault and rejects mismatched stored data.

## Local storage

`ibot_local.db` (SQLite, device-local, cleared on local wallet reset):

| Table | Purpose |
|---|---|
| `txs` | Cached ledger-settled transactions for this wallet (`tx_id` PK, seq, direction, counterparty, amounts, nonce, issuance id, timestamps, hash, prev hash, raw JSON) |
| `notifications` | In-app alerts with a unique `dedupe_key` so repeated syncs never duplicate an alert |
| `support_drafts` | Local-only support message drafts (never sent; no support backend exists) |

SharedPreferences hold: server URL, encrypted vault blob, PIN salt/hash and
lockout counters, last cached balance + timestamp, notification baseline
(`notif_baselined`, `notif_last_seq`), registration pending flag/error, encrypted
profile draft, auto-lock and notification toggles. No seed, PIN or private key
is ever written in plaintext.

## Sync and settlement model

1. On wallet creation: generate seed/identity, encrypt vault, store PIN, then
   attempt `POST /v1/wallets` with the proof-of-possession signature. If the
   ledger is unreachable the wallet is still created locally with
   `registration_pending=true` and retried on every sync.
2. On sync: `GET /v1/wallets/{id}` + `GET /v1/wallets/{id}/transactions?limit=100`.
   Transactions are upserted into the local cache. The first successful sync
   sets a notification baseline so historical transactions do not spam alerts.
3. The balance shown as available comes from the ledger's `balance_units`.
   When a sync fails, the last cached balance is shown with an explicit "cached"
   label and the error; nothing is optimistically added except the exact amount
   of a just-settled transfer/issuance returned by the ledger, which is then
   reconciled by a follow-up sync.
4. Sending:
   - verify recipient via `GET /v1/wallets/{to}` (valid checksum, not self,
     registered and active);
   - review dialog shows amount, fee 0, endpoints, sandbox warning;
   - on confirm fetch fresh `balance_units` and `next_nonce`;
   - build canonical transfer JSON, `tx_id = "tx_" + sha256("IBOT-TXID-V1\n" + canonical)`,
     sign `"IBOT-TX-V1\n" + canonical` with Ed25519;
   - `POST /v1/transactions`; only a 201/200 response containing a settled
     transaction produces the receipt screen;
   - `NONCE_MISMATCH` / `CONCURRENT_MODIFICATION` → explain that nothing was
     sent, refresh state, ask the user to review again;
   - `INSUFFICIENT_FUNDS`, `ACCOUNT_FROZEN`, `UNKNOWN_ACCOUNT`, `NETWORK` → show
     error code and explicit "not sent" messaging; never fabricate a receipt.
5. Activity pagination uses `before_seq` with the lowest cached ledger seq; only
   ledger-returned records are stored.

## Network and platform notes

- Default endpoint: `http://127.0.0.1:8787` (the Phase 1 FastAPI ledger running
  in the same PRoot/Android network namespace). Configurable in
  More → Security → Ledger endpoint.
- Cleartext HTTP is allowed (`usesCleartextTraffic=true`) **for development
  only**; the Security screen warns about it. Production must use HTTPS.
- `minSdk 26`, `target/compileSdk 35`. Android 15 edge-to-edge is handled with
  window-inset padding. No AndroidX dependencies.
- The APK is debug-signed; it is a preview/development build, not a Play Store
  release.
- Error body contract: `{"error":{"code","message"}}`; network failures surface
  as code `NETWORK` and never fall back to fake data.

## Build and verify

Requirements: JDK 17, Android SDK platform 35 + build-tools 35.0.0, Gradle 8.14+,
and the cached AGP 4.7.x/8.7.3 offline dependencies. On this ARM device the
x86-64 `aapt2` from build-tools cannot run natively, so the build passes
`-Pandroid.aapt2FromMavenOverride=/opt/aapt2` (a `qemu-x86_64 -L /opt/x86root`
wrapper).

```bash
# from android/
./tools/build.sh
# → android/out/IBOT-Wallet-phase2-debug.apk

# Java core ↔ Python reference ↔ ledger parity check
python3 tools/verify_parity.py
```

The parity tool compiles `core/*.java`, runs `SelfTest` on the JVM with the
fixed test seeds, asserts identical addresses, registration signature, canonical
JSON, tx ID, Ed25519 signature and envelope, then registers the Java-derived
wallet on a scratch ledger, issues simulated IBT, settles the Java-signed
transfer, checks balances/replay protection and runs full ledger verification.

## Manual QA checklist

1. Fresh install → Welcome → choose Individual/Organisation → fill profile →
   set PIN → wallet created. With the ledger running: Home shows balance
   0.00000000 IBT and no pending banner.
2. With the ledger stopped during creation: wallet is created, Home shows
   "Not yet registered on the ledger" and "Ledger unreachable"; starting the
   ledger and refreshing registers the wallet and clears both banners.
3. Receive → sandbox faucet → issue 10 IBT → receipt shows tx ID/hash; Home
   balance updates after sync; Activity shows the issuance with
   `SANDBOX ISSUANCE` chip and `iss_…` ID.
4. Send to a second wallet: verify recipient card, review, sign & send → receipt
   shows `SETTLED ON LEDGER`; receiver wallet syncs and shows incoming tx +
   notification.
5. Send with invalid address / unregistered address / self / zero / too many
   decimals / insufficient balance → blocked with clear messages, nothing sent.
6. Create two wallets in parallel (or change nonce via the other app) and send
   from a stale screen → server nonce mismatch is reported and nothing is sent;
   refreshed retry succeeds.
7. Kill the ledger, attempt a send → "not submitted, nothing was sent".
8. Wrong PIN 5 times → lockout countdown; reset local wallet requires
   confirmation and returns to Welcome.
9. Background the app > 45 s with auto-lock on → returns to PIN screen.
10. Change PIN, verify ledger integrity, change endpoint, copy diagnostics,
    save/delete a support draft, request notification permission, toggle alert
    settings.
11. Verification shows UNVERIFIED and Phase 7 notice; Directory lookup never
    shows a balance; both state presence ≠ verification.

## File map

```
android/
├── settings.gradle / build.gradle / gradle.properties / local.properties
├── app/build.gradle                         # AGP 8.7.3, Java 17, minSdk 26, targetSdk 35
├── app/libs/bcprov-jdk18on-1.77.jar         # Ed25519 + BLAKE2b only
├── app/src/main/AndroidManifest.xml
├── app/src/main/res/…                       # dark theme, adaptive icon, notification icon
├── app/src/main/java/com/ibot/wallet/
│   ├── App.java                             # prefs, ApiClient, LocalDb, executor, channel
│   ├── MainActivity.java                    # shell, navigation, session, sync, notifications
│   ├── core/IbotCrypto.java                 # Ed25519, BLAKE2b-160, base32/checksum, base64url
│   ├── core/IbotProtocol.java               # canonical JSON, tx_id, signing, envelope
│   ├── core/IbotUnits.java                  # exact integer 8-decimal IBT amounts
│   ├── core/SelfTest.java                   # fixed-vector JVM parity harness
│   ├── data/Vault.java                      # Keystore AES-256-GCM + PBKDF2 PIN gate
│   ├── data/WalletSession.java              # seed + identity + profile (JSON)
│   ├── data/ApiClient.java                  # HttpURLConnection client + error contract
│   ├── data/LocalDb.java                    # SQLite cache: txs, notifications, drafts
│   └── ui/                                  # Ui kit, IconView, Screen, Auth/Home/Send/
│                                            # Receive/Activity/MoreScreens, TxViews
├── tools/build.sh                           # offline build + copy APK to out/
├── tools/verify_parity.py                   # Java ↔ Python ↔ ledger parity test
└── out/IBOT-Wallet-phase2-debug.apk         # debug-signed preview build (not in git if ignored)
```
