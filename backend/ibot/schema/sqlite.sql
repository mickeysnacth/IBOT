-- IBOT Phase 1 ledger schema (SQLite 3.37+, STRICT tables)
-- Logical equivalent for PostgreSQL: /workspace/IBOT/sql/schema.postgres.sql
--
-- Atomic units: 1 IBT = 100,000,000 units (8 decimals)
-- Maximum supply: 21,000,000 IBT = 2,100,000,000,000,000 units
--
-- Design rule: transactions, entries and audit_log are append-only. Triggers
-- below reject UPDATE/DELETE. Corrections must be new compensating transactions.

CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS accounts (
    id            TEXT PRIMARY KEY,
    kind          TEXT NOT NULL CHECK (kind IN ('wallet', 'system')),
    public_key    TEXT UNIQUE,
    status        TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'frozen')),
    balance_units INTEGER NOT NULL DEFAULT 0,
    next_nonce    INTEGER NOT NULL DEFAULT 0 CHECK (next_nonce >= 0),
    label         TEXT,
    created_at    TEXT NOT NULL,
    CHECK (kind = 'system' OR balance_units >= 0),
    CHECK (kind = 'system' OR public_key IS NOT NULL),
    CHECK (kind = 'wallet' OR public_key IS NULL),
    CHECK (id <> 'sys:issuance' OR kind = 'system'),
    CHECK (id <> 'sys:issuance' OR balance_units >= -2100000000000000)
) STRICT;

CREATE TABLE IF NOT EXISTS transactions (
    seq               INTEGER PRIMARY KEY AUTOINCREMENT,
    id                TEXT NOT NULL UNIQUE,
    type              TEXT NOT NULL CHECK (type IN ('transfer', 'issue')),
    from_account      TEXT NOT NULL REFERENCES accounts(id),
    to_account        TEXT NOT NULL REFERENCES accounts(id),
    amount_units      INTEGER NOT NULL CHECK (amount_units > 0 AND amount_units <= 2100000000000000),
    fee_units         INTEGER NOT NULL DEFAULT 0 CHECK (fee_units >= 0),
    nonce             INTEGER CHECK (nonce IS NULL OR (nonce >= 0 AND nonce <= 9007199254740991)),
    issuance_id       TEXT UNIQUE,
    client_created_at TEXT,
    committed_at      TEXT NOT NULL,
    signature         TEXT,
    signed_payload    TEXT NOT NULL,
    prev_hash         TEXT NOT NULL CHECK (length(prev_hash) = 64),
    hash              TEXT NOT NULL UNIQUE CHECK (length(hash) = 64),
    CHECK (from_account <> to_account),
    CHECK (type <> 'transfer' OR (signature IS NOT NULL AND nonce IS NOT NULL AND issuance_id IS NULL)),
    CHECK (type <> 'issue' OR (signature IS NULL AND nonce IS NULL AND issuance_id IS NOT NULL))
) STRICT;

CREATE TABLE IF NOT EXISTS entries (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    tx_id       TEXT NOT NULL REFERENCES transactions(id),
    account_id  TEXT NOT NULL REFERENCES accounts(id),
    delta_units INTEGER NOT NULL CHECK (delta_units <> 0),
    entry_type  TEXT NOT NULL CHECK (entry_type IN ('debit', 'credit')),
    CHECK ((entry_type = 'debit' AND delta_units < 0) OR (entry_type = 'credit' AND delta_units > 0))
) STRICT;

CREATE TABLE IF NOT EXISTS audit_log (
    seq        INTEGER PRIMARY KEY AUTOINCREMENT,
    id         TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL,
    actor      TEXT NOT NULL,
    event_type TEXT NOT NULL,
    severity   TEXT NOT NULL CHECK (severity IN ('info', 'warning', 'critical')),
    details    TEXT NOT NULL,
    prev_hash  TEXT NOT NULL CHECK (length(prev_hash) = 64),
    hash       TEXT NOT NULL UNIQUE CHECK (length(hash) = 64)
) STRICT;

CREATE INDEX IF NOT EXISTS idx_entries_tx ON entries(tx_id);
CREATE INDEX IF NOT EXISTS idx_entries_account ON entries(account_id, id);
CREATE INDEX IF NOT EXISTS idx_tx_from ON transactions(from_account, seq);
CREATE INDEX IF NOT EXISTS idx_tx_to ON transactions(to_account, seq);

-- Append-only enforcement ---------------------------------------------------

CREATE TRIGGER IF NOT EXISTS transactions_no_update
BEFORE UPDATE ON transactions
BEGIN
    SELECT RAISE(ABORT, 'transactions are append-only and cannot be updated');
END;

CREATE TRIGGER IF NOT EXISTS transactions_no_delete
BEFORE DELETE ON transactions
BEGIN
    SELECT RAISE(ABORT, 'transactions are append-only and cannot be deleted');
END;

CREATE TRIGGER IF NOT EXISTS entries_no_update
BEFORE UPDATE ON entries
BEGIN
    SELECT RAISE(ABORT, 'ledger entries are append-only and cannot be updated');
END;

CREATE TRIGGER IF NOT EXISTS entries_no_delete
BEFORE DELETE ON entries
BEGIN
    SELECT RAISE(ABORT, 'ledger entries are append-only and cannot be deleted');
END;

CREATE TRIGGER IF NOT EXISTS audit_no_update
BEFORE UPDATE ON audit_log
BEGIN
    SELECT RAISE(ABORT, 'audit log is append-only and cannot be updated');
END;

CREATE TRIGGER IF NOT EXISTS audit_no_delete
BEFORE DELETE ON audit_log
BEGIN
    SELECT RAISE(ABORT, 'audit log is append-only and cannot be deleted');
END;
