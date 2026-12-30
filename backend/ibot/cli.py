"""IBOT command line tools.

Usage (from backend/):
    python -m ibot.cli demo [--db PATH] [--reset]
    python -m ibot.cli verify --db PATH
    python -m ibot.cli network --db PATH
    python -m ibot.cli init-db --db PATH [--mode sandbox|production]
    python -m ibot.cli serve --db PATH [--mode sandbox|production] [--host 127.0.0.1] [--port 8000]
"""

from __future__ import annotations

import argparse
import os
import sys
import tempfile
from pathlib import Path

from . import __version__
from .crypto import WalletKeypair
from .ledger import Ledger, LedgerError
from .money import MAX_SUPPLY_UNITS, format_ibt, parse_ibt
from .protocol import compute_transfer_id, create_transfer, create_wallet_registration

DEFAULT_DB = "data/ibot.db"


def _open(db: str, mode: str) -> Ledger:
    return Ledger(db, mode=mode)


def _expect_ledger_error(label: str, code: str, fn, *args, **kwargs) -> None:
    try:
        fn(*args, **kwargs)
    except LedgerError as exc:
        if exc.code == code:
            print(f"  [PASS] {label} -> rejected ({exc.code})")
            return
        print(f"  [FAIL] {label} -> expected {code}, got {exc.code}: {exc.message}")
        raise SystemExit(1)
    print(f"  [FAIL] {label} -> expected {code}, but the operation succeeded")
    raise SystemExit(1)


