# IBOT Monetary Protocol v1 (Phase 1)

Status: **implemented and tested** in `backend/ibot/` (`money.py`, `crypto.py`,
`protocol.py`, `ledger.py`). This document is the normative description of the
protocol as coded. Anything labelled *future* is design, not current behaviour.

---

## 1. Constants

| Parameter | Value |
|---|---|
| Name | IBOT Coin |
| Symbol | IBT |
| Decimal precision | 8 |
| Atomic unit | 1 unit = 10⁻⁸ IBT; 1 IBT = 100,000,000 units |
| Maximum supply | 21,000,000 IBT = 2,100,000,000,000,000 units |
| Signed-64-bit headroom | 2.1 × 10¹⁵ ≪ 9.22 × 10¹⁸ (int64) |
| Protocol version (`v`) | 1 |
| Fee in v1 | exactly 0 |
| Exchange value | none assigned; market value is separate from supply |

**No artificial value.** IBOT does not peg, guarantee or target any fiat value for
IBT. Any later market price is outside the protocol. Phase 1 uses simulated IBT
with no monetary value.

### Integer-only accounting

All amounts on the wire, in signatures, in the database and in arithmetic are
**integer atomic units**. Python floats are rejected at every boundary:

- `money.parse_ibt()` accepts only a strict decimal string
  (`^(0|[1-9]\d{0,14})(\.\d{1,8})?$`), no signs, exponents, separators or whitespace.
- `money.validate_units()` accepts only `type(x) is int` (booleans rejected).
- `crypto.canonical_json()` raises `CryptoError` if any float appears anywhere in a
  structure being signed or hashed.
- API request models are strict and forbid extra fields.

---

## 2. Supply and issuance

- Total issued supply is defined as `-balance("sys:issuance")`, where
  `sys:issuance` is the sole system issuance account. Its balance can never be
  positive and can never go below `-MAX_SUPPLY_UNITS` (enforced by a SQL `CHECK`).
- **No transfer can change the issued supply.** Every transfer debits the sender
  and credits the recipient by the same amount, so `sum(all balances) = 0` always
  holds; wallet balances therefore always equal issued supply.
- **Issuance is a ledger transaction** of type `issue`, from `sys:issuance` to a
  wallet, carrying a unique `issuance_id`. It is subject to the cap check
  `already_issued + amount <= MAX_SUPPLY_UNITS`.
- **Phase 1 sandbox issuance:** only available when `Ledger(mode="sandbox")`
  (the default for local development). `IBOT_MODE=production` disables it and the
  API returns `403 SANDBOX_ONLY`. Sandbox issuance is unauthenticated and exists
  to create simulated balances for development. It is not a production issuance
  mechanism.
- **Future production issuance (not implemented):** issuance events must be
  authorised by a governance directive signed by a threshold of independent
  issuance-authority keys (distinct from administrator accounts), committed as a
  ledger transaction, bounded by the cap, and recorded in the audit chain. No
  single administrator or application server may issue. A published schedule or
  policy will govern amounts; the protocol itself only enforces the fixed cap.

There is no burn mechanism in v1. *Future:* a burn transaction to `sys:issuance`
would reduce circulating supply without increasing headroom above the cap; it
must be modelled explicitly before being enabled.

---

## 3. Accounts and identities

### System accounts

| Account ID | Kind | Purpose |
|---|---|---|
| `sys:issuance` | system | Counter-account for issuance; balance ≤ 0; floor −2.1 × 10¹⁵ units |

System accounts have no public key and cannot sign transfers. Wallets cannot send
to system accounts; only `issue` transactions debit `sys:issuance`.

### Wallet identities

A wallet is an Ed25519 keypair generated on the client. The private key never
leaves the client (on Android it is intended to be generated and used inside
Android Keystore/StrongBox, Phase 2/3).

- Raw Ed25519 public key: 32 bytes, transmitted as canonical unpadded base64url.
- Wallet address (`wallet_id`), computed locally:
  1. `body = 0x1B || blake2b-160(public_key)` (21 bytes)
  2. `checksum = sha256("IBOT-ADDR-V1" || body)[0:4]` (4 bytes)
  3. `wallet_id = "ibt1" + lowercase(unpadded(base32(body || checksum)))`
  - 25-byte payload → 40 base32 characters → 44-character address.
