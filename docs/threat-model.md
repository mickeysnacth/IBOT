# IBOT Threat Model

Phase 1 baseline (monetary protocol + reference ledger), updated through Phase 3
(Android Keystore hardening). This document covers the whole planned ecosystem so
later phases build against a written model; controls are labelled **[now]** when
implemented and **[Phase N]** when planned. Phase 3 changes are marked below and
described in [`phase3-keystore-and-auth.md`](phase3-keystore-and-auth.md).

---

## 1. Method

- Assets, actors, trust boundaries first; then a threat register using STRIDE-style
  categories; then security invariants mapped to concrete controls and tests;
  then explicit non-claims and residual-risk register; finally production gates
  required before any real money is involved.
- Guiding question for every payment feature: *can a user be persuaded that a
  payment is settled when it is not, or can value be created, duplicated or erased
  without authorisation?*

---

## 2. Assets

| Asset | Why it matters |
|---|---|
| IBT balances and supply cap | Value ledger integrity; unauthorised issuance = inflation/theft |
| Wallet private keys (Ed25519 signing, X25519 envelope decryption) | Control of funds; impersonation |
| Ledger history (transactions, entries, audit log) | Truth of settlement; dispute resolution |
| Integrity of hash chains / checkpoints | Tamper evidence |
| Verified directory entries and payment destinations | Fraudsters impersonate trusted organisations |
| Verification documents / PII | NDPA obligations; identity theft |
| Admin credentials and capabilities | Abuse = systemic fraud |
| Payment provider credentials / webhooks | Unauthorised fiat movement or fake settlement |
| User trust / availability | Reputational and financial harm |

---

## 3. Actors

- **Honest user / merchant / organisation** — wants correct settlement.
- **Opportunistic fraudster** — sends fake receipts, edits files, claims non-payment.
- **Impersonator** — registers lookalike profiles, swaps destination details.
- **Malicious or compromised end-user device** — malware, key extraction, screen
  overlay, clipboard tampering.
- **Network attacker** — MITM, replay, dropped responses.
- **Malicious insider / administrator** — attempts silent balance edits, history
  erasure, arbitrary approvals.
- **External attacker with infrastructure access** — compromised API server, DB,
  backups, CI/CD, dependency supply chain.
- **Compromised provider / partner** — bad webhooks, settlement confusion.
- **Coercive party / physical attacker** — forces a user to transfer.

---

## 4. Trust boundaries

1. **User device ↔ IBOT backend** (untrusted network; TLS; signed requests; device keys never leave device).
2. **IBOT backend ↔ ledger database** (SQL; DB compromise is assumed possible; tamper evidence must exist).
3. **IBOT ↔ external payment provider** (authenticated APIs/webhooks; provider is fiat settlement authority).
4. **Back office (admin) ↔ production systems** (separate identities, RBAC, audited actions, no balance-write path).
5. **Directory public view ↔ private payment destination storage** (least privilege separation).
6. **Offline device ↔ offline device** (completely untrusted channel; files are copyable).

---

## 5. Threat register

Legend: **Now** = implemented and tested in Phase 1. **Phase N** = planned control.
Residual risk is what remains after the stated controls.

