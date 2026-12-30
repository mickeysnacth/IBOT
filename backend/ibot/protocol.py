"""IBOT Phase 1 transaction protocol: wallet registration and signed IBT transfers.

Wire format (all amounts are integer atomic units, never floats):

Transfer envelope
{
  "tx": {
    "v": 1,
    "type": "transfer",
    "from": "ibt1...",
    "to": "ibt1...",
    "amount_units": 12550000000,
    "fee_units": 0,
    "nonce": 0,
    "created_at": "2026-12-30T12:00:00.000Z"
  },
  "tx_id": "tx_<sha256 hex>",
  "signature": "<base64url Ed25519 signature>"
}

The signature covers b"IBOT-TX-V1\\n" + canonical_json(tx). tx_id is derived
from canonical_json(tx), so any modification changes the id and breaks the
signature. nonce is the sender's per-wallet sequence number (0, 1, 2, ...)
and makes every signed transfer single-use at the ledger.
"""

from __future__ import annotations

import hashlib
import re

from .crypto import (
    CryptoError,
    WalletKeypair,
    canonical_json,
    decode_wallet_id,
    verify_signature,
    wallet_id_from_public_key,
)
from .money import MAX_SUPPLY_UNITS, MoneyError, validate_units
from .util import utc_now

PROTOCOL_VERSION = 1

TRANSFER_DOMAIN = b"IBOT-TX-V1\n"
TXID_DOMAIN = b"IBOT-TXID-V1\n"
ISSUE_DOMAIN = b"IBOT-ISSUE-V1\n"
REGISTER_DOMAIN = b"IBOT-WALLET-REGISTER-V1\n"

_ISSUANCE_ID_RE = re.compile(r"^iss_[0-9a-f]{32}$")
_TIMESTAMP_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?Z$")

_MAX_NONCE = 2 ** 53 - 1
_MAX_LABEL_LEN = 64


class ProtocolError(ValueError):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


def _require_int(value, name: str, *, minimum: int = 0, maximum: int | None = None) -> int:
    if type(value) is not int:
        raise ProtocolError("INVALID_REQUEST", f"{name} must be an integer")
    if value < minimum:
        raise ProtocolError("INVALID_REQUEST", f"{name} must be >= {minimum}")
    if maximum is not None and value > maximum:
        raise ProtocolError("INVALID_REQUEST", f"{name} must be <= {maximum}")
    return value


def _validate_wallet_id(value, field: str) -> str:
    if type(value) is not str:
        raise ProtocolError("INVALID_ADDRESS", f"{field} must be an IBOT wallet address")
    try:
        decode_wallet_id(value)
    except CryptoError as exc:
        raise ProtocolError("INVALID_ADDRESS", f"{field}: {exc}") from exc
    return value


def _validate_timestamp(value, field: str) -> str:
    if type(value) is not str or not _TIMESTAMP_RE.match(value):
        raise ProtocolError("INVALID_REQUEST", f"{field} must be an ISO-8601 UTC timestamp ending in Z")
    return value


# --- Wallet registration ---------------------------------------------------


def registration_message(wallet_id: str, public_key_b64: str) -> bytes:
    return REGISTER_DOMAIN + f"{wallet_id}\n{public_key_b64}".encode("ascii")


def create_wallet_registration(keypair: WalletKeypair, label: str | None = None) -> dict:
    wallet_id = keypair.wallet_id
    public_key_b64 = keypair.public_key_b64
    body = {
        "public_key": public_key_b64,
        "signature": keypair.sign(registration_message(wallet_id, public_key_b64)),
    }
    if label is not None:
        body["label"] = label
    return body