- Address parsing verifies prefix, length, canonical lowercase encoding, checksum,
  version and canonical re-encoding. A typo cannot silently become another address.

### Registration (proof of possession)

`POST /v1/wallets` body:

```json
{"public_key": "<b64url 32 bytes>", "signature": "<b64url>", "label": "optional ≤64 chars"}
```

Signature covers `"IBOT-WALLET-REGISTER-V1\n" + wallet_id + "\n" + public_key_b64`.
The ledger derives `wallet_id` from `public_key`, verifies the signature, then
creates the wallet with balance 0, `next_nonce = 0`, `status = active`. Repeated
registration of the same key is idempotent (returns the existing wallet). The
private key is never sent to the server.

---

## 4. Canonical serialization

All signed/hashed structures are encoded with **IBOT canonical JSON**:

- object keys sorted lexicographically, no whitespace (`separators=(",",":")`)
- UTF-8, `ensure_ascii=False`
- only `null`, `bool`, `str`, `int`, lists, and string-keyed objects
- **no floats**, no NaN/Infinity, no duplicate keys
- maximum nesting enforced (16)

Different bytes than a wallet displayed means a different signature; wallets must
canonicalise exactly this way.

---

## 5. Transaction: signed transfer

### Wire format (submit as the body of `POST /v1/transactions`)

```json
{
  "tx": {
    "v": 1,
    "type": "transfer",
    "from": "ibt1…",
    "to": "ibt1…",
    "amount_units": 12550000000,
    "fee_units": 0,
    "nonce": 0,
    "created_at": "2026-12-30T12:00:00.000Z"
  },
  "tx_id": "tx_<64 hex>",
  "signature": "<base64url Ed25519>"
}
```

| Field | Rule |
|---|---|
| `v` | integer, exactly `1` |
| `type` | `"transfer"` |
| `from`, `to` | valid `ibt1…` wallet addresses, distinct (self-transfer rejected) |
| `amount_units` | integer, `1 ≤ amount ≤ 2,100,000,000,000,000` |
| `fee_units` | integer, exactly `0` in v1 |
| `nonce` | integer, `0 ≤ nonce ≤ 2^53−1`; must equal sender's `next_nonce` |
| `created_at` | `YYYY-MM-DDTHH:MM:SS[.ffffff]Z` (client clock; informational — the ledger orders by server `seq` and stamps `committed_at` server-side) |
| `tx_id` | `"tx_" + hex(sha256("IBOT-TXID-V1\n" || canonical_json(tx)))` |
| `signature` | Ed25519 over `"IBOT-TX-V1\n" || canonical_json(tx)` by the key whose address equals `from` |

The envelope must contain exactly the keys shown (no extra fields). Unknown
fields make the payload invalid rather than silently ignored.

### Nonce and replay protection

- Each wallet starts at `next_nonce = 0`. A settled transfer increments the
  sender's `next_nonce` by exactly one in the same database transaction as the
  balance change.
- A previously settled envelope resubmitted byte-for-byte is **idempotent**:
  the ledger returns the original transaction record with `created=false` and
  `duplicate=true` without touching balances. This makes network retries safe.
- Any *different* envelope reusing an already-consumed nonce (or a future nonce)
  is rejected with `NONCE_MISMATCH`. Two different transfers can therefore never
  both spend the same nonce, even under concurrent submission.
- Because `tx_id` is derived from the unsigned payload, an attacker cannot present
  the same `tx_id` with different content. A modified amount changes `tx_id`
  (`TX_ID_MISMATCH`) and also breaks the signature (`INVALID_SIGNATURE`).

### Why no client-chosen `tx_id` / nonce omission

Deterministic IDs + sequence nonces give idempotency and total replay ordering
without server-side sessions. The sender must know its own `next_nonce`; wallets
fetch it from `GET /v1/wallets/{id}/balance` (later, wallets maintain it locally
and reconcile on sync).

---

## 6. Ledger commit algorithm

All steps occur inside one serialised write transaction (`BEGIN IMMEDIATE` in
SQLite; serialisable transaction or advisory lock + guarded updates in
PostgreSQL). Any failure rolls everything back.

