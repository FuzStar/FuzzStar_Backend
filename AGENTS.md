# AGENTS.md — FuzzStar Backend Engineering Constraints

This document defines mandatory rules for all AI coding agents and contributors working in `FuzzStar_Backend` (`com.fuzstar.backend`). **Read and follow every section before editing code.**

---

## 1. Non-Negotiable Product & Compliance Boundaries

- **Pure SFW Only**: Do not add NSFW flags, toggles, or adult-content workflows.
- **Human-Created Only (No AI Content)**: Never add AI image/text generation features. Uploaded artworks/photos require human-created declarations, and `X-Robots-Tag: noai, noimageai` + dynamic `/robots.txt` must remain intact.
- **Zero Payments, Trading, Escrow, or Ticketing**: Do not add wallets, payments, commission escrow, adoption/trading markets, or convention ticket sales. Conventions are pure-info wikis only; maker directories are showcase-only.
- **Restricted Icebreaker DMs Only & Open Group Chat (V35)**: Public interactions (comments, guestbooks, mentions, reactions, free meetups) stay the default. 1v1 DMs allow only a single plain-text icebreaker to non-mutual users, unlocking full conversation on reply or follow-back; a per-user daily stranger cap and permanent per-pair dedup apply; media/links in icebreakers are forbidden. Minors and any adult-minor 1v1 DM conversation are hard-blocked. 1v1 DMs are gated by `feature.dm.enabled` in `system_configs` (default `false`) with platform-enforced minor settings. Community open group chat rooms (`V35`, `/api/v1/chat/**`, SSE + WebSocket dual transport) are enabled separately under room-level `minAgePolicy`, slow mode, and moderation controls.
- **Chronological Feeds by Default**: Do not introduce opaque personalized recommendation algorithms. Default feed/search sorting is `CHRONOLOGICAL` / pure count-based stats.
- **Data Minimization (No Plaintext National IDs)**: Never collect or store plaintext national ID numbers. Use `AgeVerificationGateway` SPI and locked birth year/month for minor protection.

---

## 2. Repository & Tech Stack

- **Scope**: Only modify files inside `FuzzStar_Backend`. Never touch sibling repositories (e.g., `h:\Community\Backend`).
- **Root package**: `com.fuzstar.backend`
- **Core stack**: Java 21, Spring Boot 4.2.0, Spring Security 7.0, Spring Authorization Server (OAuth 2.1 + OIDC), PostgreSQL 17, MyBatis-Plus 3.5.19, Flyway (`V1`–`V41+`), Redis 7, Bucket4j, ShedLock, Micrometer, S3/RustFS.
- **JSON library**: Use Jackson 3 (`tools.jackson.databind.json.JsonMapper`). Do not inject Jackson 2 `com.fasterxml.jackson.databind.ObjectMapper`.

---

## 3. Zero-Hardcoding Policy (Everything Must Be Configurable)

- Never hardcode business thresholds, cooldowns, daily caps, feature flags, allowed platforms/types, CORS origins, rate limits, reward amounts, email templates, or level curves in Java code.
- Store runtime settings in PostgreSQL `system_configs` (cached in Redis via `DynamicConfigService`) and seed defaults with `ON CONFLICT (config_key) DO NOTHING` in Flyway migrations.
- Domain-specific dynamic tables:
  - Growth levels & XP curve: `growth_level_configs`
  - Badges: `community_badges` / `user_badges`
  - Custom email templates: `email_templates` (`{{var}}` syntax; HTML-escape dynamic values)
  - Dynamic SMTP config: `mail.*` keys in `system_configs` (password encrypted via `PiiProtectionService`, never returned in plaintext)
- Cross-TLD React frontend origins are managed solely via `auth.cors.allowed_origins` with credentials enabled — **wildcard origins (`*`) are strictly forbidden**.

---

## 4. Security & Privacy Invariants