| ID | Threat | Category | Impact | Controls | Status / residual |
|---|---|---|---|---|---|
| T01 | **Fake receipt / screenshot** shown as proof of payment | Spoofing | User ships goods for no money | Core rule: settlement comes only from ledger/provider status. Explorer/API return authoritative `settled` per ledger. External payments: provider-confirmed webhook + signed receipt **[Phase 9]**. | Protocol rule now; UI/provider enforcement Phase 9. Residual: user disables verification and trusts image — education + receipt verification feature. |
| T02 | **Altered `.IBT` envelope / transaction file** (amount, recipient, expiry) | Tampering | Theft/overpayment | AES-256-GCM authenticated encryption + Ed25519 signatures over canonical bytes; recipient binding in inner plaintext and AAD; strict parsing rejects unknown fields **[spec now; impl Phase 4/5]**. Signed transfer envelope implemented now. | Now (transfers); Phase 4/5 (files). Residual: compromised sender/recipient keys. |
| T03 | **Replay / duplicate redemption** of the same payment | Replay / elevation | Double spend | Deterministic `tx_id` + `UNIQUE`; sender nonce single-use; idempotent resubmission returns original without re-crediting **[now]**. Reserved envelopes consumed once in ledger; envelope registry **[Phase 5]**. | Now for transfers. Residual: none for ledger-settled IBT; offline Class B checks remain conditional. |
| T04 | **Offline double-spend** between disconnected devices | Tampering / fraud | Merchant gives goods for unsettled value | Offline value treated as **provisional**; Class A online reservations for finality; Class B offline cheque bounded amount/expiry, ledger rejects if nonce/balance already consumed; limits + counters on device; UI clearly discloses risk **[Phase 5/6]**. | Design now. Residual: recipient of Class B cheque can lose if sender double-spends offline; capped and disclosed. **Cannot be eliminated without a shared authority or hardware e-cash.** |
| T05 | **Private key extraction / malware on user device** | Information disclosure / spoofing | Full theft of wallet | Phase 3 **[now, Android]**: Ed25519 seed encrypted by non-exportable Android Keystore AES-256-GCM key **and** wrapped in a PIN-bound AES-256-GCM envelope (PBKDF2-HMAC-SHA256 210,000 iterations, separate verifier and encryption keys, random salt/IV, AAD). Vault seed zeroed on lock/auto-lock; local data wiped on reset; both Keystore aliases deleted. Per-transaction authorization requires a biometric-bound Keystore EC P-256 key (0 s validity) or explicit wallet PIN fallback. No private key backup to server. Phase 1 demo keys exist only in memory. | **Implemented Phase 3** for app storage and normal send flow; see T25/T26 for residual risk. Residual: rooted/compromised devices, weak devices without StrongBox or biometric Keystore auth, malware with accessibility/overlay rights, lost device without recovery design, software Ed25519 seed in memory while unlocked. |
| T06 | **API server / process compromise** | Spoofing, tampering | Forged responses, data theft | Server has no private user keys or passwords; transfers require valid Ed25519 signatures so a compromised server cannot move user IBT without keys; TLS; secrets via env/secret manager; least-privilege DB role; signed internal builds **[Phase 8/10 hardening]**. | Signature immunity is now. Residual: compromised server can lie to clients about state until they verify against ledger (mitigation: client verifies hashes/signatures, independent verify endpoint, anchoring); can deny service or leak public/PII data. |
| T07 | **Database admin / insider silently alters balances or history** | Tampering / repudiation | Undetectable theft, erased audit | Append-only triggers; DB role grants INSERT/SELECT only on ledger tables; double-entry recomputation; ledger + audit hash chains; guarded updates; `verify_ledger` detects inconsistencies **[now, except role grants in PG deployment]**. External checkpoint anchoring + WORM audit storage + governance keys **[production hardening]**. | Partial now: catches partial/inconsistent edits (tested). **Residual (explicit):** an actor with full DB write access can rebuild an entire unkeyed chain. Production must anchor tips externally and sign production issuance directives. |
| T08 | **Unauthorised issuance / inflation** | Elevation of privilege | Supply cap broken; value dilution | Fixed cap in code + SQL CHECK + verification; issuance only as ledger tx with audit event; sandbox issuance disabled in production mode; production issuance requires threshold-signed governance directives **[design; NOT implemented]**. | Sandbox now. **Residual until Phase 7/8/10:** no production issuance authorisation exists yet; no real-value deployment permitted before it does. |
| T09 | **Concurrency race / double spend in parallel requests** | Tampering | Overdraft or duplicate settle | Single-writer serialisation (`BEGIN IMMEDIATE`), guarded `UPDATE ... WHERE balance/nonce` with rowcount checks, unique constraints, serialisable transaction + lock in PG design; dedicated concurrency test **[now, SQLite]**. | Now for single-node SQLite; residual relies on correct PG implementation and lock discipline in later phases. |
| T10 | **Impersonation / fake directory profile** | Spoofing | Payment to attacker | Permissioned directory; verification before privileges; badge states; official name/identity; lookalike-name checks and sanctions screening **[Phase 7]**. Wallet address epoxied to public key; addresses checksummed `ibt1…` **[now]**. | Keys/addresses now. Residual: social engineering; profile review quality; typosquatting mitigated by directory search + verification badges, not eliminated. |
| T11 | **Organisation payment-destination swap (BEC/account takeover)** | Tampering | Redirected payments | MFA (phishing-resistant where possible); multi-person approval for destination changes; notifications to all admins; bank-account ownership verification; destination-change history; temporary payment restrictions after suspicious change; change limits/cooldowns **[Phase 7/9]**. Private destination storage separate from public directory **[design]**. | Planned. Residual: collusion of approvers, compromised admin endpoints — addressed by audit + fraud monitoring. |
| T12 | **Account takeover: SIM swap / OTP interception / credential stuffing** | Spoofing | Wallet/account hijack | Phase 1 has no passwords/OTP to attack (key-based). Later: Argon2id password hashing, rate limiting, device-bound sessions, push/biometric approvals, authenticator/TOTP or passkeys preferred over SMS OTP, alerts on new-device/session **[Phase 2/7]** . | Design. Residual: SMS OTP is inherently weak; minimised in design. |
| T13 | **Malicious admin / verification officer approves or suspends improperly** | Elevation / repudiation | Fraudulent entities verified; legitimate users blocked | RBAC with separated duties; every admin action audited immutably with actor/reason; no admin balance-edit or history-erase capability; review sampling/dual control for high-risk approvals; appeals **[Phase 8]**. | Planned. Residual: collusion; audit quality; super-admin key compromise (mitigate with split trust and anchoring). |
| T14 | **Verification PII leak / misuse** | Information disclosure | Identity theft, regulatory breach | Private document storage encrypted, least-privilege access, access logging, minimisation, retention limits, NDPA compliance and data-subject handling, vendor due diligence **[Phase 7/10]**. Never expose private banking data in directory **[design]**. | Planned. Residual: third-party KYC vendor breach; insider access misuse. |
| T15 | **Rejected fraud attempts not durably logged** | Repudiation / detection gap | Repeat attempts invisible | Phase 1 returns error codes; no persisted rejected-attempt events. Phase 7/8 adds security-event pipeline (rate-limited, immutable) and fraud-engine signals. | **Known Phase 1 gap.** Mitigated by reverse-proxy logs later; not claimed now. |
| T16 | **Transaction metadata / privacy exposure** | Information disclosure | User financial privacy loss | Phase 1 ledger reads are public spot data of simulated network; addresses pseudonymous. Production: authenticated scoped endpoints, no PII on ledger, encrypted memos later, rate limiting, directory privacy separation **[Phase 7+]** . | Known limitation now; no real user data should be on Phase 1 public API. |
| T17 | **Denial of service / spam of signed zero-value or tiny transfers** | DoS | Availability, ledger bloat | Fees are zero in v1; limits per wallet/IP, request size caps, rate limiting, PoW/fee policy reserved for future consideration **[Phase 8/10]**. | Residual: ledger bloat and spam are possible in Phase 1; acceptable for local/simulated deployment only. |
| T18 | **Supply-chain / dependency compromise** | Tampering | Backdoored code | Pin dependencies, lockfiles, review updates, minimal dependencies, CodeQL/dependency scanning, reproducible Android build, signed releases **[Phase 10/CI]**. | Planned. Residual: ecosystem compromise; mitigations limited. |
| T19 | **Backup theft / stale restore / rollback** | Information disclosure / tampering | Key/PII leak; double settlement after restore | Encrypted backups, restricted access, audited restores, restore tests, wallet nonce monotonicity prevents replaying old signed transfers on a restored ledger unless entire state rolled back; external anchoring detects rollback (visible fork/older tip) **[production hardening]**. | Design. Residual without anchoring: silent DB rollback to earlier state. |
| T20 | **Clock manipulation / expiry abuse** | Tampering | Expired envelopes accepted or valid rejected | Ledger uses server `committed_at` and ledger order; client `created_at` is informational. Envelope expiry will be checked against ledger/server time for reservations and against signed expiry + server time on claim **[Phase 4/5]**. | Design; server ordering already now. Residual: offline devices cannot know true time — expiry display is advisory until online check. |
| T21 | **Lost key / forgotten credentials** | Denial | User permanently loses funds | Self-custody means no server key recovery. Future: explicit social/guardian recovery or device migration flows designed with fraud controls; if custodial features are ever offered they must be separately disclosed and regulated. | Accepted limitation. No fake "recovery" backdoor in Phase 1. |
| T22 | **Fake/cloned wallet application** | Spoofing | Key theft, fake receipts | Signed releases, Play Integrity/attestation checks where available, published app signing fingerprint, in-app display of server-verified data, education **[Phase 2/10]**. | Planned. Residual: sideloaded clones — user education + attestation signals. |
| T23 | **Coercion / physical duress** | Violation of consent | Forced transfer | No technical prevention; future plannable features (duress PIN with delayed/limited withdrawals) are policy choices with abuse trade-offs; must not be advertised as solved. | Accepted residual. |
| T24 | **Provider integration errors: fake settlement, webhook forgery, duplicate capture** | Spoofing / replay | Real money loss or false "settled" | Webhook signature verification, timestamp/replay windows, idempotency keys, authoritative status polling before `SETTLED`, reconciliation job, no client-side receipt trust, provider contracts and certifications **[Phase 9]** . | Planned. Residual: provider outage/error, insider fraud at provider, scheme reversal rules. |
| T25 | **Offline brute force of the 6-digit wallet PIN** | Information disclosure | Wallet seed recovery from stolen preferences + Keystore access | **[Phase 3 now]** PIN envelope uses random 16-byte salt, 210,000 PBKDF2-HMAC-SHA256 iterations, split encryption/verifier keys, AES-256-GCM with tag, constant-time verifier check, and persistent 5-attempt lockout (30 s → 300 s). PIN is layered with a non-exportable Keystore key so device Keystore access is also required. | Partially mitigated. **Residual:** 1,000,000 PIN space; attacker with unlocked device, app-process control, or Keystore access can brute force offline at PBKDF2 cost. Lockout is app-enforced, not hardware-enforced. Not suitable for large real balances without stronger user secret/biometric-bound hardware key. |
| T26 | **Malicious or compromised wallet process bypasses UI authentication and signs with the in-memory Ed25519 seed** | Elevation / spoofing | Unauthorized simulated transfer from unlocked session | **[Phase 3 now]** Seed is decrypted only after PIN envelope + Keystore, zeroed on lock/45 s background auto-lock, and every Send requires fresh biometric Keystore signature or PIN confirmation. Keystore EC key has 0 s auth validity and is invalidated on biometric enrollment. | Partial. **Residual:** Ed25519 is a software key in app memory while unlocked; a compromised process can call it directly or wait for an unlocked session, and the ledger does not require the local Keystore authorization signature. Keystore auth is perfunctory against full process compromise; server-side device-auth binding is a future protocol change. |

