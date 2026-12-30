const PBKDF2_ITERATIONS = 100000;
const SESSION_COOKIE = "ibot_session";
const SESSION_TTL_MS = 12 * 60 * 60 * 1000;
const REMEMBER_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const MAX_LOGIN_FAILURES = 8;
const LOGIN_WINDOW_MS = 15 * 60 * 1000;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const encoder = new TextEncoder();

export default {
  async fetch(request, env) {
    const reqUrl = new URL(request.url);
    try {
      if (reqUrl.pathname.startsWith("/api/")) {
        const apiResponse = await handleApi(request, env, reqUrl);
        return withSecurity(apiResponse, reqUrl);
      }
      let upstream = await env.ASSETS.fetch(request);
      if (upstream.status === 404 && acceptsHtml(request)) {
        const fallbackRequest = new Request(new URL("/", reqUrl).toString(), {
          method: "GET",
          headers: { Accept: "text/html" },
        });
        upstream = await env.ASSETS.fetch(fallbackRequest);
        upstream = new Response(upstream.body, { status: 200, headers: upstream.headers });
      }
      const response = new Response(upstream.body, upstream);
      const contentType = response.headers.get("Content-Type") || "";
      if (contentType.includes("text/html")) {
        response.headers.set("Cache-Control", "no-store");
      }
      return withSecurity(response, reqUrl);
    } catch (error) {
      console.error("Unhandled request error", error);
      if (reqUrl.pathname.startsWith("/api/")) {
        return withSecurity(
          apiError(500, "SERVER_ERROR", "Something went wrong. Please try again."),
          reqUrl
        );
      }
      return withSecurity(
        new Response("Internal Server Error", {
          status: 500,
          headers: { "Content-Type": "text/plain; charset=utf-8" },
        }),
        reqUrl
      );
    }
  },
};

function acceptsHtml(request) {
  return (request.headers.get("Accept") || "").includes("text/html");
}

function setCommonHeaders(headers, url) {
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("X-Frame-Options", "DENY");
  headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
  headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
  headers.set(
    "Content-Security-Policy",
    "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
      "font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; " +
      "frame-ancestors 'none'; form-action 'self'"
  );
  if (url.protocol === "https:") {
    headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
  }
}

function withSecurity(response, url) {
  const out = new Response(response.body, response);
  setCommonHeaders(out.headers, url);
  return out;
}

function json(data, status = 200, extraHeaders = {}) {
  const headers = new Headers(extraHeaders);
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Cache-Control", "no-store");
  return new Response(JSON.stringify(data), { status, headers });
}

function apiError(status, code, message, extraHeaders = {}) {
  return json({ error: { code, message } }, status, extraHeaders);
}

function b64url(bytes) {
  let raw = "";
  for (let i = 0; i < bytes.length; i++) raw += String.fromCharCode(bytes[i]);
  return btoa(raw).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function fromB64url(value) {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - (normalized.length % 4)) % 4);
  const raw = atob(padded);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

function randomToken(byteLength = 32) {
  return b64url(crypto.getRandomValues(new Uint8Array(byteLength)));
}

function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

async function sha256Hex(value) {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

async function derivePbkdf2(password, salt, iterations, bits) {
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  return new Uint8Array(
    await crypto.subtle.deriveBits(
      { name: "PBKDF2", salt, iterations, hash: "SHA-256" },
      key,
      bits
    )
  );
}

async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const derived = await derivePbkdf2(password, salt, PBKDF2_ITERATIONS, 256);
  return `pbkdf2_sha256$${PBKDF2_ITERATIONS}$${b64url(salt)}$${b64url(derived)}`;
}

async function verifyPassword(password, stored) {
  const parts = String(stored || "").split("$");
  if (parts.length !== 4 || parts[0] !== "pbkdf2_sha256") return false;
  const iterations = Number(parts[1]);
  if (!Number.isInteger(iterations) || iterations < 10000 || iterations > 1000000) {
    return false;
  }
  let salt;
  let expected;
  try {
    salt = fromB64url(parts[2]);
    expected = fromB64url(parts[3]);
  } catch {
    return false;
  }
  if (expected.length !== 32) return false;
  const actual = await derivePbkdf2(password, salt, iterations, 256);
  return timingSafeEqual(actual, expected);
}

