# IBOT Encrypted Payment Envelope (`.IBT`) — Format Specification v1

Status: **specification only**. The codec, wallet UX and ledger reservation/claim
types are implemented in Phases 4–5. Phase 1 provides the monetary protocol this
builds on. Cryptographic primitives: **AES-256-GCM** (authenticated encryption),
**X25519 + HKDF-SHA256** (key agreement), **Ed25519** (signatures), canonical JSON
as defined in `monetary-protocol.md`.

Key facts up front:

- **A copied file is not a double spend.** Duplicate redemption is prevented by
  ledger state (reservations / nonce / unique transaction IDs), not by pretending
  files cannot be copied.
- **A screenshot is never payment proof.** Only the ledger (IBT) or the payment
  provider + IBOT receipt (external money) establishes settlement.
- **Recipient binding** is enforced cryptographically and at redemption: a file
  generated for wallet X cannot be redeemed into wallet Y.
- Two classes exist because online reservations and fully offline instruments
  have **different security guarantees** (§2).

---

## 1. File and transport

- Extension: `.IBT`; one UTF-8 JSON document (object), maximum **64 KiB**.
- Media type: `application/vnd.ibot.envelope+json`.
- Transport-agnostic: file share, QR (multi-part if needed), NFC, Bluetooth.
  Payloads received over any transport are untrusted bytes and validated identically.
- Unknown JSON fields, duplicate JSON keys, wrong types, non-canonical base64url,
  trailing data, wrong version, oversized files → reject as **INVALID (RED)**.

---

## 2. Envelope classes and guarantees

### Class A — `reserved` (recommended; final settlement)

Created **online** by the sender:

1. Wallet creates a ledger **reserve** transaction (new transaction type, Phase 5)
   that moves `amount` IBT from the sender's spendable balance into an
   `sys:reserved` escrow ledger account and records a reservation:
   `reservation_id`, `envelope_id` (unique), sender, recipient, amount,
   `expires_at`, status `active`. The sender's nonce is consumed. This is a signed,
   audited ledger transaction.
2. Wallet builds the `.IBT` file referencing that reservation.
3. Recipient redeems by submitting a **claim** signed with their wallet identity
   key. The ledger atomically converts the reservation into a transfer:
   escrow → recipient, reservation → `claimed`, ledger transaction recorded.
4. If unclaimed by `expires_at`, the reservation can be released back to the
   sender (escrow → sender, status `released`); a claim after expiry is rejected.

**Guarantee:** recipient gets settled IBT or the reservation is released; the same
reservation can never be claimed twice, no matter how many copies of the file
exist. Sender cannot reclaim after a valid claim. This is the preferred flow.

### Class B — `offline_cheque` (provisional until settled)

Created while the sender has **no ledger connectivity**:

- The inner plaintext contains a complete, sender-signed **transfer instruction**
  (`type: "transfer"`, specific nonce, recipient, amount, expiry extension, v1
  transfer rules). No funds move at creation.
- Recipient submits it to the ledger (usually via their own online connection)
  before expiry. Ledger validates signature, nonce, balance and status as usual.
- If the sender's nonce was already used (e.g. the sender created two cheques with
  the same nonce, or later spent online), the cheque fails at redemption.
- **Recipient bears issuer double-spend risk.** The wallet must label this as
  *offline payment — provisional until settled* and apply offline exposure limits
  (Phase 6). Offline cheque verification on a disconnected device is **YELLOW**
  (valid signature, not settled), never GREEN.
- Expiry: instruction carries `expires_at`; claim transactions for envelope
  instructions are rejected after expiry (Phase 5 extends the transfer validation
  for envelope-class instructions; plain v1 transfers have no expiry).

**Honest limitation:** between two devices that are both completely offline with
no shared trusted mechanism, no protocol can prevent double-spend. Class B bounds
and discloses the risk; Class A eliminates it while online.

---

## 3. Keys

Each wallet has two distinct keys — **do not reuse one key for signing and ECDH**:

| Key | Algorithm | Purpose | Publication |
|---|---|---|---|
| Identity / signing key | Ed25519 | wallet address, transaction signatures, envelope signatures | registered on ledger (Phase 1) |
| Encryption key | X25519 | decrypting envelopes addressed to this wallet | published as a signed key bundle |

**Encryption key bundle** (Phase 2/4):

```json
{
  "wallet_id": "ibt1…",
  "encryption_public_key": "<b64url 32-byte X25519 public key>",
  "proof": "<b64url Ed25519 signature>"
}
```