---

## 6. Invariants → controls → tests (Phase 1)

| Invariant | Control | Test evidence |
|---|---|---|
| Integer-only money, no floats | Strict parser, `type(x) is int`, canonical JSON rejects floats | `test_money.py`, `test_crypto.py::test_canonical_json_rejects_floats_and_non_json`, `test_protocol.py` |
| Transfers need a valid Ed25519 signature for the claimed sender | Signature over domain-separated canonical payload, verified against registered key | `test_protocol.py`, `test_ledger.py::test_forged_signature_rejected` |
| Tampering changes identity or breaks signature | Deterministic `tx_id`, strict field set, canonical signing | `test_protocol.py::test_tampering_breaks_signature_even_if_tx_id_is_recomputed` |
| Replay cannot double-credit | Nonce single-use within serialised write; identical resubmit idempotent | `test_ledger.py::test_duplicate_envelope_is_idempotent`, `test_nonce_prevents_replay_and_out_of_order_spend` |
| No overdraft | Balance check + guarded UPDATE + SQL CHECK + no client balance trust | `test_ledger.py::test_insufficient_funds_leaves_state_unchanged`, `test_database_constraints_block_negative_wallet_balance` |
| Fixed supply cap | Code check, SQL CHECK, `verify_ledger` | `test_ledger.py::test_supply_cap_is_enforced` |
| No double spend under concurrency | `BEGIN IMMEDIATE`, guarded updates | `test_ledger.py::test_concurrent_double_spend_attempt_only_settles_once` |
| Double-entry balances match entries; zero-sum; supply = wallet total | Engine + `verify_ledger` | `test_ledger.py::test_tampering_is_detected_by_verify_ledger`, `test_balance_tampering_is_detected` |
| History is append-only | SQLite triggers; PG triggers + grants | `test_ledger.py::test_ledger_tables_are_immutable` |
| Audit chain intact | Audit hash chain verification | `test_ledger.py::test_audit_tampering_is_detected` |
| No private key exposure | Server protocol only handles public keys/signatures; keypair not exportable | `test_crypto.py::test_keypair_repr_does_not_expose_secrets` |

