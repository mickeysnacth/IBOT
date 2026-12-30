# IBOT Database Schema

Two equivalent DDL files exist:

| File | Target | Status |
|---|---|---|
| `backend/ibot/schema/sqlite.sql` | SQLite 3.37+ (STRICT tables), single-node dev/reference | Executed by the Phase 1 code and tests |
| `sql/schema.postgres.sql` | PostgreSQL 14+ production service | DDL provided; repository adapter not yet implemented |

Both use `TEXT` for timestamps in strict ISO-8601 UTC form. This is deliberate:
the hash chains cover time strings, so the stored representation must be stable and
identical across engines. Application code always sets timestamps.

All amounts are `INTEGER`/`BIGINT` atomic units (1 IBT = 10⁸ units, supply cap
2,100,000,000,000,000 units). The cap is also embedded in SQL `CHECK` constraints
as defence in depth.

---

## 1. Entity overview

```
accounts (1) ─────< entries >───── (1) transactions
   │  id, kind,         tx_id,          │  seq, id, type
   │  public_key,       account_id,     │  from_account, to_account
   │  status, balance,  delta_units,    │  amount_units, fee_units
   │  next_nonce        entry_type      │  nonce, issuance_id
   │                                    │  prev_hash, hash
   └─ referenced by transactions.from/to_account
                                        
audit_log (independent hash chain)       meta (schema_version)

Future (not yet created): users/devices, verification_cases, directory_profiles,
envelope_reservations, payment_intents, provider_events, admin_roles, fraud_cases,
notifications, support_cases.
```

Every transaction row has exactly two `entries`: the debit on `from_account` and
the credit on `to_account`. `accounts.balance_units` is a cache of
`SUM(entries.delta_units)` for that account; `verify_ledger()` recomputes it and
fails if it differs.

---

## 2. Tables

### `meta`

| Column | Type | Notes |
|---|---|---|
| `key` | TEXT PK | e.g. `schema_version` |
| `value` | TEXT NOT NULL | `"1"` |

### `accounts`

| Column | Type | Constraints / meaning |
|---|---|---|
| `id` | TEXT PK | `ibt1…` wallet address or `sys:issuance` |
| `kind` | TEXT NOT NULL | `wallet` or `system` |
| `public_key` | TEXT UNIQUE | canonical base64url Ed25519 public key; required for wallets, NULL for system accounts |
| `status` | TEXT NOT NULL | `active` or `frozen` (default `active`) |
| `balance_units` | INTEGER NOT NULL DEFAULT 0 | cached balance; `CHECK (kind = 'system' OR balance_units >= 0)` |
| `next_nonce` | INTEGER NOT NULL DEFAULT 0 | next expected outgoing transfer nonce |
| `label` | TEXT | optional display label (≤ 64 chars enforced by app) |
| `created_at` | TEXT NOT NULL | server UTC timestamp |
| extra checks | | `sys:issuance` must be a system account and `balance_units >= -2100000000000000` |

`accounts` is mutable only through the ledger engine: balance and nonce move
together with inserted entries in the same transaction. Status/label changes will
be administrator actions recorded in `audit_log` (Phase 8).

### `transactions` (append-only)

| Column | Type | Constraints / meaning |
|---|---|---|
| `seq` | INTEGER PK AUTOINCREMENT | global ledger order, assigned explicitly by the engine inside the write lock (`max+1`), 1-based contiguous |
| `id` | TEXT NOT NULL UNIQUE | `tx_` + 64 hex: deterministic id derived from signed payload |
| `type` | TEXT NOT NULL | `transfer` or `issue` |
| `from_account` | TEXT NOT NULL FK→accounts(id) | for issue: `sys:issuance` |
| `to_account` | TEXT NOT NULL FK→accounts(id) | recipient wallet |
| `amount_units` | INTEGER NOT NULL | `CHECK (amount_units > 0 AND amount_units <= 2100000000000000)` |
| `fee_units` | INTEGER NOT NULL DEFAULT 0 | `CHECK (fee_units >= 0)`; always 0 in v1 |
| `nonce` | INTEGER NULL | transfer: ≥ 0 and ≤ 2^53−1; issue: NULL |
| `issuance_id` | TEXT UNIQUE NULL | issue only (`iss_` + 32 hex) |
| `client_created_at` | TEXT NULL | informational client timestamp (covered by signature) |
| `committed_at` | TEXT NOT NULL | authoritative server timestamp (covered by ledger hash) |
| `signature` | TEXT NULL | Ed25519 signature (transfer only) |
| `signed_payload` | TEXT NOT NULL | canonical JSON signed by the sender (transfer) or issuance payload |
| `prev_hash` | TEXT NOT NULL | previous ledger tip hash, 64 zeros for first |
| `hash` | TEXT NOT NULL UNIQUE | ledger chain hash |
| shape checks | | `from_account <> to_account`; transfer ⇒ signature+nonce, no issuance_id; issue ⇒ no signature/nonce, issuance_id present |