function normalizeEmail(value) {
  return typeof value === "string" ? value.trim().toLowerCase() : "";
}

function validateName(value) {
  if (typeof value !== "string") return "Enter your name.";
  const name = value.trim().replace(/\s+/g, " ");
  if (name.length < 2) return "Name must be at least 2 characters.";
  if (name.length > 80) return "Name must be 80 characters or fewer.";
  return null;
}

function validateEmail(email) {
  if (!email) return "Enter your email address.";
  if (email.length > 254 || !EMAIL_RE.test(email)) return "Enter a valid email address.";
  return null;
}

function validatePassword(password) {
  if (typeof password !== "string" || password.length === 0) return "Enter a password.";
  if (password.length < 8) return "Password must be at least 8 characters.";
  if (password.length > 128) return "Password must be 128 characters or fewer.";
  if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
    return "Password must include at least one letter and one number.";
  }
  return null;
}

async function readJson(request) {
  try {
    const body = await request.json();
    if (!body || typeof body !== "object" || Array.isArray(body)) return null;
    return body;
  } catch {
    return null;
  }
}

function requireJsonRequest(request, url) {
  const origin = request.headers.get("Origin");
  if (origin && origin !== url.origin) {
    return apiError(403, "FORBIDDEN", "Cross-origin request blocked.");
  }
  const contentType = (request.headers.get("Content-Type") || "").toLowerCase();
  if (!contentType.startsWith("application/json")) {
    return apiError(415, "UNSUPPORTED_MEDIA_TYPE", "Send JSON with Content-Type: application/json.");
  }
  return null;
}

function getCookie(request, name) {
  const header = request.headers.get("Cookie") || "";
  for (const part of header.split(";")) {
    const index = part.indexOf("=");
    if (index < 0) continue;
    if (part.slice(0, index).trim() === name) {
      try {
        return decodeURIComponent(part.slice(index + 1).trim());
      } catch {
        return null;
      }
    }
  }
  return null;
}

function sessionCookie(token, ttlMs) {
  return `${SESSION_COOKIE}=${token}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=${Math.floor(
    ttlMs / 1000
  )}`;
}

function clearSessionCookie() {
  return `${SESSION_COOKIE}=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0`;
}

function publicUser(row) {
  return {
    id: row.public_id,
    name: row.name,
    email: row.email,
    created_at: row.created_at,
    password_changed_at: row.password_changed_at,
  };
}

async function createSession(env, userId, ttlMs) {
  const token = randomToken(32);
  const tokenHash = await sha256Hex(token);
  const now = Date.now();
  await env.DB.prepare(
    "INSERT INTO sessions (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)"
  )
    .bind(tokenHash, userId, new Date(now).toISOString(), new Date(now + ttlMs).toISOString())
    .run();
  return token;
}

async function authenticatedUser(request, env) {
  const token = getCookie(request, SESSION_COOKIE);
  if (!token) return null;
  const tokenHash = await sha256Hex(token);
  const row = await env.DB.prepare(
    "SELECT u.id, u.public_id, u.name, u.email, u.created_at, u.password_changed_at, " +
      "u.password_hash, s.expires_at " +
      "FROM sessions s JOIN users u ON u.id = s.user_id " +
      "WHERE s.token_hash = ? AND s.expires_at > ?"
  )
    .bind(tokenHash, new Date().toISOString())
    .first();
  if (!row) return null;
  return { ...row, session_token_hash: tokenHash };
}

async function handleApi(request, env, url) {
  const method = request.method;
  const path = url.pathname;

  if (method === "GET" && path === "/api/health") {
    return json({ status: "ok", service: "ibot-web", time: new Date().toISOString() });
  }

  if (path === "/api/auth/signup") {
    if (method !== "POST") return apiError(405, "METHOD_NOT_ALLOWED", "Use POST.");
    return signup(request, env, url);
  }

  if (path === "/api/auth/login") {
    if (method !== "POST") return apiError(405, "METHOD_NOT_ALLOWED", "Use POST.");
    return login(request, env, url);
  }

  if (path === "/api/auth/logout") {
    if (method !== "POST") return apiError(405, "METHOD_NOT_ALLOWED", "Use POST.");
    return logout(request, env, url);
  }

  if (path === "/api/auth/me") {
    if (method !== "GET") return apiError(405, "METHOD_NOT_ALLOWED", "Use GET.");
    return me(request, env);
  }

  if (path === "/api/auth/change-password") {
    if (method !== "POST") return apiError(405, "METHOD_NOT_ALLOWED", "Use POST.");
    return changePassword(request, env, url);
  }

  return apiError(404, "NOT_FOUND", "Unknown API endpoint.");
}

