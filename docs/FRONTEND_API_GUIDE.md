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
