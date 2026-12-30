"""IBOT Phase 1 ledger engine.

Accounting model (double-entry, integer atomic units):

    transfer:  sender    -amount   | recipient +amount
    issue:     sys:issuance -amount | recipient +amount

Invariants enforced by the engine, database constraints and verify_ledger():
  * sum of all account balances is zero at all times
  * wallet balances are never negative
  * total issued = -balance(sys:issuance), 0 <= issued <= MAX_SUPPLY_UNITS
  * every transaction is balanced (entries sum to zero) and hash-chained
  * every wallet nonce is used exactly once, in order
  * transactions, entries and audit events cannot be updated or deleted
"""

from __future__ import annotations

import hashlib
import json
import uuid
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator

from . import db, protocol
from .crypto import CryptoError, canonical_json
from .money import (
    DECIMALS,
    MAX_SUPPLY_UNITS,
    NAME,
    SYMBOL,
    MoneyError,
    format_ibt,
    validate_units,
)
from .protocol import ProtocolError
from .util import utc_now

_DEFAULT_LIMIT = 50
_MAX_LIMIT = 200


class LedgerError(Exception):
    def __init__(self, code: str, message: str, http_status: int = 400):
        super().__init__(message)
        self.code = code
        self.message = message
        self.http_status = http_status


# --- Hash chain formulas ---------------------------------------------------


def compute_tx_hash(
    *,
    prev_hash: str,
    seq: int,
    tx_id: str,
    tx_type: str,
    from_account: str,
    to_account: str,
    amount_units: int,
    fee_units: int,
    nonce: int | None,
    issuance_id: str | None,
    client_created_at: str | None,
    committed_at: str,
    signature: str | None,
    payload_sha256: str,
) -> str:
    body = {
        "v": 1,
        "prev_hash": prev_hash,
        "seq": seq,
        "tx_id": tx_id,
        "type": tx_type,
        "from": from_account,
        "to": to_account,
        "amount_units": amount_units,
        "fee_units": fee_units,
        "nonce": nonce,
        "issuance_id": issuance_id,
        "client_created_at": client_created_at,
        "committed_at": committed_at,
        "signature": signature,
        "payload_sha256": payload_sha256,
    }
    return hashlib.sha256(b"IBOT-LEDGER-V1\n" + canonical_json(body)).hexdigest()


def compute_audit_hash(
    *,
    prev_hash: str,
    seq: int,
    audit_id: str,
    created_at: str,
    actor: str,
    event_type: str,
    severity: str,
    details_json: str,
) -> str:
    body = {
        "v": 1,
        "prev_hash": prev_hash,
        "seq": seq,
        "id": audit_id,
        "created_at": created_at,
        "actor": actor,
        "event_type": event_type,
        "severity": severity,
        "details": details_json,
    }
    return hashlib.sha256(b"IBOT-AUDIT-V1\n" + canonical_json(body)).hexdigest()


def _row_to_record(row) -> dict:
    return {
        "id": row["id"],
        "seq": row["seq"],
        "type": row["type"],
        "status": "settled",
        "from": row["from_account"],
        "to": row["to_account"],
        "amount_units": row["amount_units"],
        "amount_ibt": format_ibt(row["amount_units"]),
        "fee_units": row["fee_units"],
        "nonce": row["nonce"],
        "issuance_id": row["issuance_id"],
        "client_created_at": row["client_created_at"],
        "committed_at": row["committed_at"],
        "signature": row["signature"],
        "prev_hash": row["prev_hash"],
        "hash": row["hash"],
    }


def _wallet_to_dict(row) -> dict:
    return {
        "id": row["id"],
        "kind": row["kind"],
        "public_key": row["public_key"],
        "status": row["status"],
        "balance_units": row["balance_units"],
        "balance_ibt": format_ibt(row["balance_units"]),
        "next_nonce": row["next_nonce"],
        "label": row["label"],
        "created_at": row["created_at"],
    }