1. **IDOR & Ownership Checks**: Every mutating endpoint on a user-owned resource (artwork, fursona, alt form, media, session family, developer app, API key, verification ticket, claim) must verify ownership (`ownerUserId == principal.userId()`) or explicit admin/moderator role.
2. **Fail-Closed ABAC**: Use `AbacPolicyEngine.canView(...)` / `canViewArtwork(...)`. Unknown visibility values must deny access. Drafts/scheduled artworks and private fursonas must never leak through Open API, oEmbed, search, or RSS.
3. **Explicit Route Security in `SecurityConfig.java`**: Place `.authenticated()` rules **before** broader `permitAll()` wildcard GET patterns (e.g., `/api/v1/artworks/drafts` before `/api/v1/artworks/**`).
4. **Input Validation & Rate Limiting**: Add `@Size` bounds on string/list request fields and `@RateLimit` on write/auth endpoints.
5. **SSRF Protection**: Any outbound HTTP URL (ops webhooks, developer webhooks) must pass `OpsWebhookService.validateSafeUrl(...)`, enforce `HTTPS`, and use `HttpClient.Redirect.NEVER`.
6. **OAuth 2.1 Strictness**: Enforce mandatory PKCE (`requireProofKey(true)`), exact `https://` redirect URIs (allowing `http://localhost` / `http://127.0.0.1` only for local dev), and reject wildcards.
7. **Secrets & PII Protection**:
   - Encrypt sensitive values at rest with AES-256-GCM (`PiiProtectionService`, `RefreshCookieCipher`, `TotpSecretCipher`, `JwkKeyManager`) supporting previous-key rotation where applicable.
   - Mask emails, phones, and IPs in logs, consent ledgers, and admin diagnostics.
   - Never commit real secrets, API keys, or private keys.
8. **Persistent Sessions**: Preserve the dual-write + PostgreSQL fallback architecture in `RefreshTokenService` and DB-persisted JWKs in `JwkKeyManager` so backend or Redis restarts never log users out.
9. **Tamper-Evident Audit Chain**: Record sensitive admin/security/compliance/verification actions via `AuditLogService.record(...)`.

---

## 5. Framework Gotchas (Avoid Repeat Bugs)

- **MyBatis `@MapperScan`**: `FuzzStarApplication` scans `com.fuzstar.backend.**.mapper` and `com.fuzstar.backend.common.outbox` (legacy exception). **Every new `@Mapper` interface MUST reside in a `.mapper` subpackage.**
- **PostgreSQL Array / JSONB Columns**: Annotate entities with `@TableName(value = "...", autoResultMap = true)` and use `StringArrayTypeHandler`, `LongArrayTypeHandler`, or `JsonbStringTypeHandler` as appropriate.
- **ShedLock `@SchedulerLock`**: Every annotated scheduled method **MUST return `void`**, never a primitive (`int`, `boolean`, etc.).
- **Spring Boot 4.2 `application.yml` Strict Binding**: Never add unverified properties under `ignoreUnknownFields=false` prefixes (e.g., Tomcat multipart part limit is `server.tomcat.max-part-count`, not `spring.servlet.multipart.max-file-count`).
- **Flyway Immutability**: Never edit or rename already-applied migration files (`V1`–`V41`). Always add a new strictly ascending version (`V42__...sql`).
- **Map Construction**: Avoid `Map.of(...)` with potentially `null` values (e.g., mock entity IDs in unit tests); use `LinkedHashMap`.

---

## 6. Mandatory Testing & GitHub Actions Rules

- **Every new feature or major change MUST include**:
  1. Focused **unit tests** under `src/test/java/...`
  2. Corresponding **GitHub Actions integration test coverage** in `src/test/java/com/fuzstar/backend/FuzzStarCiIntegrationTest.java` (runs against real PostgreSQL 17 + Redis 7 when `CI_INTEGRATION=true`).
- **Insert Real Entities in Integration Tests**: Because services enforce FK constraints and PR #7 ownership/existence checks, insert real `User` / `Artwork` / `Convention` records in `FuzzStarCiIntegrationTest` instead of placeholder IDs.
- **Verify Before Committing**: Run `mvn test` and confirm `0` failures and `0` errors before committing or pushing.
- **Keep CI Gates Passing**: Do not disable or weaken `unit-tests`, `integration-tests`, `performance`, `security-gate`, or `sync-check` jobs in `.github/workflows/ci.yml`.
- **Keep Pull Requests Synced**: Ensure PR branches contain the latest `origin/main` before opening/updating PRs.
- **Do Not Reinvent Wheels**: Reuse existing mature dependencies (Spring Security, Spring Authorization Server, MyBatis-Plus, Flyway, Bucket4j, ShedLock, Thumbnailator, TwelveMonkeys, Jsoup, Micrometer, SpringDoc).

---

## 7. Quick Reference Commands

See [`docs/HANDOVER.md`](./docs/HANDOVER.md) for the full human/AI handover guide and architecture map.

```bash
# Run unit tests (skips CI_INTEGRATION tests locally)
mvn -B test

# Run full CI integration suite (requires PostgreSQL 17 + Redis 7)
CI_INTEGRATION=true mvn -B test -Dtest=FuzzStarCiIntegrationTest

# Run static security/convention audit
node scripts/audit-code.mjs

# Regenerate full API reference doc after controller changes
node scripts/generate-api-docs.mjs

# Package executable JAR
mvn -B package -DskipTests
```
