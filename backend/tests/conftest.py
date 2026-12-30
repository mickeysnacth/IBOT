import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ibot.crypto import WalletKeypair  # noqa: E402
from ibot.ledger import Ledger  # noqa: E402
from ibot.protocol import create_wallet_registration  # noqa: E402


@pytest.fixture
def ledger(tmp_path):
    return Ledger(str(tmp_path / "ledger.db"), mode="sandbox")


@pytest.fixture
def make_wallet(ledger):
    def _make(label="wallet"):
        kp = WalletKeypair.generate()
        reg = create_wallet_registration(kp, label=label)
        wallet, created = ledger.register_wallet(reg["public_key"], reg["signature"], reg["label"])
        assert created is True
        return kp, wallet

    return _make
