#!/usr/bin/env python3
"""Cross-checks the Android wallet's Java crypto/protocol core against the Python
reference implementation and the ledger.

Usage (from the repository root or anywhere):
    python3 android/tools/verify_parity.py

Requires a JDK (javac + java) and the backend Python dependencies. The Android
core is compiled to a temp directory and never touches the app build.
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "backend"
CORE_SRC = ROOT / "android" / "app" / "src" / "main" / "java" / "com" / "ibot" / "wallet" / "core"
BC_JAR = ROOT / "android" / "app" / "libs" / "bcprov-jdk18on-1.77.jar"

sys.path.insert(0, str(BACKEND))

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402

from ibot import protocol  # noqa: E402
from ibot.crypto import WalletKeypair  # noqa: E402
from ibot.ledger import Ledger  # noqa: E402


def find_jdk() -> tuple[str, str]:
    home = os.environ.get("JAVA_HOME")
    if home:
        javac = os.path.join(home, "bin", "javac")
        java = os.path.join(home, "bin", "java")
        if os.path.exists(javac) and os.path.exists(java):
            return javac, java
    javac = shutil.which("javac")
    java = shutil.which("java")
    if not javac or not java:
        raise SystemExit("JDK not found: set JAVA_HOME or put javac/java on PATH")
    return javac, java


def run_java_selftest() -> dict:
    javac, java = find_jdk()
    with tempfile.TemporaryDirectory(prefix="ibot-parity-") as tmp:
        sources = sorted(str(p) for p in CORE_SRC.glob("*.java"))
        subprocess.run(
            [javac, "-cp", str(BC_JAR), "-d", tmp, *sources],
            check=True,
        )
        out = subprocess.check_output(
            [java, "-cp", f"{tmp}{os.pathsep}{BC_JAR}", "com.ibot.wallet.core.SelfTest"],
            text=True,
        )
        return json.loads(out)


def verify() -> dict:
    vectors = run_java_selftest()

    key_a = WalletKeypair(Ed25519PrivateKey.from_private_bytes(bytes([1]) * 32))
    key_b = WalletKeypair(Ed25519PrivateKey.from_private_bytes(bytes([2]) * 32))

    assert vectors["address_a"] == key_a.wallet_id, "wallet A address mismatch"
    assert vectors["address_b"] == key_b.wallet_id, "wallet B address mismatch"
    assert vectors["pub_a"] == key_a.public_key_b64, "public key mismatch"
    assert vectors["reg_sig"] == protocol.create_wallet_registration(key_a)["signature"], (
        "registration signature mismatch"
    )

    envelope = vectors["envelope"]
    tx, tx_id, sig = protocol.verify_transfer_envelope(envelope)
    assert tx_id == vectors["tx_id"], "tx id mismatch"
    protocol.check_transfer_signature(tx, sig, key_a.public_key_b64)
    expected = protocol.create_transfer(
        key_a,
        to=key_b.wallet_id,
        amount_units=12_550_000_000,
        nonce=0,
        created_at="2026-12-30T12:00:00.000Z",
    )
    assert envelope == expected, "signed transfer envelope mismatch"
    assert tx["amount_units"] == 12_550_000_000

    # End-to-end: register the Java-derived wallet, fund it, settle the Java-signed
    # transfer on a scratch ledger and verify the whole chain.
    with tempfile.TemporaryDirectory(prefix="ibot-parity-ledger-") as tmp:
        ledger = Ledger(os.path.join(tmp, "parity.db"), mode="sandbox")
        ledger.register_wallet(key_a.public_key_b64, vectors["reg_sig"], "java-parity-a")
        ledger.register_wallet(
            key_b.public_key_b64,
            protocol.create_wallet_registration(key_b)["signature"],
            "java-parity-b",
        )
        ledger.sandbox_issue(key_a.wallet_id, 200 * 10**8, "iss_" + "11" * 16)
        record, created = ledger.apply_transfer(envelope)
        assert created, "Java-signed transfer was treated as a duplicate"
        assert record["id"] == vectors["tx_id"]
        assert record["status"] == "settled"
        assert record["from"] == key_a.wallet_id
        assert record["to"] == key_b.wallet_id
        assert record["amount_units"] == 12_550_000_000
        assert record["nonce"] == 0
        assert ledger.get_wallet(key_a.wallet_id)["balance_units"] == 7_450_000_000
        assert ledger.get_wallet(key_b.wallet_id)["balance_units"] == 12_550_000_000
        # Replay is idempotent, not double-spent.
        again, created_again = ledger.apply_transfer(envelope)
        assert not created_again and again["id"] == record["id"]
        result = ledger.verify_ledger()
        assert result["valid"], f"ledger invalid: {result['issues']}"
        assert result["checked"]["transactions"] == 2

    return {
        "address_a": key_a.wallet_id,
        "address_b": key_b.wallet_id,
        "tx_id": vectors["tx_id"],
        "tests": [
            "address derivation",
            "public key derivation",
            "wallet registration signature",
            "canonical transfer JSON",
            "transaction id",
            "Ed25519 transfer signature",
            "envelope format",
            "ledger settlement + balances + replay protection + full verification",
        ],
    }


def main() -> int:
    if not BC_JAR.exists():
        raise SystemExit(f"Missing BouncyCastle jar: {BC_JAR}")
    result = verify()
    print("Java <-> Python parity: OK")
    for test in result["tests"]:
        print("  passed:", test)
    print("  wallet A:", result["address_a"])
    print("  wallet B:", result["address_b"])
    print("  tx_id:   ", result["tx_id"])
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