`proof` signs `"IBOT-ENCKEY-V1\n" + wallet_id + "\n" + encryption_public_key`.
Senders fetch the bundle from the ledger and **must verify** `proof`; they must not
accept an unsigned encryption key from a directory or message. Key rotation
publishes a new bundle; old envelopes may remain decryptable with retained keys.

- Sender generates a fresh **ephemeral X25519 keypair per envelope**. The ephemeral
  private key is discarded after encryption.
- Recipient's static X25519 private key stays on-device (Android Keystore).
- No forward secrecy against later compromise of the recipient's static key:
  recorded envelopes can be decrypted if that key leaks. This is a documented
  trade-off of asynchronous delivery (future versions may use per-device prekeys).

---

## 4. Outer envelope (plaintext JSON)

```json
{
  "format": "IBOT-ENVELOPE",
  "v": 1,
  "alg": { "kem": "X25519-HKDF-SHA256", "enc": "AES-256-GCM", "sig": "Ed25519" },
  "envelope_id": "env_<32 lowercase hex>",
  "class": "reserved",
  "sender": "ibt1…",
  "recipient": "ibt1…",
  "created_at": "2026-12-30T12:00:00.000Z",
  "expires_at": "2026-12-31T12:00:00.000Z",
  "ephemeral_public_key": "<b64url 32 bytes>",
  "nonce": "<b64url 12 bytes>",
  "ciphertext": "<b64url AES-256-GCM ciphertext || 16-byte tag>",
  "signature": "<b64url 64 bytes>"
}
```

Rules:

- All fields required, no extras; `alg` must match exactly; `v == 1`;
  `class ∈ {reserved, offline_cheque}`.
- `envelope_id`: 128-bit CSPRNG random, unique per envelope (also enforced by the
  ledger reservation/envelope registry).
- `sender`, `recipient`: valid checksummed `ibt1…` addresses.
- `expires_at > created_at`, both ISO-8601 UTC with millisecond form.
- Metadata visibility: sender, recipient, class and timestamps are **not
  encrypted** (needed for routing, UI and replay registry). This leaks who paid
  whom and when to anyone holding the file. Amount, reservation reference,
  instruction and note are encrypted.
- `nonce`: 12 random bytes from a CSPRNG. **Never reuse** a (key, nonce) pair;
  fresh ephemeral key per envelope already guarantees a fresh key, nonce is
  independently random as defence in depth.
- `ciphertext` = AES-256-GCM output with the 16-byte authentication tag appended
  (standard `cryptography` `AESGCM.encrypt` output).
- `signature` covers the entire envelope body (everything except `signature`).

### 4.1 Associated data (AAD)

```
aad = b"IBOT-ENVELOPE-AAD-V1\n" || canonical_json({
  "format", "v", "alg", "envelope_id", "class", "sender", "recipient",
  "created_at", "expires_at", "ephemeral_public_key", "nonce"
})
```

The AAD is passed to AES-256-GCM. Any change to header metadata fails GCM
authentication even before signature checking.

### 4.2 Key derivation

1. `shared = X25519(ephemeral_private, recipient_encryption_public)` on sender;
   `shared = X25519(recipient_encryption_private, ephemeral_public)` on recipient.
   Reject an all-zero shared secret (low-order point).
2. `salt = SHA-256(aad)`.
3. `info = b"IBOT-ENVELOPE-KEY-V1\n" || envelope_id_ascii`.
4. `key = HKDF-SHA256(ikm=shared, salt=salt, info=info, length=32)`.
5. `plaintext = AES-256-GCM-Decrypt(key, nonce, ciphertext, aad)`. Failure →
   **INVALID (RED)**: wrong recipient key, altered header or altered ciphertext.

### 4.3 Envelope signature

```
body = envelope object without "signature"
digest = SHA-256(canonical_json(body))                 // 32 bytes
signature_message = b"IBOT-ENVELOPE-V1\n" || lowercase_hex(digest)
signature = Ed25519_sign(sender_identity_key, signature_message)
```

Edited metadata, ciphertext, nonce or ephemeral key changes `digest`; forged
envelopes fail verification against the sender's registered Ed25519 key.

---

## 5. Inner plaintext (canonical JSON, ≤ 4 KiB)

