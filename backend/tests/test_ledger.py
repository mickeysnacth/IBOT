import sqlite3
import threading

import pytest

from ibot import db as ibot_db
from ibot.crypto import WalletKeypair
from ibot.ledger import Ledger, LedgerError
from ibot.money import MAX_SUPPLY_UNITS, parse_ibt
from ibot.protocol import compute_transfer_id, create_transfer, create_wallet_registration


def fund(ledger, wallet_id, amount="100"):
    record, created = ledger.sandbox_issue(wallet_id, parse_ibt(amount))
    assert created
    return record


def test_register_wallet_and_idempotency(ledger):
    kp = WalletKeypair.generate()
    reg = create_wallet_registration(kp, label="Alice")
    wallet, created = ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])
    assert created and wallet["id"] == kp.wallet_id
    assert wallet["balance_units"] == 0 and wallet["balance_ibt"] == "0.00000000"
    assert wallet["next_nonce"] == 0 and wallet["status"] == "active"

    again, created_again = ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])
    assert created_again is False and again["id"] == wallet["id"]
    assert ledger.network_state()["wallets"] == 1


def test_register_wallet_rejects_bad_proof(ledger):
    kp, other = WalletKeypair.generate(), WalletKeypair.generate()
    reg = create_wallet_registration(kp)
    with pytest.raises(LedgerError) as exc:
        ledger.register_wallet(reg["public_key"], other.sign(b"fake"), "Alice")
    assert exc.value.code == "INVALID_SIGNATURE"
    with pytest.raises(LedgerError) as exc:
        ledger.register_wallet(reg["public_key"], reg["signature"], "x" * 65)
    assert exc.value.code == "INVALID_LABEL"


def test_issue_and_transfer_happy_path(ledger, make_wallet):
    alice, alice_wallet = make_wallet("Alice")
    bob, bob_wallet = make_wallet("Bob")
    issue = fund(ledger, alice_wallet["id"], "500")

    assert issue["type"] == "issue"
    assert issue["from"] == ibot_db.SYSTEM_ISSUANCE
    assert issue["to"] == alice_wallet["id"]
    assert issue["amount_units"] == parse_ibt("500")
    assert issue["status"] == "settled"
    assert [e["delta_units"] for e in issue["entries"]] == [-parse_ibt("500"), parse_ibt("500")]

    envelope = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("125.5"), nonce=0)
    record, created = ledger.apply_transfer(envelope)
    assert created is True
    assert record["type"] == "transfer"
    assert record["amount_ibt"] == "125.50000000"
    assert record["nonce"] == 0 and record["seq"] == 2
    assert record["from"] == alice_wallet["id"] and record["to"] == bob_wallet["id"]
    assert record["entries"] == [
        {"account": alice_wallet["id"], "delta_units": -parse_ibt("125.5"), "delta_ibt": "-125.50000000", "entry_type": "debit"},
        {"account": bob_wallet["id"], "delta_units": parse_ibt("125.5"), "delta_ibt": "125.50000000", "entry_type": "credit"},
    ]

    assert ledger.get_wallet(alice_wallet["id"])["balance_units"] == parse_ibt("374.5")
    assert ledger.get_wallet(alice_wallet["id"])["next_nonce"] == 1
    assert ledger.get_wallet(bob_wallet["id"])["balance_units"] == parse_ibt("125.5")
    assert ledger.list_wallet_transactions(alice_wallet["id"])[0]["id"] == record["id"]
    assert ledger.list_wallet_transactions(bob_wallet["id"])[0]["id"] == record["id"]

    state = ledger.network_state()
    assert state["issued_units"] == parse_ibt("500")
    assert state["transactions"] == 2
    report = ledger.verify_ledger()
    assert report["valid"] is True and report["issues"] == []