def verify_wallet_registration(public_key_b64, signature) -> tuple[str, bytes]:
    """Verify proof of possession and return (wallet_id, public_key_bytes)."""
    if type(public_key_b64) is not str or type(signature) is not str:
        raise ProtocolError("INVALID_REQUEST", "public_key and signature must be strings")
    try:
        public_key = decode_wallet_id_bytes(public_key_b64)
        wallet_id = wallet_id_from_public_key(public_key)
    except CryptoError as exc:
        raise ProtocolError("INVALID_PUBLIC_KEY", f"invalid Ed25519 public key: {exc}") from exc
    message = registration_message(wallet_id, public_key_b64)
    if not verify_signature(public_key, message, signature):
        raise ProtocolError("INVALID_SIGNATURE", "wallet registration proof of possession is invalid")
    return wallet_id, public_key


def decode_wallet_id_bytes(public_key_b64: str) -> bytes:
    from .crypto import b64u_decode

    try:
        public_key = b64u_decode(public_key_b64)
    except CryptoError as exc:
        raise CryptoError(str(exc)) from exc
    if len(public_key) != 32:
        raise CryptoError("Ed25519 public key must be 32 bytes")
    return public_key


# --- Transfers -------------------------------------------------------------


def compute_transfer_id(unsigned_tx: dict) -> str:
    return "tx_" + hashlib.sha256(TXID_DOMAIN + canonical_json(unsigned_tx)).hexdigest()


def transfer_sign_bytes(unsigned_tx: dict) -> bytes:
    return TRANSFER_DOMAIN + canonical_json(unsigned_tx)


def validate_transfer_unsigned(tx) -> dict:
    """Validate structure and fields of an unsigned transfer; returns it."""
    if type(tx) is not dict:
        raise ProtocolError("INVALID_REQUEST", "tx must be a JSON object")
    expected = {"v", "type", "from", "to", "amount_units", "fee_units", "nonce", "created_at"}
    if set(tx.keys()) != expected:
        raise ProtocolError(
            "INVALID_REQUEST",
            "transaction fields must be exactly: " + ", ".join(sorted(expected)),
        )
    if type(tx["v"]) is not int or tx["v"] != PROTOCOL_VERSION:
        raise ProtocolError("UNSUPPORTED_VERSION", f"only protocol version {PROTOCOL_VERSION} is supported")
    if tx["type"] != "transfer":
        raise ProtocolError("INVALID_REQUEST", "transaction type must be 'transfer'")

    sender = _validate_wallet_id(tx["from"], "from")
    recipient = _validate_wallet_id(tx["to"], "to")
    if sender == recipient:
        raise ProtocolError("SELF_TRANSFER", "sender and recipient must be different wallets")

    try:
        amount = validate_units(tx["amount_units"])
    except MoneyError as exc:
        raise ProtocolError("INVALID_AMOUNT", str(exc)) from exc
    if amount > MAX_SUPPLY_UNITS:
        raise ProtocolError("INVALID_AMOUNT", "amount exceeds maximum supply")

    fee = _require_int(tx["fee_units"], "fee_units")
    if fee != 0:
        raise ProtocolError("INVALID_FEE", "fees must be zero in protocol version 1")

    _require_int(tx["nonce"], "nonce", maximum=_MAX_NONCE)
    _validate_timestamp(tx["created_at"], "created_at")
    return tx


def verify_transfer_envelope(envelope) -> tuple[dict, str, str]:
    """Validate a transfer envelope without checking the signature against a
    public key. Returns (unsigned_tx, tx_id, signature_b64)."""
    if type(envelope) is not dict:
        raise ProtocolError("INVALID_REQUEST", "envelope must be a JSON object")
    if set(envelope.keys()) != {"tx", "tx_id", "signature"}:
        raise ProtocolError("INVALID_REQUEST", "envelope fields must be exactly: signature, tx, tx_id")
    tx = validate_transfer_unsigned(envelope["tx"])
    tx_id = compute_transfer_id(tx)
    if type(envelope["tx_id"]) is not str or envelope["tx_id"] != tx_id:
        raise ProtocolError("TX_ID_MISMATCH", "tx_id does not match the transaction payload")
    if type(envelope["signature"]) is not str:
        raise ProtocolError("INVALID_SIGNATURE", "signature must be a base64url string")
    return tx, tx_id, envelope["signature"]