```json
{
  "v": 1,
  "type": "payment_envelope",
  "envelope_id": "env_…",
  "class": "reserved",
  "currency": "IBT",
  "amount_units": 12550000000,
  "sender": "ibt1…",
  "recipient": "ibt1…",
  "created_at": "2026-12-30T12:00:00.000Z",
  "expires_at": "2026-12-31T12:00:00.000Z",
  "reservation": {
    "reservation_id": "rsv_…",
    "reserve_tx_id": "tx_…"
  },
  "note": "optional, ≤ 140 chars, not payment data"
}
```

For `offline_cheque`, `reservation` is absent and replaced by:

```json
{
  "instruction": {
    "v": 1, "type": "transfer",
    "from": "ibt1…", "to": "ibt1…",
    "amount_units": 12550000000, "fee_units": 0,
    "nonce": 7,
    "created_at": "2026-12-30T12:00:00.000Z",
    "expires_at": "2026-12-31T12:00:00.000Z"
  },
  "instruction_signature": "<b64url>"
}
```

- Inner `envelope_id`, `class`, `sender`, `recipient`, `created_at`, `expires_at`
  must equal the outer header values; mismatch → INVALID.
- `amount_units` is a positive integer ≤ max supply; `currency` exactly `"IBT"`.
- `offline_cheque.instruction`: `from == sender`, `to == recipient`, amount and
  times match the inner fields; `instruction_signature` is the regular transfer
  signature `Ed25519(sender, "IBOT-TX-V1\n" || canonical_json(instruction))`
  (with the Phase 5 expiry extension included in the signed bytes).
- Reservation reference must exist on the ledger with matching sender, recipient,
  amount, `envelope_id` and expiry for a valid Class A redemption.

---

## 6. Opening and redemption protocol

### 6.1 Opening (offline, local checks)

1. Parse and strictly validate outer structure; verify `signature` with the
   sender's registered Ed25519 key (fetch/refresh key bundle if online; use
   trusted cached copy if offline, marking result provisional).
2. Check `recipient == my wallet_id` **before** attempting decryption; if not,
   stop with "This envelope is addressed to a different wallet" (RED) and do not
   decrypt.
3. Derive key (§4.2), decrypt and authenticate (§4.1). Decryption proves the file
   was encrypted to this wallet's key and header/ciphertext are unmodified.
4. Parse inner plaintext; cross-check every duplicated field against header.
   Validate reservation reference or instruction signature.
5. Query ledger (if online) for status by `envelope_id`/`reservation_id`/`tx_id`:
   - `active` / unclaimed → **PENDING REDEMPTION** (YELLOW until claim settles).
   - `claimed` → **PAYMENT ALREADY REDEEMED** (RED for any further attempt), show
     settled receipt reference.
   - `released`/expired → **EXPIRED** (RED for redemption).
   - absent/unknown reservation for Class A → **INVALID** (RED).
   - Class B while offline → **PENDING REDEMPTION — provisional offline payment**
     (YELLOW); if online → submit instruction and report settled/rejected.
6. If recipient has no connectivity, display pending and allow CLOSE (preserve
   file, reopen later). No credit occurs locally.

The reader screen shows: sender display name (from directory if verified, badge),
recipient, amount in IBT, transaction status, signature status (Valid/Invalid),
sender verification status and envelope class. It never shows a fabricated fiat
equivalent; any display of external value requires a clearly labelled live rate
source or user-entered reference, and is not part of settlement data.

### 6.2 SAVE RECEIPT / redeem

1. Recipient wallet signs a redemption request:
   `"IBOT-CLAIM-V1\n" || canonical_json({"v":1, "envelope_id", "class",
   "claim_tx_id_or_instruction_tx_id", "reservation_id" (A), "recipient"})`.
2. Submit to ledger:
   - **Class A:** `POST /v1/claims` (Phase 5): ledger verifies recipient signature,
     reservation active, recipient matches, not expired; atomically marks
     reservation `claimed`, moves escrow → recipient, appends ledger tx + entries +
     audit. Unique constraints on reservation and tx IDs make duplicate claims
     impossible even under concurrency.
   - **Class B:** submit the signed envelope transfer via the normal transfer path
     (extended with expiry validation). Ledger applies or rejects
     (`NONCE_MISMATCH`, `INSUFFICIENT_FUNDS`, `EXPIRED`, etc.).
3. On success: credit recipient's wallet, store a permanent receipt locally
   (envelope file/hash, ledger tx id, ledger hash, server `committed_at`, sender,
   amount, claim reference), and mark the envelope redeemed. Persist a receipt
   record keyed by `envelope_id`/`tx_id` so reopening the original file shows
   **PAYMENT ALREADY REDEEMED** even if the local ledger lookup is unavailable
   (ledger remains authoritative).
