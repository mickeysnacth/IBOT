# Phase 3 — Android Keystore identity protection and per-transaction authorization

Phase 3 hardens the native Android wallet (`com.ibot.wallet`) on top of the Phase 2
wallet. It turns the 6-digit PIN from a UI-only gate into a cryptographic vault
factor and adds fresh per-transaction authorization backed by an Android Keystore
key where the device supports it.

> **Simulation notice.** IBT remains simulated development money with no
> monetary value. Phase 3 does not add real payments, recovery, `.IBT` envelopes
> or identity verification.

## What changed from Phase 2

| Area | Phase 2 | Phase 3 |
|---|---|---|
| Vault at rest | Seed JSON encrypted by Android Keystore AES-256-GCM; PIN verified separately with PBKDF2 hash | Keystore ciphertext is wrapped in a **PIN-bound AES-256-GCM envelope**; PIN is required to unwrap, not just to pass a UI check |
| PIN KDF | PBKDF2-HMAC-SHA256, 120,000 iterations, hash only | PBKDF2-HMAC-SHA256, 210,000 iterations, 512-bit output split into a 256-bit encryption key and a 256-bit verifier |
| Login | Verify PIN hash, then decrypt vault | Unwrap PIN envelope (verifier + AEAD), then decrypt Keystore blob; legacy vaults migrate on first unlock |
| Change PIN | Replace stored PIN hash | Re-authenticate with current PIN, decrypt, generate a new salt/envelope for the new PIN, keep Keystore blob |
| Sending | Build and sign transfer immediately after review dialog | Build unsigned draft, require fresh per-transaction authorization, then sign Ed25519 and submit |
| Per-transaction auth | None | Android 11+ with enrolled strong biometric: Android Keystore EC P-256 key with 0-second auth validity, used through `BiometricPrompt` `CryptoObject`. Otherwise explicit wallet PIN confirmation |
| Key lifecycle | Delete single Keystore alias on reset | Delete master key and authorization key on reset; recreate invalidated biometric key; pin-bound vault versioning/migration |

## Vault format (v2)

```
PREF_VAULT_BLOB    = AES-256-GCM(AndroidKeystore key ibot_vault_master_v1, WalletSession JSON)
PREF_PIN_WRAP      = v2$210000$<salt>$<verifier>$<iv>$<ciphertext>
PREF_VAULT_VERSION = 2
```

- `salt`: 16 random bytes, base64url without padding.
- `verifier`: last 32 bytes of PBKDF2 output, stored for constant-time PIN checks.
- `ciphertext`: AES-256-GCM of the Keystore blob with AAD `IBOT-VAULT-PIN-V2`
  (includes the 128-bit GCM tag). `iv` is 12 random bytes per wrap.
- The first 32 bytes of the PBKDF2 output are the AES key and are never stored.
- The PIN is validated as exactly 6 digits before key derivation. Failed PINs
  increment the persistent counter; 5 failures trigger 30 s lockout, doubling up
  to 300 s. Lockout is checked before any KDF/AEAD operation.
- A wrong PIN fails the constant-time verifier and also would fail GCM
  authentication. A tampered salt, verifier, IV or ciphertext is rejected.
- The outer envelope is only a PIN-bound wrapper: a root attacker who can use
  the Android Keystore key on-device still needs the PIN to unwrap the seed.
- On successful unlock of a Phase 2 vault, the app writes a v2 envelope using
  the same Keystore inner blob and removes the legacy PIN hash fields.

Implementation: [`android/app/src/main/java/com/ibot/wallet/core/VaultCrypto.java`](../android/app/src/main/java/com/ibot/wallet/core/VaultCrypto.java)
and [`Vault.java`](../android/app/src/main/java/com/ibot/wallet/data/Vault.java).

## Per-transaction authorization

Every wallet-signed transfer now follows this flow:

1. User reviews recipient, amount, fee and network in the Send screen.
2. The app fetches fresh balance/nonce and builds an unsigned
   `IbotProtocol.TransferDraft` (canonical JSON + deterministic `tx_id`).
3. Before any Ed25519 signing, `PerTxAuth` requires user authorization for that
   exact draft:
   - **Biometric Keystore path** (Android 11+ / API 30+, secure lock screen,
     strong biometric enrolled): generate/reuse non-exportable EC P-256 key
     alias `ibot_tx_auth_v1` with `setUserAuthenticationRequired(true)`,
     `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` and
     `setInvalidatedByBiometricEnrollment(true)`. The app signs
     `IBOT-TX-AUTH-V1\n<tx_id>\n<canonical tx>` via `BiometricPrompt` with a
     `CryptoObject`, verifies the P-256 signature locally, and only then signs
     the transaction with Ed25519.
   - **Fallback PIN path**: if the device has no strong biometric, is below
     Android 11, the prompt cannot start, or the biometric sensor reports a
     permanent/unavailable error, the app asks for the 6-digit wallet PIN for
     this exact draft. The PIN verifier and lockout still apply.
4. Cancelling or failing authorization aborts the transfer with no submission.
   After authorization, signing/submission proceeds and the ledger's settled
   record is the only receipt.

