# FuzzStar Frontend Integration Guide

> Pure backend API contract reference for the React frontend (SFW, human-created only, zero payments/ticketing, no DMs).

## 1. Local Startup & Seed Data
- OpenAPI JSON: `GET /v3/api-docs`
- Swagger UI: `GET /swagger-ui.html`
- Bootstrap capabilities & public dynamic configs: `GET /api/v1/bootstrap`
- Optional dev seed user (never enabled in prod/CI):
  - Activate Spring profile `dev` and set `fuzzstar.seed.enabled=true`
  - Demo account: `demo_fox` / `DevSeed#2026`

## 2. Authentication, Cross-TLD CORS & Persistent Sessions
- Allowed CORS origins are controlled dynamically via `auth.cors.allowed_origins` (credentials enabled, no wildcards).
- Refresh token cookie (`fs_refresh_token`) is `HttpOnly`, AES-256-GCM encrypted, and persisted in PostgreSQL + Redis so backend/Redis restarts never log users out.
- Key Auth endpoints:
  - `POST /api/v1/auth/otp/send`
  - `POST /api/v1/auth/register`
  - `POST /api/v1/auth/login` (may return `mfaRequired: true` + `mfaChallengeToken`)
  - `POST /api/v1/auth/login/mfa` (TOTP or 25-char emergency recovery code)
  - `POST /api/v1/auth/passkeys/login/**` (WebAuthn/FIDO2)
  - `POST /api/v1/auth/qr/create` (returns `qrPayload`, PC-only `pollSecret`, optional `confirmCode`)
  - `GET /api/v1/auth/qr/{qrId}/status` (2s short polling; send `X-QR-Poll-Secret` header or `?pollSecret=`)
  - `GET /api/v1/auth/qr/{qrId}/events` (SSE stream for QR status changes; `X-QR-Poll-Secret` or `?pollSecret=`)
  - `POST /api/v1/auth/qr/{qrId}/scan`, `POST /api/v1/auth/qr/{qrId}/confirm`, `POST /api/v1/auth/qr/{qrId}/cancel` (mobile, requires Bearer/DPoP auth)
  - `POST /api/v1/auth/qr/{qrId}/exchange` (PC atomically exchanges confirmed QR session for token pair; supports DPoP)
  - `POST /api/v1/auth/refresh`
  - `POST /api/v1/auth/step-up` (sudo mode for sensitive operations)
  - `GET /api/v1/auth/sessions/details` & `DELETE /api/v1/auth/sessions/others?keepFamilyId=...`

## 3. Real-Time Notifications (SSE)
- `GET /api/v1/notifications/stream` (`text/event-stream`, requires `Authorization: Bearer <accessToken>`)
- Emits event name `notification` with JSON payload.

## 4. Major API Prefixes
| Module | Prefix |
| --- | --- |
| Identity, Export & Deletion | `/api/v1/users/**`, `/api/v1/account/deletion/**` |
| Memorial Accounts (V29) | `/api/v1/memorials/{username}` (public), `/api/v1/memorials/requests`, `/api/v1/admin/memorials/requests/**` |
| Fursonas, Fursuits & Gallery | `/api/v1/fursonas/**`, `/api/v1/fursuits/**`, `/api/v1/artworks/**`, `/api/v1/albums/**` |
| Conventions & Schedules | `/api/v1/conventions/**` |
| Security & Compliance (V14) | `/api/v1/compliance/**`, `/api/v1/admin/approvals/**`, `/robots.txt` |
| Community Engagement (V15) | `/api/v1/engagement/culture/**`, `/api/v1/engagement/curation/**`, `/api/v1/engagement/interactions/**` |
| Ecosystem & i18n (V16) | `/api/v1/ecosystem/culture/**`, `/api/v1/ecosystem/clubs/**`, `/api/v1/ecosystem/provenance/**`, `/api/v1/ecosystem/i18n/**` |

## 5. Error Codes to Handle Globally
- `STEP_UP_REQUIRED` (`403`): prompt user to call `/api/v1/auth/step-up` and retry.
- `READ_ONLY_MODE` (`503`): show maintenance banner; keep read views active.
- `RECONSENT_REQUIRED` (`403`): redirect to `/api/v1/compliance/legal/pending`.
- `AGE_RESTRICTED` (`403`): display minor protection / curfew notice.
- `ACCOUNT_MEMORIALIZED` (`403`): account has been memorialized; disable login/DM interactions and show memorial profile banner.


## DPoP (RFC 9449) React Frontend Integration Guide

The backend supports **sender-constrained JWTs (DPoP)** controlled dynamically via `auth.dpop.mode` in `/api/v1/configs/public`:

- `DISABLED`: Standard `Authorization: Bearer <jwt>` only.
- `OPTIONAL` *(default)*: Clients that send a `DPoP` header receive a sender-constrained Access JWT (`cnf.jkt`) and bound Refresh Session persisted in PostgreSQL + Redis (survives backend restarts). Legacy clients without `DPoP` continue working.
- `REQUIRED`: All login/refresh and API requests must use DPoP.

### 1. Generate & Persist a Non-Extractable ES256 Key Pair (WebCrypto + IndexedDB)

```ts
// src/auth/dpop.ts
const DB_NAME = "fuzzstar-dpop";
const STORE = "keys";
const KEY_ID = "primary";

export async function getOrCreateDpopKeyPair(): Promise<{ privateKey: CryptoKey; publicJwk: JsonWebKey }> {
  const existing = await idbGet(KEY_ID);
  if (existing) return existing;

  // extractable = false ensures JS itself cannot export the private key bytes
  const pair = await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign", "verify"]
  );
  const publicJwk = await crypto.subtle.exportKey("jwk", pair.publicKey);
  const record = { privateKey: pair.privateKey, publicJwk: { kty: publicJwk.kty, crv: publicJwk.crv, x: publicJwk.x, y: publicJwk.y } };
  await idbPut(KEY_ID, record);
  return record;
}
```

### 2. Sign a Per-Request `DPoP` Proof Header

```ts
function b64url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export async function createDpopProof(method: string, fullUrl: string, accessToken?: string): Promise<string> {
  const { privateKey, publicJwk } = await getOrCreateDpopKeyPair();
  const url = new URL(fullUrl);
  const header = { typ: "dpop+jwt", alg: "ES256", jwk: publicJwk };
  const payload: Record<string, unknown> = {
    jti: crypto.randomUUID(),
    htm: method.toUpperCase(),
    htu: `${url.origin}${url.pathname}`, // no query/fragment
    iat: Math.floor(Date.now() / 1000),
  };
  if (accessToken) {
    const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(accessToken));
    payload.ath = b64url(new Uint8Array(hash));
  }
  const enc = new TextEncoder();
  const signingInput = `${b64url(enc.encode(JSON.stringify(header)))}.${b64url(enc.encode(JSON.stringify(payload)))}`;
  const sig = new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, privateKey, enc.encode(signingInput)));
  return `${signingInput}.${b64url(sig)}`;
}
```

### 3. Attach Headers in Your Fetch / Axios Interceptor

- **Login / Register / Refresh**: keep `DPoP: <proof>` (no `ath`).
- **Authenticated API calls** (keep `accessToken` in memory only, never `localStorage`):
  - `Authorization: DPoP <accessToken>`
  - `DPoP: <proof>` (with `ath = base64url(SHA-256(accessToken))`)
- **High-risk actions (`STEP_UP_REQUIRED` / `403`)**: when `security.stepup.enforce_high_risk=true`, prompt password/MFA verification via `POST /api/v1/auth/step-up` and retry the request.

---

## V30–V31: Admin TOTP Step-Up & Custom RBAC Roles

- **Admin TOTP Step-Up**: when `security.admin.require_totp=true`, mutating calls (or all calls when `security.admin.require_totp_for_writes_only=false`) under prefixes listed in `security.admin.require_totp_for_prefixes` require a recent **TOTP** step-up marker (password step-up alone is rejected).
  - Prompt the admin for a 6-digit TOTP code, call `POST /api/v1/auth/step-up` with `totpCode`, then retry the original request.
- **Custom Roles & Fine-Grained Permissions (`/api/v1/admin/roles/**`)**:
  - `GET /api/v1/admin/roles/permissions` — list all permission keys (28 seeded keys across V30–V31).
  - `GET /api/v1/admin/roles` / `POST /api/v1/admin/roles` / `PUT /api/v1/admin/roles/{id}` / `PUT /api/v1/admin/roles/{id}/permissions` / `DELETE /api/v1/admin/roles/{id}`.
  - `POST /api/v1/admin/roles/users/{userId}/{roleId}` / `DELETE /api/v1/admin/roles/users/{userId}/{roleId}` / `GET /api/v1/admin/roles/users/{userId}`.
  - All `/api/v1/admin/**` controllers now enforce `@rbac.hasPerm('...')` (with built-in `ADMIN` role bypass).

---

## V32–V39: Realtime Chat, Risk/Captcha/eKYC, Recommendation & Deep Business Logic

