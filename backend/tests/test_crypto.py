import pytest

from ibot.crypto import (
    CryptoError,
    WalletKeypair,
    b64u_decode,
    b64u_encode,
    canonical_json,
    decode_wallet_id,
    verify_signature,
    wallet_id_from_public_key,
)


def test_base64url_roundtrip_and_canonical():
    for data in (b"", b"\x00\xff" * 10, b"hello"):
        encoded = b64u_encode(data)
        assert "=" not in encoded
        assert b64u_decode(encoded) == data
    with pytest.raises(CryptoError):
        b64u_decode("ab=")  # padded form is not canonical
    with pytest.raises(CryptoError):
        b64u_decode("!!!!")


def test_canonical_json_is_deterministic():
    a = {"b": 1, "a": [True, None, "x"]}
    b = {"a": [True, None, "x"], "b": 1}
    assert canonical_json(a) == canonical_json(b) == b'{"a":[true,null,"x"],"b":1}'


@pytest.mark.parametrize(
    "bad",
    [
        {"amount": 1.0},
        {"nested": [1, {"x": 0.1}]},
        {1: "non-string key"},
        {"x": object()},
    ],
)
def test_canonical_json_rejects_floats_and_non_json(bad):
    with pytest.raises(CryptoError):
        canonical_json(bad)


def test_wallet_address_derivation_and_checksum():
    kp = WalletKeypair.generate()
    assert kp.wallet_id == wallet_id_from_public_key(kp.public_key)
    assert kp.wallet_id.startswith("ibt1")
    assert len(kp.wallet_id) == 44
    assert decode_wallet_id(kp.wallet_id) == decode_wallet_id(kp.wallet_id)

    tampered = kp.wallet_id[:-1] + ("a" if kp.wallet_id[-1] != "a" else "b")
    with pytest.raises(CryptoError):
        decode_wallet_id(tampered)
    with pytest.raises(CryptoError):
        decode_wallet_id(kp.wallet_id.upper())
    with pytest.raises(CryptoError):
        decode_wallet_id("ibt1short")
    with pytest.raises(CryptoError):
        decode_wallet_id("xyz1" + kp.wallet_id[4:])


def test_two_keypairs_have_different_addresses():
    a, b = WalletKeypair.generate(), WalletKeypair.generate()
    assert a.wallet_id != b.wallet_id


def test_sign_and_verify():
    kp = WalletKeypair.generate()
    message = b"IBOT test message"
    signature = kp.sign(message)
    assert verify_signature(kp.public_key, message, signature) is True
    assert verify_signature(kp.public_key, message + b"!", signature) is False
    assert verify_signature(WalletKeypair.generate().public_key, message, signature) is False
    assert verify_signature(kp.public_key, message, signature[:-2]) is False
    assert verify_signature(kp.public_key, message, "not-a-signature") is False


def test_keypair_repr_does_not_expose_secrets():
    kp = WalletKeypair.generate()
    text = repr(kp)
    assert kp.wallet_id in text
    assert "private" not in text.lower()
    assert not hasattr(kp, "private_key")
    assert not hasattr(kp, "private_bytes")
