# IBOT Architecture

Status: Phases 1–3 implemented (reference ledger, Android wallet, Keystore auth hardening). Sections marked **[Phase N]**
describe planned components that are not yet built; nothing in those sections is
claimed to work today.

---

## 1. Principles

1. **Trust the transaction, not the screenshot.** A payment is "settled" only when
   the authoritative source says so — the IBOT ledger for IBT, the licensed payment
   provider for external money. An image or PDF is never payment evidence.
2. **Keys stay with the user.** The ledger stores public keys and verifies
   signatures; private keys are generated and used on the wallet device (Android
   Keystore where available) and are never transmitted or stored server-side.
3. **The ledger is the single source of truth for IBT.** Balances are projections
   of double-entry entries, not mutable numbers.
4. **Fixed supply, no silent issuance.** 21,000,000 IBT cap enforced everywhere.
   Production issuance is a governance act, not an API call.
5. **Append-only financial history.** Corrections are new events; history is never
   edited. Administrative actions are audited and never include balance edits.
6. **Honest guarantees.** Offline, hardware and provider limits are documented
   instead of overstated. (See §7 and the threat model.)
7. **Simulated money until integration, security review and compliance are done.**

---

## 2. System context

```
                         ┌───────────────────────────────────────────────┐
                         │              Android Wallet (Phases 2-6)      │
                         │  Kotlin / Jetpack Compose                     │
                         │  ├─ Ed25519 identity key  ── Android Keystore │
                         │  ├─ X25519 envelope key   ── Android Keystore │
                         │  ├─ encrypted local DB (SQLCipher) [Ph2]      │
                         │  ├─ .IBT envelope reader/writer [Ph4]         │
                         │  ├─ QR / NFC / Bluetooth transport [Ph6]      │
                         │  └─ offline queue, nonce & limit controls     │
                         └───────────────┬───────────────────────────────┘
                                         │ HTTPS/TLS (signed requests, no private keys)
        ┌────────────────────────────────┼────────────────────────────────────┐
        │                                ▼                                    │
        │                  ┌─────────────────────────────┐                    │
        │                  │   IBOT API / Ledger Core    │                    │
        │  [Ph7] Directory │   FastAPI  (Phase 1 ✅)      │  [Ph8] Admin       │
        │  + Verification  │   ├─ protocol validation    │  Portal            │
        │  service         │   ├─ nonce/idempotency      │  RBAC roles:       │
        │  ├─ applications │   ├─ double-entry commit    │  super-admin,      │
        │  ├─ sanctions/   │   ├─ hash chains, audit     │  compliance,       │
        │  │  ID checks    │   └─ verify_ledger          │  verification,     │
        │  ├─ cases/appeals└───────┬─────────────┬───────┘  fraud, support,   │
        │  └─ directory    │       │             │          technical         │
        │     (public      │       ▼             ▼                             │
        │      profile vs  │  ┌──────────┐  ┌──────────────────┐               │
        │      private     │  │ Ledger DB│  │ Audit Log        │               │
        │      destination)│  │ append-  │  │ hash-chained,    │               │
        │                  │  │ only     │  │ append-only      │               │
        │                  │  └────┬─────┘  └────────┬─────────┘               │
        │                  │       │                 │                         │
        │                  │       ▼                 ▼                         │
        │                  │  External Anchoring: signed checkpoints / WORM    │
        │                  │  (production requirement, not in Phase 1 code)    │
        │                  └───────────────┬──────────────────────────────────┘
        │                                  │  [Ph9] documented provider APIs,
        │                                  ▼  webhooks, idempotency keys
        │                  ┌─────────────────────────────┐
        │  [Ph10] Fraud    │ Licensed payment providers  │──► Banks / NIBSS /
        │  engine +        │ (settlement authority for   │    card / transfer
        │  reporting       │  external fiat money)       │    rails
        │                  └─────────────────────────────┘
        │                  ┌─────────────────────────────┐
        │                  │ Verification/KYC vendors [Ph7]│
        │                  └─────────────────────────────┘
```

**Two settlement domains.** The IBOT ledger is authoritative for **IBT**.
External money (NGN etc.) is authoritative only at a licensed provider via
documented APIs and authoritative status/webhook confirmation. IBOT never claims
the ability to debit a bank account without provider agreements and authorisation.

---

## 3. Components and responsibilities