### 1. Open Group Chat (SSE + WebSocket, V35 & V38)
- `POST /api/v1/chat/rooms/{roomId}/ws-ticket` — obtain a short-lived single-use ticket (recommended over passing JWT in query string).
- WebSocket endpoint: `/ws/chat/rooms/{roomId}?ticket=<wsTicket>` (Origin validated; enforces max concurrent sessions per user).
- SSE fallback: `GET /api/v1/chat/rooms/{roomId}/stream`.
- Send message with optional `clientMsgId` for idempotency; recover missed messages via `GET /api/v1/chat/rooms/{roomId}/messages/sync?afterId=<lastId>`.

### 2. eKYC & Captcha Headers (V37)
- **eKYC (Tencent Cloud)**: start session via `POST /api/v1/kyc/sessions`, then finalize after user returns via `POST /api/v1/kyc/sessions/{bizToken}/complete`.
- **High-Risk Entry Guard**: when risk/captcha policies are enabled, high-risk `POST` routes accept:
  - Generic / Tencent Tianyu / Cloudflare Turnstile / reCAPTCHA / hCaptcha: `X-Captcha-Token` (and optional `X-Captcha-Randstr` for Tencent)
  - GeeTest v4: `X-GeeTest-Lot-Number`, `X-GeeTest-Captcha-Output`, `X-GeeTest-Pass-Token`, `X-GeeTest-Gen-Time`

### 3. Feed, Search & DM Enhancements (V32–V36)
- **Artwork Feed**: uses V36 recommendation engine when enabled; append `?chronological=true` to force pure chronological ordering.
- **DM Internal Cards**: send `cardType` and `cardRefId` alongside message `body` (validated against ABAC visibility).

### 4. OC Provenance, Co-authors & V39 Deep Business Logic (V38–V39)
- **Artwork Collab Credits**: `/api/v1/artworks/{artworkId}/collab-credits` (do not confuse with legacy `/coauthors`).
- **Fursona Transfer Rules & Provenance**: `fursonas` exposes `allowRetransfer`, `nonCommercialOnly`, and `derivativePolicy`; transfers enforce `cooldownUntil` (`fursona.transfer.cooldown_hours`) and `frozen` status.
- **Content Warnings (CW) & Series**: collapsible CW masks and ordered content series/collections.
- **Relationship Tiers**: manage special-care / close-friend tiers per followed user.
- **Fursona Relations & Photo Tag Disputes**: graph links between OCs and formal dispute workflow for tagged convention photos.
- **Reputation & Reporter Credibility**: `ModerationService.createReport(...)` enforces `reporter_credibility.muted_until` to curb false-report abuse.
- **Notification Channel Preferences & DND**: `NotificationService.notifyUser(...)` honors user quiet hours (`dndEnabled`, `dndStartHour`, `dndEndHour`) before delivering notifications.
- **Moderation Ticket Collaboration**: internal ticket notes and standardized action templates (`SFW_ONLY_REMINDER`, `HUMAN_CREATED_PROOF`, `PRIVACY_BLUR_APPROVED`).

---

## V40–V41: City-Level Convention Map, Friend Plaza & Explainable Matching

### 1. Convention Map (Public, City-Level Only)
- `GET /api/v1/conventions/map?countryCode=CN&provinceCode=&status=PUBLISHED&upcomingOnly=false`
- Groups conventions by `cityCode` (no exact venue latitude/longitude).

### 2. Opt-in City Friend-Finding Map & Plaza (Authenticated + Anti-Scraping)
All endpoints below return `X-Robots-Tag: noindex, nofollow, noarchive, noai, noimageai`, require JWT auth, enforce `map.user.require_email_verified` (default `true`), hard max page size (`20`), max page depth (`10`), and daily unique-city limit (`10`):
- `GET /api/v1/community/map/me` / `PUT /api/v1/community/map/me` — opt in/out (`showOnUserMap` defaults to `false` for **everyone including minors**). Updating tagline/tags does **not** bump ranking.
- `POST /api/v1/community/map/me/bump` — manually bump card to top (subject to `map.user.bump_cooldown_hours`, default `24h`).
- `GET /api/v1/community/map/users` — city-level count bubbles.
- `GET /api/v1/community/map/users/cities/{cityCode}?tag=&page=1&size=20` — city member cards.
- `GET /api/v1/community/map/plaza?countryCode=&provinceCode=&cityCode=&tag=&species=&sort=LATEST|MATCH&page=1&size=20` — friend-finding plaza.
- `GET /api/v1/community/map/matches?cityCode=&tag=&excludeFollowing=true&limit=20` — explainable matching returning `matchScore` and `matchReasons[]`.
- Admin moderation: `POST /api/v1/admin/community/map/users/{userId}/takedown` (requires `moderation:review`).
