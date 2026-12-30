# Cloudflare website and accounts

The IBOT website is deployed on Cloudflare Workers with static assets and a D1
database for user accounts. It gives IBOT a public home and a working
email/password signup and sign-in flow while the Android wallet remains a
separate, self-custodial application.

- **Live URL:** <https://ibot-web.endurancem63.workers.dev>
- **Worker:** `ibot-web` (module syntax, assets binding `ASSETS`, D1 binding `DB`)
- **D1 database:** `ibot-accounts` (`cd5fcadd-62fc-4eed-a15e-6bc28167550d`, region WEUR)
- **Source:** [`cloudflare/`](../cloudflare/)

## Scope (Phase 3 website)

Implemented:

- Landing page describing IBOT, its Phase 3 safeguards/limits, the roadmap and the Android APK download.
- Signup with full name, email and password validation.
- Sign-in with email and password, optional 30-day session.
- Session cookie authentication (`HttpOnly`, `Secure`, `SameSite=Lax`).
- Account dashboard showing profile details and guarded password change.
- Password storage as salted PBKDF2-SHA256 hashes (100,000 iterations) in D1.
- Login throttling: 8 failed attempts for the same email triggers a 15-minute lockout.
- Changing the password revokes every other session for that account.
- Security headers on every response, including a strict Content-Security-Policy and HSTS.

Not implemented yet (deliberately honest):

- Website accounts are **not linked** to the Android wallet, wallet keys or IBT balances.
- No email verification and no password reset by email. A forgotten password cannot be recovered.
- No MFA/passkeys, no account deletion UI, no admin portal.
- The website is not a bank and IBT remains simulated money with no monetary value.

## Password and session handling

Passwords never leave the request body in usable form after hashing:

1. Password rules: 8–128 characters, at least one letter and one number.
2. A random 16-byte salt is generated per password.
3. `PBKDF2-HMAC-SHA256` derives 256 bits using 100,000 iterations (the Cloudflare
   Workers WebCrypto iteration limit).
4. Stored format: `pbkdf2_sha256$100000$<base64url salt>$<base64url hash>`.
5. Verification re-derives the hash and compares it with a constant-time loop.

Sessions use a random 32-byte token. Only its SHA-256 hash is stored in the
`sessions` table; the raw token exists only in the browser cookie. Logout deletes
the session row and clears the cookie. Expired sessions are rejected on lookup
and purged on successful login.

## API surface

All routes are same-origin under `/api/`. JSON errors use the project shape
`{"error":{"code","message"}}`.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/health` | Worker health probe |
| `POST` | `/api/auth/signup` | Create account and start a session |
| `POST` | `/api/auth/login` | Verify password and start a session |
| `POST` | `/api/auth/logout` | Revoke current session and clear cookie |
| `GET` | `/api/auth/me` | Return the signed-in user |
| `POST` | `/api/auth/change-password` | Verify current password, save new hash, revoke other sessions |

Unsafe methods require `Content-Type: application/json`; a mismatched `Origin`
header is rejected with `403`. Public pages are served from the `public/`
directory through the `ASSETS` binding, with SPA fallback for `/login`, `/signup`
and `/account`.

## D1 schema

```sql
users(id, public_id, name, email UNIQUE, password_hash, created_at, password_changed_at)
sessions(token_hash PRIMARY KEY, user_id -> users.id, created_at, expires_at)
login_throttle(email PRIMARY KEY, failures, first_attempt_at, locked_until)
```

`password_hash` is excluded from every API response. `email` is stored lowercase
after trimming. The full DDL lives in [`cloudflare/schema.sql`](../cloudflare/schema.sql).

## Development and deployment

Requires Node.js and Wrangler authenticated to the target Cloudflare account
(`npx wrangler login`).

```bash
cd cloudflare

# One-time: create the database and apply the schema
npx wrangler d1 create ibot-accounts
npx wrangler d1 execute ibot-accounts --remote --file=./schema.sql

# Local preview
npx wrangler dev

# Deploy the Worker and static assets
npx wrangler deploy
```

The D1 `database_id` is committed in `wrangler.toml`; Wrangler credentials and
`.wrangler/` state are git-ignored. To deploy to a different account, create a
new D1 database and replace the id.

## Verification performed

- Public pages (`/`, `/login`, `/signup`, `/account`), `/app.js`, `/styles.css`
  and `/favicon.svg` return successful responses; unknown paths fall back to the
  app shell.
- Signup creates a D1 row with a `pbkdf2_sha256$100000$...` hash and sets an
  `HttpOnly; Secure; SameSite=Lax` cookie.
- Duplicate email returns `409 EMAIL_IN_USE`; weak passwords return `422`.
- Wrong password returns `401`; eight failures return `429` with a lockout.
- Password change rejects a wrong current password, updates the hash, keeps the
  current session, revokes other sessions, and invalidates the old password.
- Logout revokes the session; `/api/auth/me` then returns `401`.
- Cross-origin POST is rejected (`403`); non-JSON POST is rejected (`415`).
- Security headers (CSP, HSTS, `X-Content-Type-Options`, `X-Frame-Options`,
  `Referrer-Policy`, `Permissions-Policy`) are present on responses.