def check_transfer_signature(tx: dict, signature: str, sender_public_key_b64: str) -> None:
    try:
        public_key = decode_wallet_id_bytes(sender_public_key_b64)
    except CryptoError as exc:
        raise ProtocolError("UNKNOWN_ACCOUNT", "registered sender public key is malformed") from exc
    if not verify_signature(public_key, transfer_sign_bytes(tx), signature):
        raise ProtocolError("INVALID_SIGNATURE", "transaction signature is invalid for the sender wallet")


def create_transfer(
    keypair: WalletKeypair,
    *,
    to: str,
    amount_units: int,
    nonce: int,
    fee_units: int = 0,
    created_at: str | None = None,
) -> dict:
    """Build and sign a transfer envelope locally (wallet side)."""
    tx = {
        "v": PROTOCOL_VERSION,
        "type": "transfer",
        "from": keypair.wallet_id,
        "to": to,
        "amount_units": amount_units,
        "fee_units": fee_units,
        "nonce": nonce,
        "created_at": created_at or utc_now(),
    }
    validate_transfer_unsigned(tx)
    envelope = {
        "tx": tx,
        "tx_id": compute_transfer_id(tx),
        "signature": keypair.sign(transfer_sign_bytes(tx)),
    }
    verify_transfer_envelope(envelope)
    check_transfer_signature(tx, envelope["signature"], keypair.public_key_b64)
    return envelope


# --- Simulated issuance (sandbox only) -------------------------------------


def validate_issuance_id(value) -> str:
    if type(value) is not str or not _ISSUANCE_ID_RE.match(value):
        raise ProtocolError("INVALID_REQUEST", "issuance_id must match iss_<32 lowercase hex chars>")
    return value


def make_issue_body(to: str, amount_units: int, issuance_id: str, issued_by: str = "sandbox") -> dict:
    _validate_wallet_id(to, "to")
    try:
        validate_units(amount_units)
    except MoneyError as exc:
        raise ProtocolError("INVALID_AMOUNT", str(exc)) from exc
    validate_issuance_id(issuance_id)
    if issued_by != "sandbox":
        raise ProtocolError("INVALID_REQUEST", "only sandbox issuance is supported in Phase 1")
    return {
        "v": PROTOCOL_VERSION,
        "type": "issue",
        "to": to,
        "amount_units": amount_units,
        "issuance_id": issuance_id,
        "issued_by": issued_by,
    }


def compute_issue_id(body: dict) -> str:
    return "tx_" + hashlib.sha256(ISSUE_DOMAIN + canonical_json(body)).hexdigest()


def verify_issue_payload(body) -> dict:
    if type(body) is not dict:
        raise ProtocolError("INVALID_REQUEST", "issue payload must be a JSON object")
    expected = {"v", "type", "to", "amount_units", "issuance_id", "issued_by"}
    if set(body.keys()) != expected:
        raise ProtocolError("INVALID_REQUEST", "issue payload fields are invalid")
    if type(body["v"]) is not int or body["v"] != PROTOCOL_VERSION:
        raise ProtocolError("UNSUPPORTED_VERSION", "unsupported issue payload version")
    if body["type"] != "issue":
        raise ProtocolError("INVALID_REQUEST", "payload type must be 'issue'")
    rebuilt = make_issue_body(body["to"], body["amount_units"], body["issuance_id"], body["issued_by"])
    return rebuilt


def validate_label(label) -> str | None:
    if label is None:
        return None
    if type(label) is not str or len(label) > _MAX_LABEL_LEN:
        raise ProtocolError("INVALID_LABEL", f"label must be a string of at most {_MAX_LABEL_LEN} characters")
    return label