def test_duplicate_envelope_is_idempotent(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    envelope = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("40"), nonce=0)

    first, created = ledger.apply_transfer(envelope)
    second, created_again = ledger.apply_transfer(envelope)
    assert created is True and created_again is False
    assert second["id"] == first["id"] and second["hash"] == first["hash"]
    assert ledger.get_wallet(bob_wallet["id"])["balance_units"] == parse_ibt("40")
    assert ledger.get_wallet(alice_wallet["id"])["next_nonce"] == 1
    assert ledger.network_state()["transactions"] == 2


def test_nonce_prevents_replay_and_out_of_order_spend(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    used = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("10"), nonce=0)
    ledger.apply_transfer(used)

    reused = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("10"), nonce=0)
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(reused)
    assert exc.value.code == "NONCE_MISMATCH" and exc.value.http_status == 409

    future = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("10"), nonce=5)
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(future)
    assert exc.value.code == "NONCE_MISMATCH"

    assert ledger.get_wallet(bob_wallet["id"])["balance_units"] == parse_ibt("10")
    assert ledger.get_wallet(alice_wallet["id"])["balance_units"] == parse_ibt("90")
    assert ledger.get_wallet(alice_wallet["id"])["next_nonce"] == 1


def test_insufficient_funds_leaves_state_unchanged(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "5")
    envelope = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("5.00000001"), nonce=0)
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(envelope)
    assert exc.value.code == "INSUFFICIENT_FUNDS"
    assert ledger.get_wallet(alice_wallet["id"])["balance_units"] == parse_ibt("5")
    assert ledger.get_wallet(alice_wallet["id"])["next_nonce"] == 0
    assert ledger.get_wallet(bob_wallet["id"])["balance_units"] == 0
    assert ledger.network_state()["transactions"] == 1
    assert ledger.verify_ledger()["valid"] is True