async function signup(request, env, url) {
  const originError = requireJsonRequest(request, url);
  if (originError) return originError;
  const body = await readJson(request);
  if (!body) return apiError(400, "INVALID_JSON", "Request body must be a JSON object.");

  const nameError = validateName(body.name);
  if (nameError) return apiError(422, "INVALID_NAME", nameError);
  const email = normalizeEmail(body.email);
  const emailError = validateEmail(email);
  if (emailError) return apiError(422, "INVALID_EMAIL", emailError);
  const passwordError = validatePassword(body.password);
  if (passwordError) return apiError(422, "WEAK_PASSWORD", passwordError);

  const existing = await env.DB.prepare("SELECT id FROM users WHERE email = ?")
    .bind(email)
    .first();
  if (existing) {
    return apiError(409, "EMAIL_IN_USE", "An account with this email already exists.");
  }

  const name = body.name.trim().replace(/\s+/g, " ");
  const passwordHash = await hashPassword(body.password);
  const now = new Date().toISOString();
  const publicId = "usr_" + randomToken(12);

  try {
    await env.DB.prepare(
      "INSERT INTO users (public_id, name, email, password_hash, created_at, password_changed_at) " +
        "VALUES (?, ?, ?, ?, ?, ?)"
    )
      .bind(publicId, name, email, passwordHash, now, now)
      .run();
  } catch (error) {
    if (String(error && error.message).includes("UNIQUE")) {
      return apiError(409, "EMAIL_IN_USE", "An account with this email already exists.");
    }
    throw error;
  }

  const user = await env.DB.prepare("SELECT * FROM users WHERE email = ?").bind(email).first();
  const token = await createSession(env, user.id, SESSION_TTL_MS);
  return json(
    { user: publicUser(user) },
    201,
    { "Set-Cookie": sessionCookie(token, SESSION_TTL_MS) }
  );
}

async function throttleState(env, email) {
  const row = await env.DB.prepare(
    "SELECT failures, first_attempt_at, locked_until FROM login_throttle WHERE email = ?"
  )
    .bind(email)
    .first();
  if (!row) return { locked: false, lockedUntil: 0 };
  const now = Date.now();
  if (row.locked_until > now) return { locked: true, lockedUntil: row.locked_until };
  if (now - row.first_attempt_at > LOGIN_WINDOW_MS) {
    await env.DB.prepare("DELETE FROM login_throttle WHERE email = ?").bind(email).run();
    return { locked: false, lockedUntil: 0 };
  }
  return { locked: false, lockedUntil: 0 };
}

async function recordLoginFailure(env, email) {
  const now = Date.now();
  const row = await env.DB.prepare(
    "SELECT failures, first_attempt_at FROM login_throttle WHERE email = ?"
  )
    .bind(email)
    .first();
  let failures = 1;
  let firstAt = now;
  if (row && now - row.first_attempt_at <= LOGIN_WINDOW_MS) {
    failures = row.failures + 1;
    firstAt = row.first_attempt_at;
  }
  const lockedUntil = failures >= MAX_LOGIN_FAILURES ? now + LOGIN_WINDOW_MS : 0;
  await env.DB.prepare(
    "INSERT INTO login_throttle (email, failures, first_attempt_at, locked_until) " +
      "VALUES (?, ?, ?, ?) " +
      "ON CONFLICT(email) DO UPDATE SET failures = excluded.failures, " +
      "first_attempt_at = excluded.first_attempt_at, locked_until = excluded.locked_until"
  )
    .bind(email, failures, firstAt, lockedUntil)
    .run();
  return { failures, lockedUntil };
}

function throttleMessage(lockedUntil) {
  const seconds = Math.max(1, Math.ceil((lockedUntil - Date.now()) / 1000));
  const minutes = Math.ceil(seconds / 60);
  return `Too many sign-in attempts. Try again in ${minutes} minute${minutes === 1 ? "" : "s"}.`;
}

