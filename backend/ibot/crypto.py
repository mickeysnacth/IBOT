"""Cryptographic primitives for IBOT: Ed25519 identities, canonical JSON,
base64url encoding and checksummed wallet addresses.

Private keys never leave the WalletKeypair object and are never serialised
by this module. Key storage on real devices is the Android Keystore's job
(Phase 2/3); this module only implements the protocol mathematics.
"""

from __future__ import annotations

import base64
import hashlib
import json

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)


class CryptoError(ValueError):
    pass


def b64u_encode(data: bytes) -> str:
    if not isinstance(data, (bytes, bytearray)):
        raise CryptoError("b64u_encode expects bytes")
    return base64.urlsafe_b64encode(bytes(data)).rstrip(b"=").decode("ascii")


def b64u_decode(text: str) -> bytes:
    if type(text) is not str:
        raise CryptoError("expected a base64url string")
    if not text:
        return b""
    padded = text + "=" * (-len(text) % 4)
    try:
        data = base64.urlsafe_b64decode(padded.encode("ascii"))
    except Exception as exc:  # binascii.Error, UnicodeEncodeError
        raise CryptoError("invalid base64url encoding") from exc
    if b64u_encode(data) != text:
        raise CryptoError("non-canonical base64url encoding")
    return data


def _assert_canonical_json_value(value, depth: int = 0) -> None:
    if depth > 16:
        raise CryptoError("JSON value is nested too deeply")
    if value is None or type(value) is bool or type(value) is str or type(value) is int:
        return
    if type(value) is float:
        raise CryptoError("floating point values are forbidden in canonical JSON")
    if type(value) is list:
        for item in value:
            _assert_canonical_json_value(item, depth + 1)
        return
    if type(value) is dict:
        for key, item in value.items():
            if type(key) is not str:
                raise CryptoError("JSON object keys must be strings")
            _assert_canonical_json_value(item, depth + 1)
        return
    raise CryptoError(f"unsupported JSON value type: {type(value).__name__}")


def canonical_json(value) -> bytes:
    """Deterministic UTF-8 JSON used for signing, hashing and tx-id derivation.

    Rules: sorted object keys, no insignificant whitespace, UTF-8, integers
    only (no floats, no NaN/Infinity), no duplicate keys (Python dicts cannot
    hold duplicates), no custom objects.
    """
    _assert_canonical_json_value(value)
    try:
        text = json.dumps(
            value,
            sort_keys=True,
            separators=(",", ":"),
            ensure_ascii=False,
            allow_nan=False,
        )
    except (TypeError, ValueError) as exc:
        raise CryptoError(f"value cannot be canonicalised: {exc}") from exc
    return text.encode("utf-8")


# --- Wallet addresses ------------------------------------------------------

ADDRESS_PREFIX = "ibt1"
_ADDRESS_VERSION = 0x1B
_ADDRESS_HASH_BYTES = 20
_ADDRESS_CHECKSUM_BYTES = 4
_ADDRESS_PAYLOAD_BYTES = 1 + _ADDRESS_HASH_BYTES + _ADDRESS_CHECKSUM_BYTES


def wallet_id_from_public_key(public_key: bytes) -> str:
    """Derive an IBOT wallet address from a 32-byte Ed25519 public key.

    Layout before base32: version(1) || blake2b-160(public_key) || checksum(4).
    The address is 'ibt1' + lowercase unpadded RFC 4648 base32 of the payload.
    """
    if not isinstance(public_key, (bytes, bytearray)) or len(public_key) != 32:
        raise CryptoError("an Ed25519 public key must be exactly 32 bytes")
    digest = hashlib.blake2b(bytes(public_key), digest_size=_ADDRESS_HASH_BYTES).digest()
    body = bytes([_ADDRESS_VERSION]) + digest
    checksum = hashlib.sha256(b"IBOT-ADDR-V1" + body).digest()[:_ADDRESS_CHECKSUM_BYTES]
    payload = body + checksum
    encoded = base64.b32encode(payload).decode("ascii").rstrip("=").lower()
    return ADDRESS_PREFIX + encoded


def decode_wallet_id(wallet_id: str) -> bytes:
    """Validate a wallet address and return its 20-byte public-key hash."""
    if type(wallet_id) is not str or not wallet_id.startswith(ADDRESS_PREFIX):
        raise CryptoError("invalid wallet address prefix")
    body_text = wallet_id[len(ADDRESS_PREFIX):]
    expected_len = -(-_ADDRESS_PAYLOAD_BYTES * 8 // 5)  # 40 chars
    if len(body_text) != expected_len or not body_text.islower():
        raise CryptoError("invalid wallet address encoding")
    try:
        raw = base64.b32decode(body_text.upper() + "=" * (-len(body_text) % 8))
    except Exception as exc:
        raise CryptoError("invalid wallet address encoding") from exc
    if len(raw) != _ADDRESS_PAYLOAD_BYTES:
        raise CryptoError("invalid wallet address length")
    body, checksum = raw[:-_ADDRESS_CHECKSUM_BYTES], raw[-_ADDRESS_CHECKSUM_BYTES:]
    expected = hashlib.sha256(b"IBOT-ADDR-V1" + body).digest()[:_ADDRESS_CHECKSUM_BYTES]
    if checksum != expected:
        raise CryptoError("wallet address checksum mismatch")
    if body[0] != _ADDRESS_VERSION:
        raise CryptoError("unsupported wallet address version")
    # Re-encode check: guarantees a single canonical spelling per identity.
    if wallet_id_from_public_key_hash(body[1:]) != wallet_id:
        raise CryptoError("non-canonical wallet address")
    return body[1:]


def wallet_id_from_public_key_hash(public_key_hash: bytes) -> str:
    if len(public_key_hash) != _ADDRESS_HASH_BYTES:
        raise CryptoError("invalid public key hash length")
    body = bytes([_ADDRESS_VERSION]) + bytes(public_key_hash)
    checksum = hashlib.sha256(b"IBOT-ADDR-V1" + body).digest()[:_ADDRESS_CHECKSUM_BYTES]
    encoded = base64.b32encode(body + checksum).decode("ascii").rstrip("=").lower()
    return ADDRESS_PREFIX + encoded


# --- Ed25519 keys ----------------------------------------------------------


class WalletKeypair:
    """An Ed25519 signing keypair. The private key is deliberately not
    exportable through any public attribute or method."""

    __slots__ = ("_private_key", "_public_key")

    def __init__(self, private_key: Ed25519PrivateKey):
        self._private_key = private_key
        self._public_key = private_key.public_key().public_bytes(
            serialization.Encoding.Raw, serialization.PublicFormat.Raw
        )

    @classmethod
    def generate(cls) -> "WalletKeypair":
        return cls(Ed25519PrivateKey.generate())

    @property
    def public_key(self) -> bytes:
        return self._public_key

    @property
    def public_key_b64(self) -> str:
        return b64u_encode(self._public_key)

    @property
    def wallet_id(self) -> str:
        return wallet_id_from_public_key(self._public_key)

    def sign(self, message: bytes) -> str:
        return b64u_encode(self._private_key.sign(bytes(message)))

    def __repr__(self) -> str:  # never expose key material
        return f"<WalletKeypair {self.wallet_id}>"


def verify_signature(public_key: bytes, message: bytes, signature_b64: str) -> bool:
    try:
        signature = b64u_decode(signature_b64)
        if len(signature) != 64 or len(public_key) != 32:
            return False
        Ed25519PublicKey.from_public_bytes(public_key).verify(signature, bytes(message))
        return True
    except (CryptoError, InvalidSignature, ValueError):
        return False