| Component | Responsibility | Phase / status |
|---|---|---|
| **Protocol core** (`ibot/money.py`, `crypto.py`, `protocol.py`) | Units, canonical JSON, Ed25519 identities, registration, transfer envelope, tx IDs, issuance payload | Phase 1 — **implemented** |
| **Ledger engine** (`ibot/ledger.py`) | Serialised commits, authorization checks, nonce/idempotency, double-entry postings, hash chains, audit events, verification | Phase 1 — **implemented** |
| **Ledger store** (`schema/sqlite.sql`, `sql/schema.postgres.sql`) | Append-only tables, constraints, triggers; SQLite active, PostgreSQL DDL ready | Phase 1 (SQLite) / earlier than Phase 8 for PostgreSQL adapter |
| **API service** (`ibot/api.py`) | HTTP endpoints, error model, OpenAPI, read-only explorer | Phase 1 — **implemented** |
| **Android wallet** | Key generation in Keystore, PIN-bound vault, per-transaction authorization, local encrypted DB, screens, `.IBT` handling, offline transports | Phases 2–6 (Phase 3 Keystore hardening implemented) |
| **Directory & verification** | Individual/organisation applications, statuses, directory profiles, protected payment destinations | Phase 7 |
| **Admin portal** | RBAC back-office, review queues, documented audit of every action | Phase 8 |
| **External payments** | Provider integration, payment state machine, webhooks, reconciliation | Phase 9 |
| **Offline transport** | QR/NFC/Bluetooth exchange, secure offline envelope protocol, limits/counters, sync | Phase 6 |
| **Fraud engine** | Verify screenshots? never. Verify cryptographic records; GREEN/YELLOW/RED results; immutable security audit; reporting | Phase 5/7/8 |
| **Anchoring / ops** | External checkpoints, backups, monitoring, key ceremonies | Production hardening (pre-real-money) |

---

## 4. Trust boundaries and assumptions

| Boundary | What crosses it | Trust assumption |
|---|---|---|
| Wallet device ↔ IBOT API | Public keys, signed transactions, directory queries, redemption requests | Network is untrusted (TLS, signatures, idempotency). Server never sees private keys. |
| API ↔ Ledger DB | SQL | Server process and DB are trusted for availability; integrity is verified by triggers + chains + external anchoring. DBAs are not trusted to alter history invisibly. |
| IBOT ↔ Payment provider | API calls, webhooks | Provider is authoritative for fiat settlement. Webhooks are authenticated and verified; user-uploaded receipts are not. |
| User ↔ Directory | Public verified profile, never private bank details | Directory is curated by verification workflow; destinations live in restricted storage. |
| Admin ↔ System | Review decisions, suspensions | RBAC; every action audited; admins cannot edit balances or erase history. |
| Device offline ↔ Ledger | Signed offline instructions | Offline value is **provisional** until settled/reconciled (see §7). |

---

## 5. Core data flows

### 5.1 Wallet creation (Phase 1 ✅; PIN-bound Keystore vault and per-tx auth in Phase 3 ✅)

1. Device generates Ed25519 keypair; private key is non-exportable in Keystore where supported.
2. Device computes `wallet_id = ibt1 + base32(0x1B || blake2b160(pubkey) || checksum)`.
3. Device signs `"IBOT-WALLET-REGISTER-V1\n" + wallet_id + "\n" + pubkey_b64` and
   submits `POST /v1/wallets`.
4. Ledger verifies proof of possession, creates wallet with 0 balance, nonce 0, active.
5. (Phase 7) An identity/verification record links the wallet to a verified
   individual or organisation; directory status is separate from ability to hold IBT.

### 5.2 Online IBT transfer (Phase 1 ✅)

```
Wallet                         IBOT API / Ledger                  Ledger DB
  │ fetch next_nonce ───────────────►│
  │ build tx, sign canonical bytes   │
  │ POST /v1/transactions ──────────►│ BEGIN IMMEDIATE (single-writer gate)
  │                                  │ verify fields, tx_id, signature
  │                                  │ idempotent? existing tx_id → return it
  │                                  │ check nonce, status, balance
  │                                  │ guarded UPDATE balances/nonce
  │                                  │ assign seq, hash-chain, insert tx+2 entries
  │                                  │ append audit event
  │ ◄──── 201 settled record ────────│ COMMIT
```

Failures roll back entirely with a specific error code. Retrying the identical
signed envelope is safe (`duplicate: true`). A new transfer needs the next nonce.

### 5.3 External payment (Phase 9, design)

States are explicit and never collapsed into "completed":

```
REQUESTED → AUTHORISED → PROCESSING → PENDING → SETTLED
                │             └────────► FAILED
                └──────────────────────► REVERSED (provider-confirmed)
```

1. User searches the verified directory, opens a profile, enters amount.
2. Review screen shows recipient, verified destination, provider, fees.
3. Authorise with device key + step-up auth (biometric/OTP as appropriate).
4. IBOT creates a `payment_intent` with an idempotency key and calls the provider's
   documented API.
5. Provider webhooks are signature-verified, de-duplicated and reconciled against
   the provider's authoritative status endpoint before `SETTLED` is shown.
6. On `SETTLED`, IBOT stores an Ed25519-signed receipt and notifies both parties.
7. A user-uploaded receipt/screenshot can never trigger any state transition.
   Destination changes for organisations require multi-party approval (§11 threat model).