async function login(request, env, url) {
  const originError = requireJsonRequest(request, url);
  if (originError) return originError;
  const body = await readJson(request);
  if (!body) return apiError(400, "INVALID_JSON", "Request body must be a JSON object.");

  const email = normalizeEmail(body.email);
  if (!email || typeof body.password !== "string" || body.password.length === 0) {
    return apiError(422, "MISSING_CREDENTIALS", "Enter your email and password.");
  }

  const throttle = await throttleState(env, email);
  if (throttle.locked) {
    return apiError(429, "TOO_MANY_ATTEMPTS", throttleMessage(throttle.lockedUntil), {
      "Retry-After": String(Math.max(1, Math.ceil((throttle.lockedUntil - Date.now()) / 1000))),
    });
  }

  const user = await env.DB.prepare("SELECT * FROM users WHERE email = ?").bind(email).first();
  let valid = false;
  if (user) {
    valid = await verifyPassword(body.password, user.password_hash);
  } else {
    await hashPassword(body.password);
  }

  if (!user || !valid) {
    const after = await recordLoginFailure(env, email);
    if (after.lockedUntil > Date.now()) {
      return apiError(429, "TOO_MANY_ATTEMPTS", throttleMessage(after.lockedUntil), {
        "Retry-After": String(Math.max(1, Math.ceil((after.lockedUntil - Date.now()) / 1000))),
      });
    }
    return apiError(401, "INVALID_CREDENTIALS", "Incorrect email or password.");
  }

  await env.DB.prepare("DELETE FROM login_throttle WHERE email = ?").bind(email).run();
  await env.DB.prepare("DELETE FROM sessions WHERE expires_at <= ?")
    .bind(new Date().toISOString())
    .run();

  const ttl = body.remember === true ? REMEMBER_TTL_MS : SESSION_TTL_MS;
  const token = await createSession(env, user.id, ttl);
  return json({ user: publicUser(user) }, 200, {
    "Set-Cookie": sessionCookie(token, ttl),
  });
}

async function logout(request, env, url) {
  const originError = requireJsonRequest(request, url);
  if (originError) return originError;
  const token = getCookie(request, SESSION_COOKIE);
  if (token) {
    const tokenHash = await sha256Hex(token);
    await env.DB.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(tokenHash).run();
  }
  return json({ ok: true }, 200, { "Set-Cookie": clearSessionCookie() });
}

async function me(request, env) {
  const user = await authenticatedUser(request, env);
  if (!user) {
    return apiError(401, "UNAUTHENTICATED", "You are not signed in.");
  }
  return json({ user: publicUser(user) });
}

async function changePassword(request, env, url) {
  const originError = requireJsonRequest(request, url);
  if (originError) return originError;
  const user = await authenticatedUser(request, env);
  if (!user) {
    return apiError(401, "UNAUTHENTICATED", "Sign in again to change your password.");
  }
  const body = await readJson(request);
  if (!body) return apiError(400, "INVALID_JSON", "Request body must be a JSON object.");

  if (typeof body.current_password !== "string" || body.current_password.length === 0) {
    return apiError(422, "MISSING_PASSWORD", "Enter your current password.");
  }
  const newError = validatePassword(body.new_password);
  if (newError) return apiError(422, "WEAK_PASSWORD", newError);
  if (body.current_password === body.new_password) {
    return apiError(422, "SAME_PASSWORD", "Choose a new password that is different from the current one.");
  }

  const ok = await verifyPassword(body.current_password, user.password_hash);
  if (!ok) {
    return apiError(401, "INVALID_PASSWORD", "Current password is incorrect.");
  }

  const newHash = await hashPassword(body.new_password);
  const changedAt = new Date().toISOString();
  await env.DB.prepare(
    "UPDATE users SET password_hash = ?, password_changed_at = ? WHERE id = ?"
  )
    .bind(newHash, changedAt, user.id)
    .run();
  await env.DB.prepare("DELETE FROM sessions WHERE user_id = ? AND token_hash != ?")
    .bind(user.id, user.session_token_hash)
    .run();

  return json({
    ok: true,
    user: {
      id: user.public_id,
      name: user.name,
      email: user.email,
      created_at: user.created_at,
      password_changed_at: changedAt,
    },
  });
}