1. Validate envelope structure, fields, addresses, timestamp, `tx_id` derivation.
2. Look up `transactions.id = tx_id`.
   - Exists with identical canonical payload → return it idempotently (`created=false`).
   - Exists with different payload → `409 TX_ID_CONFLICT` (unreachable for valid signatures; defensive).
3. Load sender; must be a wallet (404/403). Verify Ed25519 signature against the
   sender's registered public key (`INVALID_SIGNATURE`).
4. Load recipient; must be an active wallet (404/403).
5. Check `tx.nonce == sender.next_nonce` (`409 NONCE_MISMATCH`).
6. Check `sender.balance_units >= amount + fee` (`409 INSUFFICIENT_FUNDS`).
7. Guarded sender update:
   `SET balance = balance − total, next_nonce = next_nonce + 1
    WHERE id = sender AND status = 'active' AND next_nonce = :nonce AND balance >= total`.
   Row count must be 1.
8. Guarded recipient update: `SET balance = balance + amount WHERE id = recipient AND status = 'active'`. Row count must be 1.
9. Read previous ledger tip (`seq`, `hash`); `seq = prev.seq + 1`;
   `prev_hash = prev.hash` (or 64 zeros for the first transaction).
10. Compute `committed_at` (server UTC, ms) and the ledger hash (§8); insert the
    `transactions` row; insert two `entries`:
    debit sender `−amount`, credit recipient `+amount`.
11. Append an audit event (`tx.settled`, actor = sender) to the hash-chained audit log.
12. `COMMIT`.

Settlement finality for **IBT on the IBOT ledger** means *committed in this
ledger*. IBT transactions are never reordered and never rolled back; a mistake
can only be corrected by a new, auditable compensating transaction in a future
protocol version (reversal), never by editing history. This says nothing about
external fiat payments, which have their own provider settlement states
(Phase 7/9).

---

## 7. Simulated issuance transaction (sandbox)

Payload (`signed_payload` column, canonical JSON):

```json
{
  "v": 1,
  "type": "issue",
  "to": "ibt1…",
  "amount_units": 50000000000,
  "issuance_id": "iss_<32 hex>",
  "issued_by": "sandbox"
}
```

`tx_id = "tx_" + hex(sha256("IBOT-ISSUE-V1\n" || canonical_json(payload)))`.
Issuance transactions have no signature/nonce in Phase 1; they exist only in
sandbox mode. `issuance_id` is unique: retrying the same id and payload is
idempotent; reusing it with different parameters returns `409 ISSUANCE_CONFLICT`.
The generated transaction debits `sys:issuance` and credits the recipient, checks
the cap, and appends an audit event with severity `warning`.

---

## 8. Hash chains

### Ledger chain (one per `transactions` row)

```
H_tx = sha256( "IBOT-LEDGER-V1\n" || canonical_json({
  "v": 1,
  "prev_hash": <previous tx hash or 64 zeros>,
  "seq": <global sequence, 1-based, contiguous>,
  "tx_id", "type", "from", "to", "amount_units", "fee_units",
  "nonce", "issuance_id", "client_created_at", "committed_at",
  "signature", "payload_sha256": sha256(signed_payload bytes)
}) )
```

`seq` is assigned by the engine inside the write lock (max + 1), not by an
auto-increment sequence that could skip on rollback. The DB has a `UNIQUE` index
on `hash` and `id`.

### Audit chain (one per `audit_log` row)

```
H_audit = sha256( "IBOT-AUDIT-V1\n" || canonical_json({
  "v": 1, "prev_hash", "seq", "id", "created_at", "actor",
  "event_type", "severity", "details"   // details is the canonical JSON string
}) )
```

Audit events include `wallet.registered`, `tx.settled`, `issuance.sandbox` in
Phase 1; later phases add admin, verification and fraud events. Rejected requests
are not written to the audit table in Phase 1 (see threat model gap TM-15).

**Threat model note:** these are unkeyed (public) hash chains. They detect
partial modification, corrupted rows and inconsistent edits, but an actor with
full write access to the database can recompute an entire replacement chain. See
`docs/threat-model.md` (tamper-evidence and external anchoring).

---