### 5.4 `.IBT` payment envelope (spec in `docs/envelope-format.md`; Phase 4/5)

Two classes, deliberately different in their settlement guarantees:

- **Class A — Reserved envelope (strong).** Created online: sender's wallet asks
  the ledger to *reserve* IBT for a specific recipient (new `reserve` transaction
  type). The `.IBT` file wraps the reservation reference, encrypted with
  AES-256-GCM to the recipient's X25519 key and signed by the sender. The
  recipient redeems by submitting a claim signed with their Ed25519 key. The ledger
  atomically converts the reservation into a transfer. Reservations expire and
  release to the sender. Duplicate redemption is blocked by ledger state (the
  reservation is consumed once), even if the file is copied endlessly.
- **Class B — Offline cheque (provisional).** Created while the sender is offline:
  a signed payment instruction with a bounded amount/expiry, delivered as an
  encrypted `.IBT`. It settles only when the recipient submits it to the ledger
  before expiry and the sender's nonce/balance still allow it. If the sender
  double-spends the same nonce elsewhere first, the cheque fails. The recipient
  bears that risk; the wallet UI must label it clearly (e.g. "offline payment —
  settles when online") and limits apply.

Neither class relies on screenshots or on the file being uncopyable. Copyability
is assumed; *the ledger* prevents double redemption for Class A and nonce reuse
for Class B.

### 5.5 Offline device-to-device payment (Phase 6, design)

- Transfer of a `.IBT` envelope or signed instruction over QR, NFC (HCE) or
  Bluetooth, all treating payloads as untrusted bytes with strict size limits.
- Devices without connectivity can *display* received provisional value; the
  wallet records it as `pending_settlement`, not available balance.
- Spending offline requires explicit limits and transaction counters enforced by
  the wallet using Keystore-backed keys. True hardware monotonic counters are not
  available to ordinary Android apps; therefore offline spending limits are
  policy-based, not hardware-guaranteed, and are disclosed as such.
- On reconnection, devices reconcile reservations/instructions with the ledger;
  conflicts are resolved by ledger order (nonce, reservations), never by local
  clocks. A device that was offline cannot spend more than the ledger ultimately
  allows.

---

## 6. Identity, verification and directory (Phase 7 design)

- Account status enum: `UNVERIFIED`, `UNDER_REVIEW`, `VERIFIED`, `SUSPENDED`, `REVOKED`.
  Registration starts unverified; unverified users have restricted privileges
  (receive limited sandbox/test funds, no external payments).
- Individual verification target 6–12 months; organisation up to 12 months
  (review targets, not promises of trustworthiness). Requirements: government ID
  authenticity checks, address where legally required, account ownership, sanctions
  and fraud screening, manual compliance review; organisations add CAC documents,
  TIN, directors, beneficial ownership, physical address, verified bank account
  ownership, business activity, source of funds where appropriate.
- Applications have states, tracking, notifications, rejection reasons, appeals and
  periodic re-verification. Rules must be documented, applied consistently and not
  arbitrary or discriminatory. Nigerian Data Protection Act (NDPA) principles:
  lawful basis, minimisation, purpose limitation, access controls, retention
  limits, data-subject request workflows, breach handling. Compliance scope to be
  confirmed with counsel in Phase 10.
- **Directory separation:** public profile (official name, IBOT identity, badge,
  category, status) vs private payment destinations (encrypted, accessible only to
  payment-processing components/policy engine, never exposed by public APIs).
- Destination changes: MFA, multi-person approval for organisations, notifications
  to all admins, ownership re-verification, full change history, temporary payment
  restrictions after suspicious changes (see threat model T11).

---

## 7. Offline security model and guarantees (explicit)

**What can be guaranteed offline (device-local):**

- The file/QR/NFC payload is authentic and unmodified *relative to the sender's
  key* (Ed25519 signature) and confidential to the recipient (AES-256-GCM under a
  key only recipient can derive).
- A wallet cannot be tricked into accepting a modified file or a file intended for
  another wallet (recipient binding in AAD + inner plaintext).
- Hardware-backed keys reduce extraction risk on devices with Keystore/StrongBox.
- Offline spending limits, counters and expiry bound exposure per device.

**What cannot be guaranteed between completely disconnected ordinary phones:**

- **Global finality / double-spend impossibility.** Two phones that never contact
  a shared authority can both be shown the same signed funds. No protocol on
  ordinary phones with no trusted shared component can prevent this. IBOT therefore:
  - uses online **reservations** whenever possible (Class A envelopes) for final,
    duplicate-proof settlement;
  - treats offline-received value as **provisional** until online settlement;
  - enforces bounded offline credit limits and accepts residual issuer risk,
    disclosed in UI;
  - resolves conflicts at the ledger (nonce order, reservation ownership), never
    by trusting device clocks.
- **Secure element limitations.** Android Keystore provides hardware-backed keys
  on many devices (TEE/StrongBox), but ordinary apps cannot program arbitrary
  applets in a UICC/eSE, and not all devices have StrongBox or a TEE. Phase 2/3
  will query `KeyInfo.isInsideSecureHardware`/StrongBox availability and display
  the actual security level; no stronger claim will be made.
- **Offline value ≠ settled IBT.** Only ledger settlement makes IBT final.

---

## 8. Fraud and verification status model

- Core rule: **cryptographic ledger state + provider settlement = truth**.
- Payment/envelope verification verdicts:
  - **GREEN** — cryptographically valid and settled/claimed on the ledger (or
    provider-confirmed settled for fiat).
  - **YELLOW** — valid-looking but pending verification/settlement (e.g. offline
    provisional, provider pending, unverified sender, reservation pending).
  - **RED** — invalid signature/tampered file/unknown sender/expired/cancelled/
    already redeemed/suspended or revoked counterparty/provider failure/reversal.
- "Already redeemed" is answered by the ledger lookup (`tx_id`/reservation/envelope
  registry), not by trusting local file copies.
- Fraud engine (Phases 5/7/8): duplicate `tx_id`/`envelope_id` attempts, replay
  attempts, forged signature attempts, impersonation signals, destination-change
  anomalies, unusual velocity, compromised-account indicators; immutable audit
  events; user/merchant fraud reports with case tracking.
- In Phase 1, rejected protocol attempts return errors and do not create ledger
  rows; persistence of rejected-attempt telemetry is a Phase 7/8 enhancement
  (noted as a gap, not hidden).

---

## 9. Administrator portal (Phase 8 design)

- Separate service and credentials from user wallets/API keys.
- Roles: Super Administrator, Compliance Officer, Verification Officer, Fraud
  Investigator, Support Agent, Technical Administrator — least privilege, separated
  duties (e.g. verification decisions vs fraud investigation vs infrastructure).
- Every action is written to the append-only, hash-chained audit log with actor,
  role, target, reason and timestamp; read-only access to ledger records.
- **No administrator capability to set or alter balances or delete/rewrite
  transactions.** Account freeze, suspension, revocation, verification decisions
  and directory updates are state events, not balance edits. Support agents cannot
  move funds on a user's behalf; wallet recovery is a future, explicitly designed
  flow (Phases 5/7) rather than an admin backdoor.

---

## 10. Deployment and production hardening (not part of Phase 1 code)

- Reverse proxy/TLS termination, HSTS; API behind authenticated gateway; rate
  limiting; WAF; request size limits for envelope uploads.
- PostgreSQL primary with synchronous replication; Redis only for non-financial
  caches/queues; no financial state in Redis.
- Secrets via environment/secret manager; never committed. No production keys on
  developer machines. HSM/KMS or offline signing ceremony for issuance/governance
  keys. Separate keys by purpose (identity signing, envelope encryption, issuance
  governance, admin break-glass) — no key reuse.
- Backups encrypted; restore tests; point-in-time recovery; backup access audited.
- External anchoring of the ledger/audit tip hashes (signed checkpoints in WORM
  storage or a transparency log) so DB-level rewriting is detectable.
- Observability for settlement failures, webhook mismatches, chain verification
  failures, and unusual rejected-transaction spikes.
- CI: tests, dependency scanning, secret scanning, reproducible builds for the
  Android app, signed releases.

---

## 11. Phase mapping

| Phase | Deliverable | Dependencies |
|---|---|---|
| 1 | Architecture, threat model, schema, monetary protocol, reference ledger + API + tests (this repo) | none |
| 2 | Android wallet with simulated IBT, Keystore keys, SQLCipher local store, screens | Phase 1 API |
| 3 | Wallet identity/signature integration, proof of possession, secure key lifecycle | **Implemented in Phase 3** (see docs/phase3-keystore-and-auth.md) |
| 4 | `.IBT` codec + generator/reader UI, envelope states in wallet | Phases 1, 3 |
| 5 | Reservation/claim ledger types, redemption UX, duplicate-redeem protection, receipts | Phases 1, 4 |
| 6 | QR/NFC/Bluetooth offline exchange, limits, counters, sync/conflict resolution | Phase 5 |
| 7 | Directory, verification workflow, documents/PII handling, appeals | Phases 3, 8 (admin review UI) |
| 8 | Admin/compliance portal with RBAC and audited actions | Phases 1, 7 |
| 9 | Payment provider integrations, webhooks, payment state machine, reconciliation | Phases 7, 8, 10 pre-work |
| 10 | Independent security testing, NDPA/compliance/legal review, provider agreements | All prior phases |

Each phase must update the threat model and ship tests for its guarantees before
the next phase builds on it.