### `entries` (append-only)

| Column | Type | Constraints / meaning |
|---|---|---|
| `id` | INTEGER PK AUTOINCREMENT | insertion order |
| `tx_id` | TEXT NOT NULL FK→transactions(id) | owning transaction |
| `account_id` | TEXT NOT NULL FK→accounts(id) | affected account |
| `delta_units` | INTEGER NOT NULL | non-zero; negative = debit, positive = credit |
| `entry_type` | TEXT NOT NULL | `debit` or `credit` |

Constraint ties sign to type:
`(entry_type='debit' AND delta_units<0) OR (entry_type='credit' AND delta_units>0)`.

### `audit_log` (append-only)

| Column | Type | Constraints / meaning |
|---|---|---|
| `seq` | INTEGER PK AUTOINCREMENT | contiguous, assigned by engine |
| `id` | TEXT NOT NULL UNIQUE | `aud_` + 24 hex random |
| `created_at` | TEXT NOT NULL | server UTC |
| `actor` | TEXT NOT NULL | wallet id, `"sandbox"`, or later admin/directory actor id |
| `event_type` | TEXT NOT NULL | e.g. `wallet.registered`, `tx.settled`, `issuance.sandbox` |
| `severity` | TEXT NOT NULL | `info`, `warning`, `critical` |
| `details` | TEXT NOT NULL | canonical JSON object serialised as text |
| `prev_hash` | TEXT NOT NULL | previous audit hash / 64 zeros |
| `hash` | TEXT NOT NULL UNIQUE | audit chain hash |

### Indexes

- `entries(tx_id)`, `entries(account_id, id)`
- `transactions(from_account, seq)`, `transactions(to_account, seq)`
- unique indexes already implied by PK/UNIQUE on `transactions.id`, `transactions.issuance_id`, `transactions.hash`, `accounts.public_key`, `audit_log.id`, `audit_log.hash`.

---

## 3. Invariants

| # | Invariant | Enforced by |
|---|---|---|
| I1 | `sum(entries.delta_units)` over all entries is 0 | Engine + `verify_ledger` step 4/5 |
| I2 | For every account, `balance_units = SUM(entries for account)` | Engine (guarded updates) + `verify_ledger` |
| I3 | Wallet `balance_units >= 0`; only `sys:issuance` may be negative | SQL `CHECK`, guarded `UPDATE ... WHERE balance >= ?`, `verify_ledger` |
| I4 | `issued = -balance(sys:issuance)` satisfies `0 ≤ issued ≤ 2.1 × 10¹⁵` | Engine cap check, SQL `CHECK`, `verify_ledger` |
| I5 | Each transaction has exactly two entries matching its amount/accounts and summing to zero | Engine + SQL shape checks + `verify_ledger` |
| I6 | Each wallet nonce is used once, in order; `next_nonce` equals count | Engine nonce check, guarded update, `verify_ledger` |
| I7 | Each `tx_id` / `issuance_id` is applied at most once | `UNIQUE` constraints + idempotent lookup inside write lock |
| I8 | Committed transactions, entries and audit events are never updated or deleted through SQL | Append-only triggers; production DB roles revoke UPDATE/DELETE/TRUNCATE |
| I9 | Ledger and audit chains are continuous from 64 zero bytes; each row's hash matches its content | Engine + `verify_ledger` |
| I10 | No two transactions share `(seq)` or a hash; ordering is total | `PRIMARY KEY` / `UNIQUE` |

---

## 4. Concurrency and atomicity (SQLite Phase 1)

- Every write runs in `BEGIN IMMEDIATE` on a fresh connection with
  `busy_timeout=15000`, WAL journaling and `synchronous=FULL`. `BEGIN IMMEDIATE`
  acquires the database write lock *before* the first read, so the "read tip →
  validate → update balances → insert" sequence is serialised across threads and
  processes on the same host.
- Balance changes use guarded `UPDATE` statements with predicates on
  `status`, `next_nonce` and `balance_units`; the engine checks `rowcount == 1`.
- Unique constraints on `transactions.id`, `issuance_id` and hash are the final
  backstop.
- The concurrency test launches two threads that each try to spend the same full
  balance with nonce 0; exactly one settles and `verify_ledger()` stays valid.