def test_forged_signature_rejected(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    mallory, _ = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")

    signed_by_mallory = create_transfer(mallory, to=bob_wallet["id"], amount_units=parse_ibt("50"), nonce=0)
    forged = {
        "tx": {**signed_by_mallory["tx"], "from": alice_wallet["id"]},
        "signature": signed_by_mallory["signature"],
    }
    forged["tx_id"] = compute_transfer_id(forged["tx"])
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(forged)
    assert exc.value.code == "INVALID_SIGNATURE"
    assert ledger.get_wallet(alice_wallet["id"])["balance_units"] == parse_ibt("100")


def test_unknown_recipient_rejected(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    stranger = WalletKeypair.generate()
    envelope = create_transfer(alice, to=stranger.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(envelope)
    assert exc.value.code == "UNKNOWN_ACCOUNT" and exc.value.http_status == 404


def test_frozen_accounts_cannot_send_or_receive(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    conn = sqlite3.connect(ledger.db_path)
    conn.execute("UPDATE accounts SET status = 'frozen' WHERE id = ?", (alice_wallet["id"],))
    conn.commit()
    conn.close()

    envelope = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("1"), nonce=0)
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(envelope)
    assert exc.value.code == "ACCOUNT_FROZEN" and exc.value.http_status == 403

    conn = sqlite3.connect(ledger.db_path)
    conn.execute("UPDATE accounts SET status = 'active' WHERE id = ?", (alice_wallet["id"],))
    conn.execute("UPDATE accounts SET status = 'frozen' WHERE id = ?", (bob_wallet["id"],))
    conn.commit()
    conn.close()
    with pytest.raises(LedgerError) as exc:
        ledger.apply_transfer(envelope)
    assert exc.value.code == "ACCOUNT_FROZEN"


def test_supply_cap_is_enforced(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    almost_all = MAX_SUPPLY_UNITS - 2
    first, created = ledger.sandbox_issue(alice_wallet["id"], almost_all)
    assert created and first["amount_units"] == almost_all

    second, created = ledger.sandbox_issue(alice_wallet["id"], 2)
    assert created
    assert ledger.network_state()["issued_units"] == MAX_SUPPLY_UNITS

    with pytest.raises(LedgerError) as exc:
        ledger.sandbox_issue(alice_wallet["id"], 1)
    assert exc.value.code == "SUPPLY_CAP_EXCEEDED" and exc.value.http_status == 409

    assert ledger.network_state()["issued_units"] == MAX_SUPPLY_UNITS
    assert ledger.verify_ledger()["valid"] is True


def test_issuance_id_is_idempotent_and_conflict_checked(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    issuance_id = "iss_" + "ab" * 16
    first, created = ledger.sandbox_issue(alice_wallet["id"], parse_ibt("10"), issuance_id)
    again, created_again = ledger.sandbox_issue(alice_wallet["id"], parse_ibt("10"), issuance_id)
    assert created is True and created_again is False and again["id"] == first["id"]
    assert ledger.network_state()["issued_units"] == parse_ibt("10")

    with pytest.raises(LedgerError) as exc:
        ledger.sandbox_issue(bob_wallet["id"], parse_ibt("10"), issuance_id)
    assert exc.value.code == "ISSUANCE_CONFLICT" and exc.value.http_status == 409


def test_sandbox_issuance_disabled_in_production_mode(tmp_path, make_wallet):
    ledger = Ledger(str(tmp_path / "prod.db"), mode="production")
    kp = WalletKeypair.generate()
    reg = create_wallet_registration(kp)
    wallet, _ = ledger.register_wallet(reg["public_key"], reg["signature"])
    with pytest.raises(LedgerError) as exc:
        ledger.sandbox_issue(wallet["id"], parse_ibt("1"))
    assert exc.value.code == "SANDBOX_ONLY" and exc.value.http_status == 403
    assert ledger.verify_ledger()["valid"] is True


def test_ledger_tables_are_immutable(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    ledger.apply_transfer(create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("10"), nonce=0))

    conn = sqlite3.connect(ledger.db_path)
    statements = [
        ("UPDATE transactions SET amount_units = 1", "append-only"),
        ("DELETE FROM transactions", "append-only"),
        ("UPDATE entries SET delta_units = 0 WHERE id = 1", "append-only"),
        ("DELETE FROM entries", "append-only"),
        ("UPDATE audit_log SET event_type = 'x'", "append-only"),
        ("DELETE FROM audit_log", "append-only"),
    ]
    for sql, expected in statements:
        with pytest.raises(sqlite3.DatabaseError) as exc:
            conn.execute(sql)
        assert expected in str(exc.value)
    conn.close()
    assert ledger.verify_ledger()["valid"] is True


def test_database_constraints_block_negative_wallet_balance(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    conn = sqlite3.connect(ledger.db_path)
    with pytest.raises(sqlite3.IntegrityError):
        conn.execute("UPDATE accounts SET balance_units = -1 WHERE id = ?", (alice_wallet["id"],))
    with pytest.raises(sqlite3.IntegrityError):
        conn.execute(
            "UPDATE accounts SET balance_units = ? WHERE id = ?",
            (-MAX_SUPPLY_UNITS - 1, ibot_db.SYSTEM_ISSUANCE),
        )
    conn.close()


def test_tampering_is_detected_by_verify_ledger(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    ledger.apply_transfer(create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("10"), nonce=0))

    # Simulate a privileged attacker who disables the append-only triggers.
    conn = sqlite3.connect(ledger.db_path)
    conn.execute("DROP TRIGGER transactions_no_update")
    conn.execute("UPDATE transactions SET amount_units = ? WHERE type = 'transfer'", (parse_ibt("20"),))
    conn.commit()
    conn.close()

    report = ledger.verify_ledger()
    assert report["valid"] is False
    assert any("hash" in issue for issue in report["issues"])
    assert any("stored fields do not match signed payload" in issue for issue in report["issues"])


def test_balance_tampering_is_detected(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    conn = sqlite3.connect(ledger.db_path)
    conn.execute("UPDATE accounts SET balance_units = balance_units + 1 WHERE id = ?", (alice_wallet["id"],))
    conn.commit()
    conn.close()
    report = ledger.verify_ledger()
    assert report["valid"] is False
    assert any("stored balance" in issue for issue in report["issues"])


def test_audit_tampering_is_detected(ledger, make_wallet):
    make_wallet()
    conn = sqlite3.connect(ledger.db_path)
    conn.execute("DROP TRIGGER audit_no_update")
    conn.execute("UPDATE audit_log SET details = '{}' WHERE seq = 1")
    conn.commit()
    conn.close()
    report = ledger.verify_ledger()
    assert report["valid"] is False
    assert any("audit" in issue and "hash" in issue for issue in report["issues"])


def test_concurrent_double_spend_attempt_only_settles_once(tmp_path):
    ledger = Ledger(str(tmp_path / "race.db"), mode="sandbox")

    def local_wallet(label):
        kp = WalletKeypair.generate()
        reg = create_wallet_registration(kp, label=label)
        wallet, created = ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])
        assert created
        return kp, wallet

    alice, alice_wallet = local_wallet("Alice")
    bob, bob_wallet = local_wallet("Bob")
    carol, carol_wallet = local_wallet("Carol")
    fund(ledger, alice_wallet["id"], "100")

    first = create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("100"), nonce=0)
    second = create_transfer(alice, to=carol_wallet["id"], amount_units=parse_ibt("100"), nonce=0)
    barrier = threading.Barrier(2)
    results: list[tuple[str, object]] = []

    def attempt(name, envelope):
        barrier.wait()
        try:
            record, created = ledger.apply_transfer(envelope)
            results.append((name, ("settled", record["id"], created)))
        except LedgerError as exc:
            results.append((name, ("rejected", exc.code)))

    threads = [
        threading.Thread(target=attempt, args=("bob", first)),
        threading.Thread(target=attempt, args=("carol", second)),
    ]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()

    settled = [r for r in results if r[1][0] == "settled"]
    rejected = [r for r in results if r[1][0] == "rejected"]
    assert len(settled) == 1, results
    assert len(rejected) == 1, results
    assert rejected[0][1][1] in ("NONCE_MISMATCH", "INSUFFICIENT_FUNDS")

    assert ledger.get_wallet(alice_wallet["id"])["balance_units"] == 0
    assert ledger.get_wallet(alice_wallet["id"])["next_nonce"] == 1
    paid = ledger.get_wallet(bob_wallet["id"])["balance_units"] + ledger.get_wallet(carol_wallet["id"])["balance_units"]
    assert paid == parse_ibt("100")
    assert ledger.verify_ledger()["valid"] is True


def test_query_errors_and_pagination(ledger, make_wallet):
    alice, alice_wallet = make_wallet()
    bob, bob_wallet = make_wallet()
    fund(ledger, alice_wallet["id"], "100")
    for nonce in range(3):
        ledger.apply_transfer(
            create_transfer(alice, to=bob_wallet["id"], amount_units=parse_ibt("1"), nonce=nonce)
        )

    assert len(ledger.list_transactions(limit=2)) == 2
    page1 = ledger.list_transactions(limit=2)
    page2 = ledger.list_transactions(limit=2, before_seq=page1[-1]["seq"])
    assert len(page2) == 2 and {t["seq"] for t in page1}.isdisjoint({t["seq"] for t in page2})

    with pytest.raises(LedgerError) as exc:
        ledger.get_wallet(WalletKeypair.generate().wallet_id)
    assert exc.value.code == "UNKNOWN_ACCOUNT" and exc.value.http_status == 404
    with pytest.raises(LedgerError) as exc:
        ledger.get_transaction("tx_does_not_exist")
    assert exc.value.code == "UNKNOWN_TRANSACTION" and exc.value.http_status == 404
    with pytest.raises(LedgerError) as exc:
        ledger.list_transactions(limit=0)
    assert exc.value.code == "INVALID_REQUEST"
    with pytest.raises(LedgerError) as exc:
        ledger.list_wallet_transactions("ibt1missing")
    assert exc.value.code == "UNKNOWN_ACCOUNT"
