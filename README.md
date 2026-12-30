# IBOT — Independent Banking & Offline Transaction Network

> **Trust the transaction, not the screenshot.**
>
> If IBOT confirms a payment as settled, that payment must be real, verified and traceable.

IBOT is a security-focused digital payment ecosystem built around an independent
cryptographic ledger (IBOT Coin, `IBT`), self-custodial wallet identities, encrypted
one-time payment envelopes (`.IBT`), a verified directory and conventional payment
integrations. This repository is built in phases; **Phases 1–2 are implemented
here**: the architecture, threat model, schema, monetary protocol and reference
ledger, a native Android wallet using simulated IBT with Phase 3 Keystore and
per-transaction authorization hardening, and a Cloudflare-hosted website with
secure email/password accounts.

> **Simulation notice.** IBT in this repository is simulated development money with
> no monetary value and no exchange-rate guarantee. Nothing here connects to real
> bank accounts or moves real funds.

---

## What is working now (Phases 1–3)

| Capability | Status |
|---|---|
| Fixed-supply monetary protocol: 21,000,000 IBT max, 8 decimals, integer atomic units | Done, tested |
| Ed25519 wallet identities (`ibt1…` addresses derived from public keys, proof of possession) | Done, tested |
| Signed transfer envelopes with deterministic tx IDs, per-wallet nonces and replay protection | Done, tested |
| Double-entry ledger with guarded balance updates and explicit serialisation | Done, tested |
| Append-only `transactions`, `entries`, `audit_log` enforced by DB triggers and hash chains | Done, tested |
| Full independent ledger verification (`verify_ledger` / `GET /v1/ledger/verify`) | Done, tested |
| Sandbox-only simulated issuance, capped at 21,000,000 IBT, disabled in production mode | Done, tested |
| HTTP API (FastAPI, OpenAPI at `/docs`) and read-only ledger explorer (`/`) | Done |
| CLI demo covering happy paths and attack scenarios | Done |
| Architecture, threat model, database and protocol documentation | Done |
| `.IBT` encrypted payment envelope format specification | Spec written; implementation is Phase 4 |
| **Phase 2 Android wallet** (native Java, programmatic Views, local Keystore-encrypted vault, local cache, notifications) | **Done; debug APK built** |
| **Phase 3 key protection**: PIN-bound PBKDF2 210k + AES-256-GCM vault envelope over Android Keystore (hardware-backed where available) | **Done; tested (JVM) and built** |
| **Phase 3 per-transaction authorization**: biometric-bound Android Keystore EC P-256 key (0 s auth validity) via BiometricPrompt `CryptoObject`, with explicit wallet PIN fallback | **Done; device QA checklist pending** |
| Wallet onboarding, login screen (identifier + 6-digit PIN), Home balance, Send with fresh per-tx authorization + local Ed25519 signing + receipt, Receive with address share, Activity with pagination | Done (simulated IBT) |
| Legacy Phase 2 vault migration to PIN-bound v2 on first unlock; change PIN re-wraps envelope; reset wipes both Keystore aliases | Done |
| Sandbox faucet issuance in the wallet, clearly labelled and disabled in production ledger mode | Done |
| Verification screen, directory wallet lookup, support drafts (honest placeholders) | Done; full workflow is Phase 7 |
| Android parity harness: Java core ↔ Python reference ↔ ledger settlement | Done, passes |
| Phase 3 vault envelope JVM test suite (21 checks: round-trip, wrong PIN, tamper) | Done, passes |
| **Cloudflare website + accounts** (Workers + D1): landing page, signup/login, dashboard, change password | **Live at [ibot-web.endurancem63.workers.dev](https://ibot-web.endurancem63.workers.dev)** |
| Website password storage as salted PBKDF2-SHA256 hashes, HttpOnly sessions, login throttling | Done, tested |
| Verified identity directory, admin portal, `.IBT` UI, offline transport, payment providers | Not yet built (Phases 4–10) |

The ledger uses SQLite in WAL mode for local development and tests. A logically
equivalent PostgreSQL schema is provided in [`sql/schema.postgres.sql`](sql/schema.postgres.sql)
for the production service; the API/ledger code targets SQLite today (see
[limitations](#honest-limitations-of-phase-1)).

---

## Quick start

Requirements: Python 3.11+ (tested on 3.14), no Android tooling needed for Phase 1.

```bash
cd backend
pip install -r requirements.txt

# 1. Run the scripted demo (happy paths + attacks; uses a temp database)
python -m ibot.cli demo

# 2. Run the automated test suite
python -m pytest -q

# 3. Seed a local ledger and start the API + explorer
python -m ibot.cli demo --db data/ibot.db --reset
python -m ibot.cli serve --db data/ibot.db --mode sandbox --port 8000
# open http://127.0.0.1:8000/      (ledger explorer)
# open http://127.0.0.1:8000/docs  (OpenAPI)
```

Verify any ledger file independently:

```bash
python -m ibot.cli verify --db data/ibot.db
python -m ibot.cli network --db data/ibot.db
```

The demo prints wallet addresses, never private keys. Private keys generated in
the demo live only in process memory and are discarded when it exits.

### Website and accounts (Cloudflare)

The public IBOT website and its account system run on Cloudflare Workers with
Cloudflare D1:

**<https://ibot-web.endurancem63.workers.dev>**

It supports email/password signup, sign-in, an account dashboard, password
changes and logout. Passwords are stored only as salted PBKDF2-SHA256 hashes
(100,000 iterations) in D1; sessions use `HttpOnly`, `Secure`, `SameSite=Lax`
cookies whose tokens are hashed in the database. Website accounts are separate
from the self-custodial Android wallet for now and are not linked to IBT
balances. See [`docs/cloudflare-website.md`](docs/cloudflare-website.md) for the
API, schema, security notes and deploy commands (`npx wrangler deploy` from
`cloudflare/`).

### Android wallet (Phase 3)

Start the sandbox ledger first (default endpoint `http://127.0.0.1:8787`), then
build and install the debug APK:

```bash
cd backend
python -m ibot.cli serve --db data/ibot.db --mode sandbox --port 8787

cd ../android
./tools/build.sh          # → android/out/IBOT-Wallet-phase2-debug.apk
adb install -r out/IBOT-Wallet-phase2-debug.apk

# Phase 3 PIN-bound vault envelope tests (pure JVM)
python3 tools/verify_phase3.py

# Java crypto/protocol core ↔ Python reference ↔ ledger parity check
python3 tools/verify_parity.py
```

The app creates a self-custodial Ed25519 wallet on the device. The seed is
encrypted with an AES-256-GCM Android Keystore key **and** wrapped in a
PIN-bound PBKDF2-HMAC-SHA256 (210,000 iterations) + AES-256-GCM envelope, so the
6-digit PIN is cryptographically required to recover it. Every send requires
fresh per-transaction authorization: a biometric-bound Keystore EC key on
Android 11+ with enrolled strong biometrics, otherwise explicit wallet PIN
confirmation. Phase 2 vaults migrate automatically on first unlock. Use
**Receive → Sandbox faucet** to get simulated IBT. The default server is
`http://127.0.0.1:8787` (change under More → Security). See
[`docs/phase3-keystore-and-auth.md`](docs/phase3-keystore-and-auth.md) for the
Phase 3 design, test evidence, honest limitations and manual QA checklist, and
[`docs/phase2-android-wallet.md`](docs/phase2-android-wallet.md) for the base
wallet screens. Cleartext HTTP is enabled for local development only; use HTTPS
for any real deployment.

#### Testing between two devices / over the internet

The wallet already has the `INTERNET` permission. To let two devices share one
ledger, expose the local API through an SSH reverse tunnel (no account needed):

```bash
# Terminal 1: ledger (keep the default loopback bind)
cd backend && python -m ibot.cli serve --db data/ibot.db --mode sandbox --port 8787
# Terminal 2: public HTTPS URL (prints https://<random>.serveousercontent.com)
ssh -o StrictHostKeyChecking=no -R 80:localhost:8787 serveo.net
```

On **each phone**: More → Security → **Change endpoint** → paste the HTTPS URL
→ Save. Use the same endpoint on both wallets, then fund the sender with
Receive → Sandbox faucet and send to the recipient's Receive address. Free
tunnels are temporary: while the SSH process stays alive the URL works; if it
drops, rerun the command and update the endpoint on both phones. Only use
tunnel URLs for simulated sandbox testing — the sandbox faucet is open to
anyone who has the URL.

---

## Repository layout

```
IBOT/
├── README.md
├── docs/
│   ├── architecture.md        System architecture, trust boundaries, data flows, roadmap map
│   ├── threat-model.md        Assets, threats, mitigations, residual risks, explicit limits
│   ├── database-schema.md     Tables, invariants, concurrency, immutability, future tables
│   ├── monetary-protocol.md   Units, supply, identities, transactions, ledger rules, verification
│   ├── envelope-format.md     .IBT encrypted payment envelope specification (v1)
│   ├── phase2-android-wallet.md  Phase 2 wallet baseline (superseded key protection)
│   ├── phase3-keystore-and-auth.md  Phase 3 PIN-bound vault, per-tx Keystore auth, QA checklist
│   └── cloudflare-website.md  Cloudflare website, accounts, password hashing, deploy notes
├── cloudflare/
│   ├── wrangler.toml          Worker, assets and D1 binding configuration
│   ├── schema.sql             D1 tables for users, sessions and login throttling
│   ├── src/worker.js          API routes, PBKDF2 hashing, sessions, security headers
│   └── public/                SPA shell, stylesheet and app logic
├── android/
│   ├── app/src/main/java/com/ibot/wallet/
│   │   ├── core/              Pure-Java Ed25519/protocol core (+ JVM parity SelfTest)
│   │   ├── data/              Keystore vault, PBKDF2 PIN, API client, SQLite cache
│   │   ├── ui/                Programmatic dark-theme screens + icon drawing
│   │   ├── App.java / MainActivity.java
│   │   └── res/               Theme, adaptive launcher icon, status icon
│   ├── tools/build.sh         Offline Gradle build (ARM aapt2 override) → out/
│   ├── tools/verify_parity.py Java ↔ Python ↔ ledger parity + settlement check
│   ├── tools/verify_phase3.py Pure-JVM tests for PIN-bound vault envelope
│   └── tools/VaultCryptoTest.java  Envelope round-trip/tamper test vectors
│   └── app/libs/bcprov-jdk18on-1.77.jar
├── sql/
│   └── schema.postgres.sql    PostgreSQL production DDL (+ append-only triggers)
└── backend/
    ├── pyproject.toml / requirements.txt
    ├── ibot/
    │   ├── money.py           Integer atomic units, strict parsing, supply constants
    │   ├── crypto.py          Ed25519 keys, canonical JSON, base64url, ibt1 addresses
    │   ├── protocol.py        Wallet registration, transfer envelope, tx-id, issuance payload
    │   ├── db.py              SQLite connections, pragmas, schema initialisation
    │   ├── ledger.py          Commit engine, queries, network state, full verification
    │   ├── api.py             FastAPI service (OpenAPI) + explorer route
    │   ├── cli.py             demo / verify / network / init-db / serve
    │   ├── schema/sqlite.sql  SQLite DDL (STRICT tables, append-only triggers)
    │   └── web/explorer.html  Read-only ledger explorer
    └── tests/                 83 automated tests
```

---

## API summary (Phase 1)

| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | Liveness, mode and version |
| GET | `/v1/network` | Supply cap, issued supply, counts, ledger/audit tip hashes, mode |
| POST | `/v1/wallets` | Register an Ed25519 wallet with proof of possession (idempotent) |
| GET | `/v1/wallets/{wallet_id}` | Wallet profile, balance, nonce and status |
| GET | `/v1/wallets/{wallet_id}/balance` | Balance and next nonce |
| GET | `/v1/wallets/{wallet_id}/transactions` | Wallet ledger history (paginated by `before_seq`, `limit`) |
| POST | `/v1/transactions` | Submit a signed transfer envelope (idempotent by `tx_id`) |
| GET | `/v1/transactions/{tx_id}` | Transaction with double-entry postings |
| GET | `/v1/transactions` | Recent ledger transactions |
| POST | `/v1/sandbox/issue` | **Sandbox only** simulated issuance, bounded by the 21M cap |
| GET | `/v1/ledger/verify` | Recompute the entire ledger and audit chain; returns `valid` and issues |

Errors always use `{"error": {"code": "...", "message": "..."}}` with meaningful
HTTP status codes (`400`, `403`, `404`, `409`, `422`). See
[`docs/monetary-protocol.md`](docs/monetary-protocol.md#error-codes) for the code list.

### Example: build and submit a transfer (Python)

```python
from ibot.crypto import WalletKeypair
from ibot.money import parse_ibt
from ibot.protocol import create_wallet_registration, create_transfer
from ibot.ledger import Ledger

ledger = Ledger("data/example.db", mode="sandbox")   # in-process core

alice = WalletKeypair.generate()
bob = WalletKeypair.generate()
for kp, name in ((alice, "Alice"), (bob, "Bob")):
    reg = create_wallet_registration(kp, label=name)
    ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])

ledger.sandbox_issue(alice.wallet_id, parse_ibt("100"))
tx = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("25.5"), nonce=0)
record, created = ledger.apply_transfer(tx)
print(record["id"], record["amount_ibt"], ledger.get_wallet(bob.wallet_id)["balance_ibt"])
# tx_…  25.50000000  25.50000000
```

The API takes the same `create_transfer(...)` object as the JSON body of
`POST /v1/transactions`.

---

## Design rules enforced in Phase 1

1. **Integer-only money.** No floats anywhere in signing, storage or accounting.
2. **No client-trusted balances.** Balances are derived from the double-entry
   ledger; clients submit signed instructions, never target balances.
3. **Single-use signed transfers.** Every transfer carries a per-wallet nonce and a
   deterministic `tx_id`; the ledger accepts each `tx_id` and each nonce once.
4. **Fixed supply.** The 21,000,000 IBT cap is enforced in code, in SQL `CHECK`
   constraints, and in `verify_ledger`. Sandbox issuance is disabled in production mode.
5. **Append-only records.** SQLite triggers reject `UPDATE`/`DELETE` on
   `transactions`, `entries` and `audit_log`; every transaction and audit event is
   hash-chained.
6. **No secret exposure.** The server never receives private keys. Passwords are
   not used in Phase 1 at all (wallets are key-based; account credentials come in
   later phases with Argon2id hashing and OS keystores).
7. **Honest verification.** `verify_ledger` can fail: tests deliberately tamper
   with the database and assert that verification reports it.

---

## Honest limitations of Phase 1

These are deliberate, documented boundaries — not hidden gaps:

- **Simulated money only.** Sandbox issuance is an unauthenticated developer tool
  within the supply cap. Real production issuance requires governance-authorised
  issuance directives (multi-party signing) which are **not implemented yet**.
- **SQLite single-writer reference ledger.** Concurrent safety relies on
  `BEGIN IMMEDIATE` serialising writers in one process/host. Multi-node production
  needs PostgreSQL with serialisable transactions or a ledger-head lock; the DDL
  is provided, the PostgreSQL repository/adapter is Phase 7/8 work.
- **Hash chains are tamper-evident, not tamper-proof.** An attacker with full
  database write access can recompute an entire unkeyed hash chain. Production
  needs external anchoring (signed checkpoints, WORM storage, transparency log).
  Phase 1's chain catches partial tampering, accidental corruption and
  inconsistent edits — as demonstrated in the tests — but does not claim to stop
  a fully privileged DB administrator. The admin design is explicitly built so that
  no administrator has an invisible ability to alter balances.
- **No authentication on read endpoints.** All ledger data in Phase 1 is public
  spot data of a simulated network. Account auth, RBAC, rate limiting and
  per-user privacy are later phases.
- **`.IBT` envelopes are specified, not implemented.** AES-256-GCM + Ed25519 wire
  format and the two envelope classes (reserved / offline-cheque) are documented
  in [`docs/envelope-format.md`](docs/envelope-format.md).
- **Offline payments cannot be globally final between fully disconnected phones.**
  IBOT will use reservations for online-issued envelopes and bounded, clearly
  disclosed provisional credit for offline transfers (see architecture and threat
  model). No document here claims otherwise.
- **Phase 3 wallet limits (honest).** The seed is protected by a PIN-bound vault
  envelope (PBKDF2-HMAC-SHA256 210,000 iterations + AES-256-GCM) layered over an
  Android Keystore AES-256-GCM key, and sends require fresh per-transaction
  authorization. However, a 6-digit PIN has low entropy; the Ed25519 seed is
  still a software key held in memory while unlocked; Keystore-bound biometric
  authorization needs Android 11+ with an enrolled strong biometric, otherwise
  the fallback is app-PIN confirmation; and the ledger does not require the
  local Keystore authorization signature. There is **no seed export, recovery
  phrase or backup**: resetting the wallet or losing the device makes the
  simulated wallet inaccessible. Verification and the verified directory are
  placeholder screens (Phase 7); the Directory does an exact-address ledger
  lookup only and never shows balances. Notifications are generated when the
  app syncs (no push service), support drafts stay on-device, and cleartext HTTP
  is enabled for the local development ledger only. See
  [`docs/phase3-keystore-and-auth.md`](docs/phase3-keystore-and-auth.md) and
  [`docs/phase2-android-wallet.md`](docs/phase2-android-wallet.md).
- **Android toolchain choice.** The roadmap listed Kotlin + Jetpack Compose, but
  this offline device had no Kotlin/Compose Gradle plugins cached and limited
  storage; Phase 2 is native Java with programmatic Views and no AndroidX.
  Ordinary Android devices offer Keystore/StrongBox on many but not all devices;
  there is no general arbitrary access to a secure element for third-party apps.
- **No real payment provider, no real bank connection, no KYC vendor.** Phase 9
  and Phase 10 are gated on provider agreements, security review and compliance.

---

## Roadmap

| Phase | Scope | Status |
|---|---|---|
| 1 | Architecture, threat model, DB schema, monetary protocol & reference ledger | **Implemented in this repo** |
| 2 | Android wallet using simulated IBT (native Java + programmatic Views; Keystore AES-GCM vault, PBKDF2 PIN gate, local signing) + Cloudflare website with secure email/password accounts | **Implemented in this repo** (debug APK + live website) |
| 3 | Cryptographic identities and signatures integrated with Android Keystore (PIN-bound vault envelope, biometric-bound per-tx auth with PIN fallback) | **Implemented in this repo** (debug APK; on-device QA checklist in docs) |
| 4 | Encrypted `.IBT` payment envelope generate/read UI + codec | Next (spec ready) |
| 5 | Receipt redemption, reservation/claim settlement, duplicate-spend controls | Planned |
| 6 | Offline Bluetooth / NFC / QR exchange, limits, counters, sync & conflict resolution | Planned |
| 7 | Verified individual & organisation directory and verification workflow | Planned |
| 8 | Administrator & compliance portal with RBAC and audited actions | Planned |
| 9 | Payment provider integrations (webhooks, idempotency, authoritative settlement) | Planned |
| 10 | Independent security testing, legal/compliance review (NDPA, CBN/regulatory as applicable) | Planned |

---

## Documentation

- [Architecture](docs/architecture.md)
- [Threat model](docs/threat-model.md)
- [Database schema](docs/database-schema.md)
- [Monetary protocol](docs/monetary-protocol.md)
- [.IBT payment envelope format](docs/envelope-format.md)
- [Phase 2 Android wallet](docs/phase2-android-wallet.md)
- [Phase 3 Keystore & per-transaction authorization](docs/phase3-keystore-and-auth.md)
- [Cloudflare website and accounts](docs/cloudflare-website.md)
- [PostgreSQL DDL](sql/schema.postgres.sql)

All IBT in this project is simulated and carries no monetary value.