- Reads use separate WAL connections and can run concurrently with a writer.

### Production PostgreSQL mapping (not yet wired)

- Acquire a single-writer gate per ledger: `pg_advisory_xact_lock(<ledger_id>)`
  inside a `SERIALIZABLE`/`READ COMMITTED` transaction, or lock a singleton
  `ledger_head` row with `SELECT ... FOR UPDATE`; assign `seq = last.seq + 1`
  explicitly (do **not** rely on a PostgreSQL sequence, which skips values on
  rollback and would break contiguous `seq`).
- Keep guarded `UPDATE` predicates and `UNIQUE` constraints exactly as in SQLite.
- The application DB role must have `SELECT, INSERT` only on `transactions`,
  `entries`, `audit_log`; no `UPDATE/DELETE/TRUNCATE`. Migrations run under a
  separate role. Append-only triggers remain as defence in depth.

---

## 5. Integrity, tamper evidence and limits

- **Triggers** in SQLite (`transactions_no_update`, `..._no_delete`, etc.) abort
  any `UPDATE`/`DELETE` on append-only tables. Tests verify all six statements fail.
- **Hash chains** (ledger + audit) link every row to its predecessor; `verify_ledger`
  recomputes hashes, payload signatures, entries, balances, nonces, and supply from
  stored rows. Tests drop triggers, alter rows/balances/audit records and assert
  verification fails.
- **Limit:** unkeyed hash chains cannot stop an actor who can rewrite every row and
  recompute the whole chain. Phase 1 therefore makes **no claim** that triggers and
  chains stop a fully privileged database administrator. Required production
  controls: external periodic checkpoint anchoring (publish/sign the tip hash to
  WORM storage or an append-only transparency log), database role separation, and
  governance-held admin keys. Issuance signatures in production (not sandbox) are
  also required so fabricated `issue` rows cannot pass verification.
- **No history erasure path exists in the API.** There is no endpoint to edit or
  delete ledger data, and future admin endpoints are designed read/annotate only
  (status and verification changes are new audited events, never edits to
  financial rows).

---

## 6. Retention and growth

- Ledger tables are never pruned. `verify_ledger` is a full scan; for scale,
  production will add periodic signed snapshots/checkpoints and balance snapshots
  while retaining all rows (or WORM archives) for audit.
- `entries` grows two rows per transaction; `audit_log` grows at least one row per
  financial mutation. Indexing strategy targets wallet history and full chain walk.
- SQLite is suitable for development, demos and single-host reference nodes;
  production multi-node service uses PostgreSQL.

---

## 7. Future tables (Phase 2+, outline only)

No future table is created by Phase 1. Planned shape (to be refined in its phase):

| Area | Tables | Notes |
|---|---|---|
| Users & devices | `users`, `devices`, `sessions` | Argon2id password hashes, Keystore-attested device keys, session tokens hashed at rest |
| Verification | `verification_cases`, `verification_documents`, `verification_events`, `appeals` | statuses `unverified/under_review/verified/suspended/revoked`; PII encrypted, least-privilege access, NDPA retention rules; no arbitrary/discriminatory rules |
| Directory | `directory_profiles`, `directory_payment_destinations` | public profile display fields separate from private destination data; encrypted destination storage restricted to payment components |
| Envelopes/reservations | `envelope_reservations`, `envelope_redemptions` | unique `envelope_id`; reserve→claim/release state machine; duplicate redemption blocked by UNIQUE + ledger `tx_id` |
| External payments | `payment_intents`, `provider_events`, `settlement_confirmations` | explicit statuses requested/authorised/processing/pending/settled/failed/reversed; webhook signature verification; idempotency keys; authoritative provider confirmation only |
| Admin & RBAC | `admin_accounts`, `admin_roles`, `admin_actions` | roles: super admin, compliance, verification, fraud investigator, support, technical; every action audited; no balance-editing capability |
| Fraud | `fraud_cases`, `fraud_reports`, `risk_signals` | GREEN/YELLOW/RED verification results reference ledger state; immutable audit entries |
| Support/notifications | `support_requests`, `notifications` | scoped access |

Each future module must carry its own migration, tests and threat-model update.

---

## 8. Migrations

- Phase 1 uses an idempotent schema creation (`CREATE TABLE IF NOT EXISTS`) and
  records `meta.schema_version = 1`. There is no destructive migration logic.
- From Phase 2 onward, numbered forward-only migrations (`0002_…`) run in
  transactions with checksums recorded in `schema_migrations`; production runs
  under the migration role, never the application role. Financial ledger tables
  are never rewritten in place by migrations.