Important boundary: the ledger protocol does not require the EC authorization
signature. It is a local, Keystore-enforced gate so a normal app path cannot sign
without fresh user authorization. A compromised app process that already holds
the unlocked seed in memory is addressed only partially (see limitations).

Implementation: [`TxAuthorizer.java`](../android/app/src/main/java/com/ibot/wallet/data/TxAuthorizer.java),
[`PerTxAuth.java`](../android/app/src/main/java/com/ibot/wallet/ui/PerTxAuth.java)
and the Send flow in [`SendScreen.java`](../android/app/src/main/java/com/ibot/wallet/ui/SendScreen.java).

## Key lifecycle

- **Create wallet**: generate Ed25519 seed on device → encrypt session JSON with
  the Keystore AES key → wrap in PIN envelope → store only ciphertext/envelope;
  no plaintext seed, PIN or derived key is persisted.
- **Unlock**: verify lockout → derive keys from PIN/salt → verify PIN → unwrap
  outer AEAD → decrypt Keystore ciphertext → rebuild `WalletSession` and verify
  the address still matches the seed.
- **Lock**: zero the in-memory seed array and drop the session after 45 s in the
  background or manual lock.
- **Change PIN**: re-verify current PIN via `Vault.changePin`, then re-wrap the
  existing Keystore blob under a new random-salt envelope; old PIN fails on both
  verifier and AEAD.
- **Biometric enrollment change**: the per-transaction key is invalidated by
  Android Keystore; the app deletes/regenerates the authorization alias on the
  next attempt and requires fresh authentication.
- **Reset wallet**: wipe prefs, local SQLite, the master Keystore alias and the
  authorization key alias.
- **Legacy migration**: Phase 2 vaults unlock with the old PBKDF2 hash and are
  upgraded in place to v2 on first successful login.

## Verification

Automated:

```bash
# Pure-JVM tests of the PIN-bound envelope (round-trip, wrong PIN, tamper, parsing)
JAVA_HOME=/usr/lib/jvm/java-17-openjdk python3 android/tools/verify_phase3.py

# Protocol/crypto parity and ledger settlement remain unchanged
JAVA_HOME=/usr/lib/jvm/java-17-openjdk python3 android/tools/verify_parity.py
```

`verify_phase3.py` runs 21 checks: correct/incorrect PINs, encryption/decryption,
fresh salt/IV per envelope, empty and Unicode data, ciphertext/verifier/salt/IV
tampering, version/iteration/base64 rejection.

Manual QA checklist (device/emulator; not executable in this offline build
environment):

- [ ] Fresh install: create wallet with new PIN; confirm SharedPreferences holds
      `pin_wrap` starting `v2$210000$` and `vault_version=2`, and no plaintext
      seed or PIN.
- [ ] Login with correct PIN works; wrong PIN decrements attempts; 5 wrong PINs
      locks for 30 s; restarting the app preserves lockout.
- [ ] Upgrade from a Phase 2 v0.2.1 vault: old PIN unlocks and migrates to v2;
      second launch still unlocks; wrong old PIN fails.
- [ ] Change PIN: old PIN stops working, new PIN unlocks; vault still decrypts
      the same wallet address.
- [ ] Send with biometric device: review → Sign & send shows BiometricPrompt;
      cancel sends nothing; success settles on ledger.
- [ ] Send without biometrics/no lock screen: explicit PIN dialog authorizes;
      wrong PIN sends nothing and counts toward lockout.
- [ ] Enroll/remove a fingerprint after using biometric auth: next send
      triggers key invalidation recovery or PIN fallback.
- [ ] Reset wallet from Forgot PIN: both Keystore aliases and local data are
      removed; Welcome screen appears.

## Honest Phase 3 limitations

- **6-digit PIN entropy is low.** PBKDF2 210,000 iterations raises the cost of
  offline guessing, and the PIN is layered with a non-exportable Keystore key,
  but this is not multi-factor hardware-grade protection. A compromised unlocked
  device with Keystore access could brute-force 1,000,000 PINs.
- **Ed25519 seed is still a software key** generated from BouncyCastle; Android
  Keystore is not universally used for Ed25519 on supported API levels. While the
  wallet is unlocked the seed is in app memory, and a compromised app process
  could use it directly without the Keystore authorization key.
- **Biometric Keystore auth requires Android 11+ and a secure lock screen with
  enrolled strong biometric.** On older/no-hardware devices, the fallback is
  app-PIN confirmation, not a Keystore auth-bound signature.
- **Device credential (PIN/pattern) is not combined with the Keystore CryptoObject
  path** because platform support varies; the explicit app-PIN fallback covers
  those devices instead.
- **No server-side proof of per-transaction auth.** The ledger still accepts any
  valid Ed25519 transfer signature; the Keystore authorization signature is local
  only. Binding it into a new ledger protocol would need a device-auth key
  registration and protocol change in a later phase.
- **No seed export or recovery** still exists; losing the device or forgetting
  the PIN loses the simulated wallet.