def cmd_demo(args: argparse.Namespace) -> int:
    if args.reset and args.db:
        for suffix in ("", "-wal", "-shm"):
            path = Path(args.db + suffix)
            if path.exists():
                path.unlink()

    if args.db:
        db_path = args.db
        cleanup = None
    else:
        tmpdir = tempfile.TemporaryDirectory(prefix="ibot-demo-")
        cleanup = tmpdir
        db_path = str(Path(tmpdir.name) / "demo.db")

    print(f"IBOT Phase 1 ledger demo  (db: {db_path})")
    print("All IBT in this demo is simulated and has no monetary value.\n")

    ledger = Ledger(db_path, mode="sandbox")
    alice = WalletKeypair.generate()
    bob = WalletKeypair.generate()
    mallory = WalletKeypair.generate()

    print("1. Wallet registration (Ed25519 proof of possession)")
    for name, kp in (("Alice", alice), ("Bob", bob), ("Mallory", mallory)):
        reg = create_wallet_registration(kp, label=name)
        wallet, created = ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])
        print(f"  {name:7s} {wallet['id']}  (created={created})")
        assert created and wallet["balance_units"] == 0

    print("\n2. Sandbox issuance: 500 IBT to Alice")
    issued, created = ledger.sandbox_issue(alice.wallet_id, parse_ibt("500"))
    print(f"  issued 500.00000000 IBT  tx={issued['id'][:22]}...  created={created}")
    assert created

    print("\n3. Alice pays Bob 125.5 IBT (nonce 0, Ed25519 signed)")
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("125.5"), nonce=0)
    record, created = ledger.apply_transfer(envelope)
    print(f"  settled tx={record['id'][:22]}...  seq={record['seq']}  hash={record['hash'][:16]}...")
    print(f"  Alice balance: {ledger.get_wallet(alice.wallet_id)['balance_ibt']} IBT")
    print(f"  Bob balance:   {ledger.get_wallet(bob.wallet_id)['balance_ibt']} IBT")
    assert created and ledger.get_wallet(alice.wallet_id)["balance_units"] == parse_ibt("374.5")

    print("\n4. Resubmitting the identical envelope must be an idempotent no-op")
    replay, created = ledger.apply_transfer(envelope)
    print(f"  result: created={created}, duplicate={not created}, same tx={replay['id'] == record['id']}")
    print(f"  Bob balance unchanged: {ledger.get_wallet(bob.wallet_id)['balance_ibt']} IBT")
    assert not created and ledger.get_wallet(bob.wallet_id)["balance_units"] == parse_ibt("125.5")

    print("\n5. Replay with a modified amount must be rejected")
    tampered = {
        "tx": {**envelope["tx"], "amount_units": parse_ibt("999")},
        "tx_id": envelope["tx_id"],
        "signature": envelope["signature"],
    }
    _expect_ledger_error("tampered envelope", "TX_ID_MISMATCH", ledger.apply_transfer, tampered)

    print("\n6. Forged signature: Mallory signs a transfer claiming to be Alice")
    forged = create_transfer(mallory, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    forged_claim = {
        "tx": {**forged["tx"], "from": alice.wallet_id},
        "tx_id": forged["tx_id"],
        "signature": forged["signature"],
    }
    # Recompute tx_id for the "from" field swap so only the signature is wrong.
    forged_claim["tx_id"] = compute_transfer_id(forged_claim["tx"])
    _expect_ledger_error("impersonation attempt", "INVALID_SIGNATURE", ledger.apply_transfer, forged_claim)

    print("\n7. Nonce reuse: Alice tries a second transfer with nonce 0")
    second = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    _expect_ledger_error("stale nonce", "NONCE_MISMATCH", ledger.apply_transfer, second)

    print("\n8. Overdraft: Mallory (0 IBT) tries to send 10 IBT")
    empty = create_transfer(mallory, to=bob.wallet_id, amount_units=parse_ibt("10"), nonce=0)
    _expect_ledger_error("insufficient funds", "INSUFFICIENT_FUNDS", ledger.apply_transfer, empty)

    print("\n9. Supply cap: attempting to issue more than the fixed 21,000,000 IBT")
    _expect_ledger_error(
        "issuance above cap",
        "SUPPLY_CAP_EXCEEDED",
        ledger.sandbox_issue,
        bob.wallet_id,
        MAX_SUPPLY_UNITS,
    )

    print("\n10. Full ledger verification")
    report = ledger.verify_ledger()
    print(
        f"  valid={report['valid']}  txs={report['checked']['transactions']}  "
        f"accounts={report['checked']['accounts']}  audit_events={report['checked']['audit_events']}"
    )
    print(f"  issued={report['supply_ibt']} IBT of {format_ibt(MAX_SUPPLY_UNITS)} IBT maximum")
    print(f"  ledger tip: {report['ledger_tip_hash']}")
    if not report["valid"]:
        for issue in report["issues"]:
            print(f"  ISSUE: {issue}")
        return 1

    print("\nDemo complete: all expected outcomes observed.")
    if cleanup is not None:
        cleanup.cleanup()
    return 0


def cmd_verify(args: argparse.Namespace) -> int:
    ledger = _open(args.db, args.mode)
    report = ledger.verify_ledger()
    print(f"valid:            {report['valid']}")
    print(f"transactions:     {report['checked']['transactions']}")
    print(f"accounts:         {report['checked']['accounts']}")
    print(f"audit events:     {report['checked']['audit_events']}")
    print(f"issued supply:    {report['supply_ibt']} IBT")
    print(f"maximum supply:   {format_ibt(MAX_SUPPLY_UNITS)} IBT")
    print(f"ledger tip hash:  {report['ledger_tip_hash']}")
    for issue in report["issues"]:
        print(f"ISSUE: {issue}")
    return 0 if report["valid"] else 1


def cmd_network(args: argparse.Namespace) -> int:
    ledger = _open(args.db, args.mode)
    state = ledger.network_state()
    for key in (
        "name",
        "symbol",
        "decimals",
        "issued_ibt",
        "max_supply_ibt",
        "mode",
        "wallets",
        "transactions",
        "ledger_tip_hash",
    ):
        print(f"{key}: {state[key]}")
    return 0


def cmd_init_db(args: argparse.Namespace) -> int:
    ledger = _open(args.db, args.mode)
    print(f"initialised IBOT ledger at {ledger.db_path} (mode={ledger.mode})")
    return 0


def cmd_serve(args: argparse.Namespace) -> int:
    import uvicorn

    os.environ["IBOT_DB_PATH"] = args.db
    os.environ["IBOT_MODE"] = args.mode
    from .api import create_app_from_env

    print(f"IBOT API on http://{args.host}:{args.port}  (db={args.db}, mode={args.mode})")
    print("Ledger explorer: /   OpenAPI docs: /docs")
    uvicorn.run(create_app_from_env(), host=args.host, port=args.port, log_level="info")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="ibot", description="IBOT Phase 1 ledger tools")
    parser.add_argument("--version", action="version", version=f"ibot {__version__}")
    sub = parser.add_subparsers(dest="command", required=True)

    demo = sub.add_parser("demo", help="run the end-to-end sandbox demonstration")
    demo.add_argument("--db", default=None, help="database path (default: temporary database)")
    demo.add_argument("--reset", action="store_true", help="delete an existing --db file before running")
    demo.set_defaults(func=cmd_demo)

    verify = sub.add_parser("verify", help="recompute and verify the entire ledger")
    verify.add_argument("--db", default=DEFAULT_DB)
    verify.add_argument("--mode", default="sandbox", choices=("sandbox", "production"))
    verify.set_defaults(func=cmd_verify)

    network = sub.add_parser("network", help="print network and supply state")
    network.add_argument("--db", default=DEFAULT_DB)
    network.add_argument("--mode", default="sandbox", choices=("sandbox", "production"))
    network.set_defaults(func=cmd_network)

    init = sub.add_parser("init-db", help="create or migrate the ledger database")
    init.add_argument("--db", default=DEFAULT_DB)
    init.add_argument("--mode", default="sandbox", choices=("sandbox", "production"))
    init.set_defaults(func=cmd_init_db)

    serve = sub.add_parser("serve", help="run the API and ledger explorer")
    serve.add_argument("--db", default=DEFAULT_DB)
    serve.add_argument("--mode", default="sandbox", choices=("sandbox", "production"))
    serve.add_argument("--host", default="127.0.0.1")
    serve.add_argument("--port", type=int, default=8000)
    serve.set_defaults(func=cmd_serve)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