Run with `cd backend && python -m pytest -q`.

---

## 7. What IBOT does **not** claim (Phase 1)

- That simulated IBT has any monetary value, liquidity or peg.
- That IBT can be settled finally between two phones that are both offline with no
  shared trusted mechanism.
- That every ordinary Android phone has a secure element or hardware monotonic
  counter, or that Keystore is unbreakable on compromised devices.
- That a screenshot, PDF or copied `.IBT` file is payment proof.
- That a hash chain alone makes database history immutable against a fully
  privileged DB administrator. (External anchoring is required and planned.)
- That an administrator can never be malicious; the guarantee is procedural and
  audit-based: no balance/history edit capability, separated roles, immutable
  audit, and dual control.
- That Phase 1 supplies authentication/authorisation, rate limiting, privacy
  controls or regulatory compliance. **It must not be exposed to the public
  internet or hold real user data as-is.**

---

## 8. Residual-risk register (top items)

| Risk | Severity | Treatment before real money |
|---|---|---|
| Full DB-admin chain rewrite | High | External signed checkpoint anchoring (WORM/transparency log); split DB/master-key custody; monitoring of tip divergence |
| Unauthenticated sandbox issuance | High (if mis-deployed) | Production mode disables issuance; production issuance requires threshold governance signatures; deploy-time config assertions and monitoring |
| Offline Class B cheque double-spend | Medium | Reservation-first UX; bounded limits/expiry; clear provisional labelling; loss caps; optional online verification at handover |
| Android Keystore variability / rooted devices | Medium–High | StrongBox/TEE detection and surfacing; Play Integrity; risk-based limits; user guidance |
| Phishing / fake app distribution | High | Signed builds, published fingerprint, directory badges, user education, attestation signals |
| Provider webhook forgery / mis-settlement | High | Signature verification, status polling authority, idempotency, reconciliation, contractual SLAs |
| SMS OTP weakness | Medium | Prefer passkeys/authenticator/biometric device approvals; SMS only as fallback with risk controls |
| Key loss with no recovery | Medium | Explicit recovery design (Phase 5+) with multi-factor/guardian approval and delays; never silent admin recovery |
| PII concentration in verification service | High | Encryption, least privilege, retention limits, vendor contracts, NDPA DPIA before Phase 7 go-live |
| Rejected-attempt logging gap | Medium | Phase 7/8 security-event pipeline; interim reverse-proxy retention |

---

## 9. Production gates (must all be true before real money)

1. Independent penetration test and code audit of backend, Android app, envelope
   implementation and admin portal (Phase 10); critical/high findings closed.
2. Production issuance governance implemented and tested (threshold signing, no
   single party issuance, cap + audit verification).
3. PostgreSQL adapter with serialisable/guarded commit path and role separation
   deployed; concurrency and chaos tests pass; backups + restore drills pass.
4. External checkpoint anchoring live and monitored.
5. Directory/verification workflows, NDPA data-protection impact assessment,
   retention and data-subject processes approved by counsel; applicable CBN/SEC
   or payment-service licensing/partner requirements confirmed.
6. Payment provider agreements, webhook verification, reconciliation and dispute
   handling tested in sandbox/certification environment.
7. Incident response, key compromise, fraud-reporting and customer-support runbooks
   exercised.
8. Clear user disclosures on risk, custody model, offline provisional credit and
   fees; no misleading settlement language in UI.
