import pytest

from ibot.crypto import WalletKeypair, canonical_json
from ibot.money import parse_ibt
from ibot.protocol import (
    ProtocolError,
    check_transfer_signature,
    compute_transfer_id,
    create_transfer,
    create_wallet_registration,
    verify_transfer_envelope,
    verify_wallet_registration,
)


def test_wallet_registration_proof_of_possession():
    kp = WalletKeypair.generate()
    reg = create_wallet_registration(kp, label="Alice")
    wallet_id, pub = verify_wallet_registration(reg["public_key"], reg["signature"])
    assert wallet_id == kp.wallet_id
    assert pub == kp.public_key

    other = WalletKeypair.generate()
    forged = {"public_key": kp.public_key_b64, "signature": other.sign(b"anything")}
    with pytest.raises(ProtocolError) as exc:
        verify_wallet_registration(forged["public_key"], forged["signature"])
    assert exc.value.code == "INVALID_SIGNATURE"


def test_transfer_envelope_structure_and_id():
    alice, bob = WalletKeypair.generate(), WalletKeypair.generate()
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1.5"), nonce=0)
    assert set(envelope) == {"tx", "tx_id", "signature"}
    assert envelope["tx_id"] == compute_transfer_id(envelope["tx"])
    tx, tx_id, sig = verify_transfer_envelope(envelope)
    assert tx == envelope["tx"] and tx_id == envelope["tx_id"] and sig == envelope["signature"]
    check_transfer_signature(tx, sig, alice.public_key_b64)

    with pytest.raises(ProtocolError) as exc:
        check_transfer_signature(tx, sig, bob.public_key_b64)
    assert exc.value.code == "INVALID_SIGNATURE"


@pytest.mark.parametrize(
    "field,value,code",
    [
        ("amount_units", parse_ibt("2"), "TX_ID_MISMATCH"),
        ("to", WalletKeypair.generate().wallet_id, "TX_ID_MISMATCH"),
        ("nonce", 1, "TX_ID_MISMATCH"),
        ("fee_units", 1, "INVALID_FEE"),
        ("amount_units", 1.5, "INVALID_AMOUNT"),
        ("amount_units", True, "INVALID_AMOUNT"),
        ("amount_units", 0, "INVALID_AMOUNT"),
        ("amount_units", "100", "INVALID_AMOUNT"),
        ("created_at", "yesterday", "INVALID_REQUEST"),
        ("v", 2, "UNSUPPORTED_VERSION"),
        ("type", "issue", "INVALID_REQUEST"),
    ],
)
def test_malformed_transfers_are_rejected(field, value, code):
    alice, bob = WalletKeypair.generate(), WalletKeypair.generate()
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    envelope["tx"][field] = value
    with pytest.raises(ProtocolError) as exc:
        verify_transfer_envelope(envelope)
    assert exc.value.code == code


def test_tampering_breaks_signature_even_if_tx_id_is_recomputed():
    alice, bob = WalletKeypair.generate(), WalletKeypair.generate()
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    envelope["tx"]["amount_units"] = parse_ibt("1000")
    envelope["tx_id"] = compute_transfer_id(envelope["tx"])
    tx, _, sig = verify_transfer_envelope(envelope)
    with pytest.raises(ProtocolError) as exc:
        check_transfer_signature(tx, sig, alice.public_key_b64)
    assert exc.value.code == "INVALID_SIGNATURE"


def test_self_transfer_and_unknown_fields_rejected():
    alice = WalletKeypair.generate()
    with pytest.raises(ProtocolError) as exc:
        create_transfer(alice, to=alice.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    assert exc.value.code == "SELF_TRANSFER"

    bob = WalletKeypair.generate()
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    envelope["tx"]["memo"] = "unexpected"
    with pytest.raises(ProtocolError) as exc:
        verify_transfer_envelope(envelope)
    assert exc.value.code == "INVALID_REQUEST"

    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    envelope["extra"] = "nope"
    with pytest.raises(ProtocolError) as exc:
        verify_transfer_envelope(envelope)
    assert exc.value.code == "INVALID_REQUEST"


def test_invalid_address_rejected():
    alice = WalletKeypair.generate()
    with pytest.raises(ProtocolError) as exc:
        create_transfer(alice, to="ibt1notavalidaddress", amount_units=parse_ibt("1"), nonce=0)
    assert exc.value.code == "INVALID_ADDRESS"


def test_signature_is_domain_separated():
    alice, bob = WalletKeypair.generate(), WalletKeypair.generate()
    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    raw = canonical_json(envelope["tx"])
    assert verify_signature_raw(alice, b"IBOT-WRONG-DOMAIN\n" + raw, envelope["signature"]) is False


def verify_signature_raw(kp, message, signature):
    from ibot.crypto import verify_signature

    return verify_signature(kp.public_key, message, signature)