class Ledger:
    def __init__(self, db_path: str | Path, mode: str = "sandbox"):
        if mode not in ("sandbox", "production"):
            raise ValueError("mode must be 'sandbox' or 'production'")
        self.db_path = str(db_path)
        self.mode = mode
        Path(self.db_path).resolve().parent.mkdir(parents=True, exist_ok=True)
        conn = db.connect(self.db_path)
        try:
            db.init_db(conn)
        finally:
            conn.close()

    # --- connection helpers -------------------------------------------------

    @contextmanager
    def _write(self) -> Iterator:
        """Serialised write transaction. BEGIN IMMEDIATE takes the SQLite
        write lock before any read, which prevents write skew / double-spend
        between concurrent requests."""
        conn = db.connect(self.db_path)
        try:
            conn.execute("BEGIN IMMEDIATE")
            yield conn
            conn.execute("COMMIT")
        except BaseException:
            try:
                conn.execute("ROLLBACK")
            except Exception:
                pass
            raise
        finally:
            conn.close()

    @contextmanager
    def _read(self) -> Iterator:
        conn = db.connect(self.db_path)
        try:
            yield conn
        finally:
            conn.close()

    # --- audit trail --------------------------------------------------------

    def _append_audit(self, conn, actor: str, event_type: str, severity: str, details: dict) -> dict:
        last = conn.execute("SELECT seq, hash FROM audit_log ORDER BY seq DESC LIMIT 1").fetchone()
        seq = last["seq"] + 1 if last else 1
        prev_hash = last["hash"] if last else db.ZERO_HASH
        audit_id = "aud_" + uuid.uuid4().hex
        created_at = utc_now()
        details_json = canonical_json(details).decode("utf-8")
        digest = compute_audit_hash(
            prev_hash=prev_hash,
            seq=seq,
            audit_id=audit_id,
            created_at=created_at,
            actor=actor,
            event_type=event_type,
            severity=severity,
            details_json=details_json,
        )
        conn.execute(
            """INSERT INTO audit_log
                   (seq, id, created_at, actor, event_type, severity, details, prev_hash, hash)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            (seq, audit_id, created_at, actor, event_type, severity, details_json, prev_hash, digest),
        )
        return {"seq": seq, "id": audit_id, "hash": digest}

    # --- low-level ledger append -------------------------------------------

    def _append_tx(
        self,
        conn,
        *,
        tx_id: str,
        tx_type: str,
        from_account: str,
        to_account: str,
        amount_units: int,
        fee_units: int,
        nonce: int | None,
        issuance_id: str | None,
        client_created_at: str | None,
        signature: str | None,
        payload_json: str,
    ) -> None:
        last = conn.execute("SELECT seq, hash FROM transactions ORDER BY seq DESC LIMIT 1").fetchone()
        seq = last["seq"] + 1 if last else 1
        prev_hash = last["hash"] if last else db.ZERO_HASH
        committed_at = utc_now()
        payload_sha256 = hashlib.sha256(payload_json.encode("utf-8")).hexdigest()
        digest = compute_tx_hash(
            prev_hash=prev_hash,
            seq=seq,
            tx_id=tx_id,
            tx_type=tx_type,
            from_account=from_account,
            to_account=to_account,
            amount_units=amount_units,
            fee_units=fee_units,
            nonce=nonce,
            issuance_id=issuance_id,
            client_created_at=client_created_at,
            committed_at=committed_at,
            signature=signature,
            payload_sha256=payload_sha256,
        )
        conn.execute(
            """INSERT INTO transactions
                   (seq, id, type, from_account, to_account, amount_units, fee_units, nonce,
                    issuance_id, client_created_at, committed_at, signature, signed_payload,
                    prev_hash, hash)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            (
                seq,
                tx_id,
                tx_type,
                from_account,
                to_account,
                amount_units,
                fee_units,
                nonce,
                issuance_id,
                client_created_at,
                committed_at,
                signature,
                payload_json,
                prev_hash,
                digest,
            ),
        )
        conn.execute(
            """INSERT INTO entries (tx_id, account_id, delta_units, entry_type)
               VALUES (?, ?, ?, 'debit')""",
            (tx_id, from_account, -amount_units),
        )
        conn.execute(
            """INSERT INTO entries (tx_id, account_id, delta_units, entry_type)
               VALUES (?, ?, ?, 'credit')""",
            (tx_id, to_account, amount_units),
        )

    # --- wallets ------------------------------------------------------------

    def register_wallet(self, public_key: str, signature: str, label: str | None = None) -> tuple[dict, bool]:
        try:
            label = protocol.validate_label(label)
            wallet_id, _pub = protocol.verify_wallet_registration(public_key, signature)
        except ProtocolError as exc:
            raise LedgerError(exc.code, exc.message, 400) from exc

        with self._write() as conn:
            existing = conn.execute("SELECT * FROM accounts WHERE id = ?", (wallet_id,)).fetchone()
            if existing is not None:
                if existing["kind"] != "wallet" or existing["public_key"] != public_key:
                    raise LedgerError("WALLET_CONFLICT", "wallet identity conflict", 409)
                return _wallet_to_dict(existing), False

            created_at = utc_now()
            conn.execute(
                """INSERT INTO accounts
                       (id, kind, public_key, status, balance_units, next_nonce, label, created_at)
                   VALUES (?, 'wallet', ?, 'active', 0, 0, ?, ?)""",
                (wallet_id, public_key, label, created_at),
            )
            self._append_audit(conn, wallet_id, "wallet.registered", "info", {"wallet_id": wallet_id, "label": label})
            row = conn.execute("SELECT * FROM accounts WHERE id = ?", (wallet_id,)).fetchone()
            return _wallet_to_dict(row), True

    def get_wallet(self, wallet_id: str) -> dict:
        with self._read() as conn:
            row = conn.execute(
                "SELECT * FROM accounts WHERE id = ? AND kind = 'wallet'", (wallet_id,)
            ).fetchone()
            if row is None:
                raise LedgerError("UNKNOWN_ACCOUNT", "wallet not found", 404)
            return _wallet_to_dict(row)

    # --- transfers ----------------------------------------------------------

    def apply_transfer(self, envelope: dict) -> tuple[dict, bool]:
        """Validate and atomically settle a signed IBT transfer.

        Returns (transaction_record, created). Re-submitting an identical,
        already-settled envelope is idempotent and returns created=False
        without touching balances.
        """
        try:
            tx, tx_id, signature = protocol.verify_transfer_envelope(envelope)
        except ProtocolError as exc:
            raise LedgerError(exc.code, exc.message, 400) from exc

        payload_json = canonical_json(envelope).decode("utf-8")

        with self._write() as conn:
            existing = conn.execute("SELECT * FROM transactions WHERE id = ?", (tx_id,)).fetchone()
            if existing is not None:
                if existing["signed_payload"] == payload_json:
                    return self._tx_detail(conn, existing), False
                raise LedgerError("TX_ID_CONFLICT", "transaction id already used by a different payload", 409)

            sender = conn.execute("SELECT * FROM accounts WHERE id = ?", (tx["from"],)).fetchone()
            if sender is None or sender["kind"] != "wallet":
                raise LedgerError("UNKNOWN_ACCOUNT", "sender wallet not found", 404)
            if sender["status"] != "active":
                raise LedgerError("ACCOUNT_FROZEN", "sender wallet is not active", 403)

            try:
                protocol.check_transfer_signature(tx, signature, sender["public_key"])
            except ProtocolError as exc:
                raise LedgerError(exc.code, exc.message, 400) from exc

            recipient = conn.execute("SELECT * FROM accounts WHERE id = ?", (tx["to"],)).fetchone()
            if recipient is None or recipient["kind"] != "wallet":
                raise LedgerError("UNKNOWN_ACCOUNT", "recipient wallet not found", 404)
            if recipient["status"] != "active":
                raise LedgerError("ACCOUNT_FROZEN", "recipient wallet is not active", 403)

            if tx["nonce"] != sender["next_nonce"]:
                raise LedgerError(
                    "NONCE_MISMATCH",
                    f"expected nonce {sender['next_nonce']} for this wallet, got {tx['nonce']}",
                    409,
                )

            amount = tx["amount_units"]
            total_debit = amount + tx["fee_units"]
            if sender["balance_units"] < total_debit:
                raise LedgerError("INSUFFICIENT_FUNDS", "sender balance is insufficient", 409)

            cur = conn.execute(
                """UPDATE accounts
                      SET balance_units = balance_units - ?, next_nonce = next_nonce + 1
                    WHERE id = ? AND status = 'active' AND next_nonce = ? AND balance_units >= ?""",
                (total_debit, sender["id"], tx["nonce"], total_debit),
            )
            if cur.rowcount != 1:
                raise LedgerError("CONCURRENT_MODIFICATION", "sender account changed during commit", 409)

            cur = conn.execute(
                """UPDATE accounts SET balance_units = balance_units + ?
                    WHERE id = ? AND status = 'active'""",
                (amount, recipient["id"]),
            )
            if cur.rowcount != 1:
                raise LedgerError("CONCURRENT_MODIFICATION", "recipient account changed during commit", 409)

            self._append_tx(
                conn,
                tx_id=tx_id,
                tx_type="transfer",
                from_account=sender["id"],
                to_account=recipient["id"],
                amount_units=amount,
                fee_units=tx["fee_units"],
                nonce=tx["nonce"],
                issuance_id=None,
                client_created_at=tx["created_at"],
                signature=signature,
                payload_json=payload_json,
            )
            self._append_audit(
                conn,
                sender["id"],
                "tx.settled",
                "info",
                {
                    "tx_id": tx_id,
                    "type": "transfer",
                    "from": sender["id"],
                    "to": recipient["id"],
                    "amount_units": amount,
                    "nonce": tx["nonce"],
                },
            )
            row = conn.execute("SELECT * FROM transactions WHERE id = ?", (tx_id,)).fetchone()
            return self._tx_detail(conn, row), True

    # --- simulated issuance (sandbox only) ----------------------------------

    def sandbox_issue(self, to: str, amount_units: int, issuance_id: str | None = None) -> tuple[dict, bool]:
        if self.mode != "sandbox":
            raise LedgerError("SANDBOX_ONLY", "simulated issuance is disabled in production mode", 403)
        try:
            validate_units(amount_units)
            if issuance_id is None:
                issuance_id = "iss_" + uuid.uuid4().hex
            protocol.validate_issuance_id(issuance_id)
            body = protocol.make_issue_body(to, amount_units, issuance_id)
        except (MoneyError, ProtocolError) as exc:
            code = exc.code if isinstance(exc, ProtocolError) else "INVALID_AMOUNT"
            raise LedgerError(code, str(exc), 400) from exc

        payload_json = canonical_json(body).decode("utf-8")
        tx_id = protocol.compute_issue_id(body)

        with self._write() as conn:
            existing = conn.execute(
                "SELECT * FROM transactions WHERE id = ? OR issuance_id = ?", (tx_id, issuance_id)
            ).fetchone()
            if existing is not None:
                same = (
                    existing["id"] == tx_id
                    and existing["issuance_id"] == issuance_id
                    and existing["signed_payload"] == payload_json
                )
                if same:
                    return self._tx_detail(conn, existing), False
                raise LedgerError(
                    "ISSUANCE_CONFLICT",
                    "issuance_id was already used for a different issuance",
                    409,
                )

            recipient = conn.execute("SELECT * FROM accounts WHERE id = ?", (to,)).fetchone()
            if recipient is None or recipient["kind"] != "wallet":
                raise LedgerError("UNKNOWN_ACCOUNT", "recipient wallet not found", 404)
            if recipient["status"] != "active":
                raise LedgerError("ACCOUNT_FROZEN", "recipient wallet is not active", 403)

            sys_row = conn.execute(
                "SELECT balance_units FROM accounts WHERE id = ?", (db.SYSTEM_ISSUANCE,)
            ).fetchone()
            already_issued = -sys_row["balance_units"]
            if already_issued + amount_units > MAX_SUPPLY_UNITS:
                raise LedgerError(
                    "SUPPLY_CAP_EXCEEDED",
                    f"issuance would exceed the fixed maximum supply of {format_ibt(MAX_SUPPLY_UNITS)} IBT",
                    409,
                )

            conn.execute(
                "UPDATE accounts SET balance_units = balance_units - ? WHERE id = ?",
                (amount_units, db.SYSTEM_ISSUANCE),
            )
            cur = conn.execute(
                "UPDATE accounts SET balance_units = balance_units + ? WHERE id = ? AND status = 'active'",
                (amount_units, to),
            )
            if cur.rowcount != 1:
                raise LedgerError("CONCURRENT_MODIFICATION", "recipient account changed during commit", 409)

            self._append_tx(
                conn,
                tx_id=tx_id,
                tx_type="issue",
                from_account=db.SYSTEM_ISSUANCE,
                to_account=to,
                amount_units=amount_units,
                fee_units=0,
                nonce=None,
                issuance_id=issuance_id,
                client_created_at=None,
                signature=None,
                payload_json=payload_json,
            )
            self._append_audit(
                conn,
                "sandbox",
                "issuance.sandbox",
                "warning",
                {
                    "tx_id": tx_id,
                    "to": to,
                    "amount_units": amount_units,
                    "issuance_id": issuance_id,
                    "note": "simulated IBT with no monetary value",
                },
            )
            row = conn.execute("SELECT * FROM transactions WHERE id = ?", (tx_id,)).fetchone()
            return self._tx_detail(conn, row), True

    # --- queries ------------------------------------------------------------

    def _tx_detail(self, conn, row) -> dict:
        record = _row_to_record(row)
        entries = conn.execute(
            "SELECT account_id, delta_units, entry_type FROM entries WHERE tx_id = ? ORDER BY id ASC",
            (row["id"],),
        ).fetchall()
        record["entries"] = [
            {
                "account": entry["account_id"],
                "delta_units": entry["delta_units"],
                "delta_ibt": format_ibt(entry["delta_units"]),
                "entry_type": entry["entry_type"],
            }
            for entry in entries
        ]
        return record

    def get_transaction(self, tx_id: str) -> dict:
        with self._read() as conn:
            row = conn.execute("SELECT * FROM transactions WHERE id = ?", (tx_id,)).fetchone()
            if row is None:
                raise LedgerError("UNKNOWN_TRANSACTION", "transaction not found", 404)
            return self._tx_detail(conn, row)

    @staticmethod
    def _normalise_limit(limit: int, before_seq: int | None) -> tuple[int, int | None]:
        if type(limit) is not int or limit < 1 or limit > _MAX_LIMIT:
            raise LedgerError("INVALID_REQUEST", f"limit must be between 1 and {_MAX_LIMIT}", 400)
        if before_seq is not None and (type(before_seq) is not int or before_seq < 1):
            raise LedgerError("INVALID_REQUEST", "before_seq must be a positive integer", 400)
        return limit, before_seq

    def list_transactions(self, limit: int = _DEFAULT_LIMIT, before_seq: int | None = None) -> list[dict]:
        limit, before_seq = self._normalise_limit(limit, before_seq)
        with self._read() as conn:
            if before_seq is None:
                rows = conn.execute(
                    "SELECT * FROM transactions ORDER BY seq DESC LIMIT ?", (limit,)
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT * FROM transactions WHERE seq < ? ORDER BY seq DESC LIMIT ?",
                    (before_seq, limit),
                ).fetchall()
            return [_row_to_record(row) for row in rows]

    def list_wallet_transactions(
        self, wallet_id: str, limit: int = _DEFAULT_LIMIT, before_seq: int | None = None
    ) -> list[dict]:
        limit, before_seq = self._normalise_limit(limit, before_seq)
        with self._read() as conn:
            exists = conn.execute(
                "SELECT 1 FROM accounts WHERE id = ? AND kind = 'wallet'", (wallet_id,)
            ).fetchone()
            if exists is None:
                raise LedgerError("UNKNOWN_ACCOUNT", "wallet not found", 404)
            if before_seq is None:
                rows = conn.execute(
                    """SELECT * FROM transactions
                        WHERE from_account = ? OR to_account = ?
                        ORDER BY seq DESC LIMIT ?""",
                    (wallet_id, wallet_id, limit),
                ).fetchall()
            else:
                rows = conn.execute(
                    """SELECT * FROM transactions
                        WHERE (from_account = ? OR to_account = ?) AND seq < ?
                        ORDER BY seq DESC LIMIT ?""",
                    (wallet_id, wallet_id, before_seq, limit),
                ).fetchall()
            return [_row_to_record(row) for row in rows]

    def network_state(self) -> dict:
        with self._read() as conn:
            sys_row = conn.execute(
                "SELECT balance_units FROM accounts WHERE id = ?", (db.SYSTEM_ISSUANCE,)
            ).fetchone()
            issued_units = -sys_row["balance_units"] if sys_row else 0
            wallets = conn.execute(
                "SELECT COUNT(*) AS c FROM accounts WHERE kind = 'wallet'"
            ).fetchone()["c"]
            tx_count = conn.execute("SELECT COUNT(*) AS c FROM transactions").fetchone()["c"]
            tip = conn.execute("SELECT hash FROM transactions ORDER BY seq DESC LIMIT 1").fetchone()
            audit_tip = conn.execute("SELECT hash FROM audit_log ORDER BY seq DESC LIMIT 1").fetchone()
            return {
                "name": NAME,
                "symbol": SYMBOL,
                "decimals": DECIMALS,
                "max_supply_ibt": format_ibt(MAX_SUPPLY_UNITS),
                "max_supply_units": MAX_SUPPLY_UNITS,
                "issued_ibt": format_ibt(issued_units),
                "issued_units": issued_units,
                "mode": self.mode,
                "wallets": wallets,
                "transactions": tx_count,
                "ledger_tip_hash": tip["hash"] if tip else db.ZERO_HASH,
                "audit_tip_hash": audit_tip["hash"] if audit_tip else db.ZERO_HASH,
                "simulated": True,
            }

    # --- full ledger verification ------------------------------------------

    def verify_ledger(self) -> dict:
        """Independently recompute the ledger from stored rows.

        Detects: broken hash chains, non-contiguous sequence numbers, payloads
        that do not match their transaction id / signature / stored fields,
        unbalanced or mismatched entries, wrong balances, wrong nonces,
        supply cap violations and audit-log tampering.
        """
        issues: list[str] = []
        with self._read() as conn:
            txs = conn.execute("SELECT * FROM transactions ORDER BY seq ASC").fetchall()
            prev_hash = db.ZERO_HASH
            expected_seq = 1
            recomputed_balances: dict[str, int] = {}
            expected_nonces: dict[str, int] = {}

            for row in txs:
                tx_id = row["id"]
                if row["seq"] != expected_seq:
                    issues.append(f"{tx_id}: sequence gap, expected {expected_seq} found {row['seq']}")
                expected_seq = row["seq"] + 1
                if row["prev_hash"] != prev_hash:
                    issues.append(f"{tx_id}: prev_hash does not link to the previous transaction")

                payload_sha256 = hashlib.sha256(row["signed_payload"].encode("utf-8")).hexdigest()
                expected_hash = compute_tx_hash(
                    prev_hash=row["prev_hash"],
                    seq=row["seq"],
                    tx_id=tx_id,
                    tx_type=row["type"],
                    from_account=row["from_account"],
                    to_account=row["to_account"],
                    amount_units=row["amount_units"],
                    fee_units=row["fee_units"],
                    nonce=row["nonce"],
                    issuance_id=row["issuance_id"],
                    client_created_at=row["client_created_at"],
                    committed_at=row["committed_at"],
                    signature=row["signature"],
                    payload_sha256=payload_sha256,
                )
                if expected_hash != row["hash"]:
                    issues.append(f"{tx_id}: stored hash does not match recomputed hash")

                try:
                    payload = json.loads(row["signed_payload"])
                except (TypeError, ValueError) as exc:
                    issues.append(f"{tx_id}: signed payload is not valid JSON ({exc})")
                    payload = None

                if payload is not None:
                    try:
                        if row["type"] == "transfer":
                            tx, derived_id, signature = protocol.verify_transfer_envelope(payload)
                            if derived_id != tx_id:
                                issues.append(f"{tx_id}: transaction id does not match signed payload")
                            if (
                                tx["from"] != row["from_account"]
                                or tx["to"] != row["to_account"]
                                or tx["amount_units"] != row["amount_units"]
                                or tx["fee_units"] != row["fee_units"]
                                or tx["nonce"] != row["nonce"]
                                or tx["created_at"] != row["client_created_at"]
                                or signature != row["signature"]
                            ):
                                issues.append(f"{tx_id}: stored fields do not match signed payload")
                            sender = conn.execute(
                                "SELECT public_key FROM accounts WHERE id = ?", (row["from_account"],)
                            ).fetchone()
                            if sender is None or sender["public_key"] is None:
                                issues.append(f"{tx_id}: sender wallet or public key is missing")
                            else:
                                protocol.check_transfer_signature(tx, signature, sender["public_key"])
                            sender_id = tx["from"]
                            expected_nonce = expected_nonces.get(sender_id, 0)
                            if tx["nonce"] != expected_nonce:
                                issues.append(
                                    f"{tx_id}: nonce {tx['nonce']} out of order for {sender_id} "
                                    f"(expected {expected_nonce})"
                                )
                            expected_nonces[sender_id] = expected_nonce + 1
                        elif row["type"] == "issue":
                            body = protocol.verify_issue_payload(payload)
                            if protocol.compute_issue_id(body) != tx_id:
                                issues.append(f"{tx_id}: issuance id does not match payload")
                            if (
                                body["to"] != row["to_account"]
                                or body["amount_units"] != row["amount_units"]
                                or body["issuance_id"] != row["issuance_id"]
                                or body["issued_by"] != "sandbox"
                            ):
                                issues.append(f"{tx_id}: stored issuance fields do not match payload")
                            if row["from_account"] != db.SYSTEM_ISSUANCE:
                                issues.append(f"{tx_id}: issuance must debit {db.SYSTEM_ISSUANCE}")
                        else:
                            issues.append(f"{tx_id}: unknown transaction type {row['type']}")
                    except (ProtocolError, CryptoError, KeyError, TypeError) as exc:
                        issues.append(f"{tx_id}: payload verification failed: {exc}")

                entries = conn.execute(
                    "SELECT account_id, delta_units, entry_type FROM entries WHERE tx_id = ? ORDER BY id ASC",
                    (tx_id,),
                ).fetchall()
                delta_sum = 0
                got: set[tuple[str, int, str]] = set()
                for entry in entries:
                    delta = entry["delta_units"]
                    delta_sum += delta
                    got.add((entry["account_id"], delta, entry["entry_type"]))
                    recomputed_balances[entry["account_id"]] = (
                        recomputed_balances.get(entry["account_id"], 0) + delta
                    )
                expected_entries = {
                    (row["from_account"], -row["amount_units"], "debit"),
                    (row["to_account"], row["amount_units"], "credit"),
                }
                if delta_sum != 0:
                    issues.append(f"{tx_id}: entries do not sum to zero")
                if len(entries) != 2 or got != expected_entries:
                    issues.append(f"{tx_id}: entries do not match the transaction amount and accounts")

                prev_hash = row["hash"]

            accounts = conn.execute("SELECT * FROM accounts ORDER BY id ASC").fetchall()
            issued_from_entries = 0
            wallet_total = 0
            for account in accounts:
                account_id = account["id"]
                expected_balance = recomputed_balances.get(account_id, 0)
                if account["balance_units"] != expected_balance:
                    issues.append(
                        f"{account_id}: stored balance {account['balance_units']} "
                        f"!= value derived from ledger entries {expected_balance}"
                    )
                if account["kind"] == "wallet":
                    if account["balance_units"] < 0:
                        issues.append(f"{account_id}: wallet has a negative balance")
                    if account["next_nonce"] != expected_nonces.get(account_id, 0):
                        issues.append(
                            f"{account_id}: next_nonce {account['next_nonce']} "
                            f"!= expected {expected_nonces.get(account_id, 0)}"
                        )
                    wallet_total += expected_balance
                elif account_id == db.SYSTEM_ISSUANCE:
                    if account["balance_units"] > 0:
                        issues.append(f"{account_id}: issuance account balance must be <= 0")
                    issued_from_entries = -expected_balance
                    if account["balance_units"] < -MAX_SUPPLY_UNITS:
                        issues.append(f"{account_id}: issuance exceeds the maximum supply")
                elif account["kind"] == "system":
                    pass  # future system accounts must still satisfy the zero-sum rule below

            # Orphaned entries pointing at unknown accounts (FK should make this impossible).
            orphaned = conn.execute(
                "SELECT e.id FROM entries e LEFT JOIN accounts a ON a.id = e.account_id WHERE a.id IS NULL"
            ).fetchall()
            if orphaned:
                issues.append(f"{len(orphaned)} ledger entries reference unknown accounts")

            if wallet_total != issued_from_entries:
                issues.append(
                    f"supply invariant violated: wallet total {wallet_total} != issued {issued_from_entries}"
                )
            if issued_from_entries < 0 or issued_from_entries > MAX_SUPPLY_UNITS:
                issues.append("total issued is outside the permitted range 0..MAX_SUPPLY_UNITS")
            all_accounts_total = sum(recomputed_balances.get(a["id"], 0) for a in accounts)
            if all_accounts_total != 0:
                issues.append(f"zero-sum invariant violated: accounts sum to {all_accounts_total}")

            audits = conn.execute("SELECT * FROM audit_log ORDER BY seq ASC").fetchall()
            audit_prev = db.ZERO_HASH
            audit_expected_seq = 1
            for audit in audits:
                if audit["seq"] != audit_expected_seq:
                    issues.append(f"audit {audit['id']}: sequence gap")
                audit_expected_seq = audit["seq"] + 1
                if audit["prev_hash"] != audit_prev:
                    issues.append(f"audit {audit['id']}: prev_hash does not link to the previous event")
                expected_audit_hash = compute_audit_hash(
                    prev_hash=audit["prev_hash"],
                    seq=audit["seq"],
                    audit_id=audit["id"],
                    created_at=audit["created_at"],
                    actor=audit["actor"],
                    event_type=audit["event_type"],
                    severity=audit["severity"],
                    details_json=audit["details"],
                )
                if expected_audit_hash != audit["hash"]:
                    issues.append(f"audit {audit['id']}: stored hash does not match recomputed hash")
                audit_prev = audit["hash"]

            return {
                "valid": not issues,
                "issues": issues,
                "checked": {
                    "transactions": len(txs),
                    "accounts": len(accounts),
                    "audit_events": len(audits),
                },
                "supply_units": issued_from_entries,
                "supply_ibt": format_ibt(issued_from_entries),
                "max_supply_units": MAX_SUPPLY_UNITS,
                "ledger_tip_hash": prev_hash,
                "audit_tip_hash": audit_prev,
            }