4. Idempotent retries return the original settled result (already redeemed), never
   a second credit.
5. If redemption fails validation/expiry/insufficient funds, show the exact error
   (RED) and do not credit.

### 6.3 CLOSE RECEIPT

Close the viewer without submitting a claim or transfer. Nothing is credited;
the envelope stays pending and can be reopened while valid. For Class B offline
this leaves the provisional risk unchanged.

### 6.4 Replay and cross-wallet attempts

- Copying the file to another wallet: recipient binding (outer/inner recipient +
  decryption key + Class A claim signature check) prevents credit to another wallet.
- Re-submitting to the ledger: reserved envelope is already consumed; instruction
  tx ID is already settled and idempotent; nonce is consumed. Result is
  "already redeemed" (RED), never a second credit.
- Tampering with amount/recipient/expiry: GCM tag and Ed25519 signature fail (RED).

---

## 7. Planned Phase 5 protocol additions

Envelope support requires these ledger extensions (not in Phase 1 code yet):

| Addition | Rules |
|---|---|
| Envelope registry / reservations table | `envelope_id UNIQUE`, sender, recipient, amount, expiry, status (`active/claimed/released/expired`), timestamps, `reserve_tx_id`, `claim_tx_id`; only committed through ledger transactions |
| `reserve` transaction | Signed by sender; moves amount from spendable balance to `sys:reserved` escrow; consumes nonce; `expires_at`; audited |
| `claim` transaction | Signed by recipient (or instruction submission for Class B); checks state/expiry/recipient; escrow → recipient; one-time state transition; audited |
| `release` transaction | Signed by sender (or permissionless after expiry, always paying sender); escrow → sender; only when `active` and expired; audited |
| Transfer expiry extension | Envelope-class instructions include `expires_at` in signed bytes; ledger rejects after expiry against server time |
| Cross-check invariants | `sum(all accounts incl. escrow) = 0`; escrow balance equals sum of active reservations; duplicate claim leaves state unchanged |

All new transaction types must be included in the ledger hash chain, double-entry
postings and `verify_ledger`.

---

## 8. Errors and verification colours

| Condition | UI status | Colour |
|---|---|---|
| Reserved claim settled, or Class B instruction settled | Settled | GREEN |
| Valid file, not yet settled (pending claim, offline Class B, expiry not reached) | Pending redemption | YELLOW |
| Counterparty unverified/suspended where policy requires verification | Pending verification | YELLOW/RED per policy |
| Bad outer structure / unknown format | Invalid | RED |
| Outer signature invalid / sender unknown | Invalid | RED |
| Recipient mismatch | Wrong wallet | RED |
| GCM failure / tampered header or ciphertext | Invalid | RED |
| Inner/outer mismatch | Invalid | RED |
| Expired | Expired | RED |
| Already claimed/redeemed | Already redeemed | RED |
| Ledger rejects (nonce, insufficient funds, frozen/revoked) | Rejected | RED |

---

## 9. Cryptographic and implementation requirements (Phase 4)

- Use a vetted library (`cryptography`/Android JCA+Conscrypt or Tink) for
  AES-256-GCM, X25519, HKDF-SHA256, Ed25519; never hand-roll primitives.
- CSPRNG for all random values; never reuse ephemeral keys or GCM nonces.
- Constant-time tag verification is handled by the library; do not leak partial
  decrypt results or padding-oracle-like behaviour. Always report generic
  "invalid envelope" for authentication failures.
- Zeroise sensitive plaintext/key buffers where the platform allows; do not log
  plaintext envelopes, keys, or decrypted amounts to crash/analytics logs.
- Enforce size limits before base64 decoding; base64url canonical decoding;
  strict JSON (no duplicate keys, no floats, depth limit).
- Deterministic test vectors (fixed keys, nonces, timestamps) must be published
  with the Phase 4 codec for cross-implementation testing. **No test vectors are
  claimed in this specification yet.**
- Independent crypto review is required before real-value use (Phase 10).

---

## 10. Explicit non-goals / limitations

- The file is copyable by design; confidentiality is only against non-recipients
  without the recipient key; authenticity is against anyone without the sender key.
- Sender/recipient/class/timestamps are visible in the clear (metadata leakage).
- No forward secrecy against compromise of the recipient's static X25519 key.
- Class B offline cheques can fail if the sender double-spends; this cannot be
  globally prevented without online settlement or trusted hardware.
- A screenshot cannot be redeemed regardless of its appearance; only the signed
  and encrypted file (or its exact payload) can.