## 9. `verify_ledger()` algorithm

`GET /v1/ledger/verify` (read-only) recomputes everything from stored rows:

1. Transactions ordered by `seq`: contiguous sequence, `prev_hash` links, recomputed
   `H_tx` equals stored `hash`.
2. `signed_payload` parses and re-verifies:
   - transfer: envelope structure, `tx_id` matches unsigned payload, stored
     from/to/amount/fee/nonce/created_at/signature match the signed payload,
     Ed25519 signature verifies against sender's registered public key, sender
     nonces are exactly `0,1,2,…` in ledger order;
   - issue: payload valid, `issued_by == "sandbox"`, `tx_id` derived from payload,
     `from_account == sys:issuance`, stored fields match.
3. `entries`: each transaction has exactly two entries (debit −amount on `from`,
   credit +amount on `to`), summing to zero.
4. Accounts: every stored balance equals the sum of its entries; wallet balances
   non-negative; `next_nonce` equals expected nonce count; system issuance balance
   ∈ `[−MAX_SUPPLY_UNITS, 0]`; no orphan entries.
5. Supply invariants: `sum(entries) = 0`; `wallet_total == issued`;
   `0 ≤ issued ≤ MAX_SUPPLY_UNITS`.
6. Audit chain: contiguous `seq`, `prev_hash` links, recomputed `H_audit`,
   including the `details` string as stored.

Returns `{valid, issues[], checked{transactions,accounts,audit_events},
supply_units, supply_ibt, max_supply_units, ledger_tip_hash, audit_tip_hash}`.
It is a full-scan ground-truth audit, not a fast path; production will add
incremental verification and anchored checkpoints.

---

## 10. Error codes

| Code | HTTP | Meaning |
|---|---|---|
| `INVALID_REQUEST` | 400 / 422 | Malformed structure, wrong fields/types, bad timestamp, bad label, bad limit |
| `INVALID_ADDRESS` | 400 | Bad `ibt1…` address (prefix, length, checksum, encoding) |
| `SELF_TRANSFER` | 400 | `from == to` |
| `INVALID_AMOUNT` | 400 | Amount zero/negative/too large/wrong type |
| `INVALID_FEE` | 400 | Non-zero fee in v1 |
| `UNSUPPORTED_VERSION` | 400 | `v != 1` |
| `TX_ID_MISMATCH` | 400 | `tx_id` does not match the payload |
| `INVALID_SIGNATURE` | 400 | Ed25519 signature invalid for claimed sender/registration |
| `INVALID_PUBLIC_KEY` | 400 | Registration public key malformed |
| `ACCOUNT_FROZEN` | 403 | Sender or recipient is not `active` |
| `SANDBOX_ONLY` | 403 | Sandbox issuance attempted in production mode |
| `UNKNOWN_ACCOUNT` | 404 | Wallet not found |
| `UNKNOWN_TRANSACTION` | 404 | Transaction not found |
| `TX_ID_CONFLICT` | 409 | Same `tx_id`, different payload (defensive) |
| `NONCE_MISMATCH` | 409 | Stale, replayed or out-of-order nonce |
| `INSUFFICIENT_FUNDS` | 409 | Sender balance below amount + fee |
| `SUPPLY_CAP_EXCEEDED` | 409 | Issuance would exceed 21,000,000 IBT |
| `ISSUANCE_CONFLICT` | 409 | `issuance_id` reused with different parameters |
| `CONCURRENT_MODIFICATION` | 409 | Guarded update lost a race (defensive; rollback) |
| `WALLET_CONFLICT` | 409 | Wallet identity conflict (defensive) |

Protocol/library errors mirror these codes (`ProtocolError.code`); the ledger
wraps them in `LedgerError(response_code, message, http_status)`.

---

## 11. Reserved for future protocol versions

- `fee_units > 0` (fee accounting and treasury policy)
- transfer types `reserve`, `release`, `claim` for reserved `.IBT` envelopes (Phase 4/5)
- expiry fields on claimable instructions
- reversal/compensation transaction type referencing the original `tx_id`
- encrypted memo / payment reference
- multi-signature accounts (organisation approval policies)
- governance-signed issuance directives (production)
- checkpoint signatures anchored outside the primary database
