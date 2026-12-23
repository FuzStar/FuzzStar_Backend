# FuzzStar 后端全量 API 参考文档

> 本文档由源码控制器注解自动扫描生成，覆盖 `h:\FuzzStar_Backend` 当前全部业务接口（Flyway V1–V21）。
>
> 相关专题指南：
> - 前端对接指南：[FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md)
> - 开放平台与 OAuth 2.1 指南：[OPEN_PLATFORM_GUIDE.md](./OPEN_PLATFORM_GUIDE.md)
> - 在线 OpenAPI / Swagger UI：`/swagger-ui.html`、`/v3/api-docs`

- **控制器总数**：`61`
- **业务端点总数**：`322`
- **模块分组数（`@Tag`）**：`60`
- **技术栈**：Java 21 · Spring Boot 4.2.0 · Spring Security 7.0 · OAuth 2.1 / OIDC · PostgreSQL 17 · Redis 7

## 1. 通用约定

### 1.1 统一响应封装 `ApiResponse<T>`

除文件下载、RSS、`/robots.txt`、SSE 事件流及 OAuth 2.1 标准端点外，业务接口统一返回 JSON `ApiResponse<T>`：

```json
{
  "success": true,
  "code": "OK",
  "message": "ok",
  "data": {},
  "traceId": "abc123",
  "timestamp": "2026-12-23T08:00:00Z"
}
```

### 1.2 认证与请求头

| 请求头 | 说明 |
| :--- | :--- |
| `Authorization: Bearer <JWT>` | 标准用户 / 管理员会话令牌（由 `/api/v1/auth/login` 或 OAuth 2.1 `/oauth2/token` 签发） |
| `X-API-Key: <key>` | 开放平台接口（`/api/open/v1/**`）调用凭证，由开发者中心签发 |
| `Idempotency-Key: <uuid>` | 可选幂等键，用于防重复提交写操作 |
| `X-Trace-Id: <id>` | 可选链路追踪 ID，服务端原样透传并返回 |
| `X-RateLimit-Limit` / `X-RateLimit-Remaining` | 开放平台 API Key 限流响应头 |
| `X-FuzzStar-Signature` / `X-FuzzStar-Signature-Alg` | 响应 / Webhook 签名相关暴露头 |

> **鉴权说明**：表格中的「公开 / JWT 登录 / ROLE_*」综合了 `@PreAuthorize` 与 `SecurityConfig.java` 的过滤链规则。标为「公开」的接口仍可在携带有效 JWT 时识别当前用户上下文。

## 2. 全局错误码（`ErrorCode`）

| 错误码 | HTTP 状态 | 默认说明 |
| :--- | :--- | :--- |
| `BAD_REQUEST` | `BAD_REQUEST` | Invalid request |
| `VALIDATION_FAILED` | `BAD_REQUEST` | Validation failed |
| `UNAUTHORIZED` | `UNAUTHORIZED` | Authentication required |
| `TOKEN_INVALID` | `UNAUTHORIZED` | Invalid or expired token |
| `TOKEN_REUSE_DETECTED` | `UNAUTHORIZED` | Refresh token reuse detected; session family revoked |
| `INVALID_CREDENTIALS` | `UNAUTHORIZED` | Invalid credentials |
| `OTP_INVALID` | `BAD_REQUEST` | Invalid or expired verification code |
| `OTP_COOLDOWN` | `TOO_MANY_REQUESTS` | Verification code requested too frequently |
| `FORBIDDEN` | `FORBIDDEN` | Access denied |
| `STEP_UP_REQUIRED` | `FORBIDDEN` | Recent step-up authentication is required |
| `READ_ONLY_MODE` | `SERVICE_UNAVAILABLE` | System is currently in read-only mode |
| `RECONSENT_REQUIRED` | `FORBIDDEN` | Updated legal consent is required |
| `AGE_RESTRICTED` | `FORBIDDEN` | Operation restricted by minor protection policy |
| `DUAL_APPROVAL_REQUIRED` | `ACCEPTED` | Dual-admin approval is required for this action |
| `FEATURE_DISABLED` | `SERVICE_UNAVAILABLE` | This feature is currently disabled |
| `FEATURE_RESTRICTED` | `FORBIDDEN` | This feature is restricted for your account |
| `ACCOUNT_BANNED` | `FORBIDDEN` | Account is banned |
| `ACCOUNT_MUTED` | `FORBIDDEN` | Account is currently muted |
| `ACCOUNT_PENDING_DELETION` | `FORBIDDEN` | Account is in deletion cooling-off period |
| `ACCOUNT_DELETED` | `FORBIDDEN` | Account has been deleted |
| `PENALTY_IRREVOCABLE` | `FORBIDDEN` | This penalty is irrevocable |
| `PENALTY_METHOD_NOT_ALLOWED` | `BAD_REQUEST` | Unban method not allowed for this penalty |
| `DISCLAIMER_NOT_ACCEPTED` | `BAD_REQUEST` | Current disclaimer version must be accepted |
| `INVITE_CODE_REQUIRED` | `BAD_REQUEST` | Invite code is required |
| `INVITE_CODE_INVALID` | `BAD_REQUEST` | Invite code is invalid or exhausted |
| `HUMAN_DECLARATION_REQUIRED` | `BAD_REQUEST` | Human-created (non-AI) declaration is required |
| `CONTENT_BLOCKED` | `UNPROCESSABLE_ENTITY` | Content rejected by safety policy |
| `UNSUPPORTED_MEDIA` | `BAD_REQUEST` | Unsupported or invalid image format |
| `NOT_FOUND` | `NOT_FOUND` | Resource not found |
| `CONFLICT` | `CONFLICT` | Resource conflict |
| `RATE_LIMITED` | `TOO_MANY_REQUESTS` | Too many requests |
| `INTERNAL_ERROR` | `INTERNAL_SERVER_ERROR` | Internal server error |

## 3. 内置 OAuth 2.1 / OIDC / 文档 / 运维端点

| 方法 | 路径 | 鉴权 | 说明 |
| :--- | :--- | :--- | :--- |
| `GET` | `/.well-known/openid-configuration` | 公开 | OIDC Discovery 元数据 |
| `GET` | `/.well-known/jwks.json` | 公开 | JWK 公钥集合（JWT 验签） |
| `GET/POST` | `/oauth2/authorize` | 已登录 | OAuth 2.1 授权端点（支持 PKCE） |
| `POST` | `/oauth2/token` | Client 认证 | OAuth 2.1 令牌签发 / 刷新端点 |
| `POST` | `/oauth2/revoke` | Client 认证 | OAuth 2.1 令牌吊销端点 |
| `POST` | `/oauth2/introspect` | Client 认证 | OAuth 2.1 令牌自省端点 |
| `GET/POST` | `/userinfo` | Bearer Token | OIDC UserInfo 端点 |
| `GET` | `/v3/api-docs` | 公开 | SpringDoc OpenAPI 3 JSON 描述 |
| `GET` | `/swagger-ui.html` | 公开 | Swagger UI 交互文档 |
| `GET` | `/actuator/health` | 公开 | 健康检查探针（Liveness / Readiness） |

## 4. 模块目录

| 模块（`@Tag`） | 控制器数 | 端点数 | 代表前缀 |
| :--- | :---: | :---: | :--- |
| [Account Deletion](#account-deletion) | 1 | 3 | `/api/v1/account/deletion` |
| [Admin - 360 Diagnostics & Sensitive Word Dry-Run](#admin---360-diagnostics-sensitive-word-dry-run) | 1 | 3 | `/api/v1/admin/ops` |
| [Admin - Dynamic Mail Config & Custom Templates](#admin---dynamic-mail-config-custom-templates) | 1 | 8 | `/api/v1/admin/mail` |
| [Admin - Four-Eyes Dual Approval](#admin---four-eyes-dual-approval) | 1 | 4 | `/api/v1/admin/approvals` |
| [Admin - Multi-Provider SMS Configuration](#admin---multi-provider-sms-configuration) | 1 | 3 | `/api/v1/admin/sms` |
| [Admin Governance Analytics](#admin-governance-analytics) | 1 | 1 | `/api/v1/admin/analytics` |
| [Albums (Photographer Collections)](#albums-photographer-collections) | 1 | 6 | `/api/v1/albums` |
| [Audit](#audit) | 1 | 3 | `/api/v1/admin/audit` |
| [Auth & Sessions](#auth-sessions) | 2 | 15 | `/api/v1/auth`, `/api/v1/auth/step-up` |
| [Batch Gallery & Album Import](#batch-gallery-album-import) | 1 | 1 | `/api/v1/artworks` |
| [Community Engagement (Following Feed, Co-Authors, Badges, Announcements)](#community-engagement-following-feed-co-authors-badges-announcements) | 1 | 12 | `/` |
| [Community Guidelines Versioning](#community-guidelines-versioning) | 1 | 3 | `/` |
| [Community Prompts (Non-Commercial Theme Events)](#community-prompts-non-commercial-theme-events) | 1 | 3 | `/` |
| [Compliance](#compliance) | 1 | 1 | `/` |
| [Compliance - Copyright Takedown](#compliance---copyright-takedown) | 1 | 5 | `/api/v1/compliance/copyright` |
| [Compliance - Legal Consent](#compliance---legal-consent) | 1 | 6 | `/api/v1/compliance/legal` |
| [Compliance - Minor Protection](#compliance---minor-protection) | 1 | 5 | `/api/v1/compliance/minor` |
| [Compliance - Transparency Report](#compliance---transparency-report) | 1 | 1 | `/api/v1/compliance` |
| [Content Moderation Appeals](#content-moderation-appeals) | 1 | 4 | `/` |
| [Convention Schedules (Pure Wiki) & Yearly Recap](#convention-schedules-pure-wiki-yearly-recap) | 1 | 6 | `/` |
| [Conventions (Pure-Info Wiki - No Ticketing)](#conventions-pure-info-wiki---no-ticketing) | 1 | 7 | `/api/v1/conventions` |
| [Conventions - Community Submissions & Organizer Claims](#conventions---community-submissions-organizer-claims) | 1 | 6 | `/api/v1/conventions/community` |
| [Creator Verification Center](#creator-verification-center) | 1 | 6 | `/api/v1/verification/creators` |
| [Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)](#culture-features-fursuit-tagging-ref-hotspots-creator-directory) | 1 | 8 | `/` |
| [Developer Center & OAuth 2.1 Self-Service](#developer-center-oauth-21-self-service) | 1 | 9 | `/api/v1/developer` |
| [Dynamic Config](#dynamic-config) | 1 | 3 | `/` |
| [Ecosystem - Clubs & Free Art Exchange](#ecosystem---clubs-free-art-exchange) | 1 | 8 | `/api/v1/ecosystem/clubs` |
| [Ecosystem - Palettes, Fursuit Care & Convention Checklists](#ecosystem---palettes-fursuit-care-convention-checklists) | 1 | 9 | `/api/v1/ecosystem/culture` |
| [Ecosystem - Provenance & i18n Translations](#ecosystem---provenance-i18n-translations) | 1 | 4 | `/api/v1/ecosystem` |
| [Engagement - Fursona & Fursuit Culture](#engagement---fursona-fursuit-culture) | 1 | 12 | `/api/v1/engagement/culture` |
| [Engagement - Guestbook, Collections, Social Cards & CW](#engagement---guestbook-collections-social-cards-cw) | 1 | 13 | `/api/v1/engagement/curation` |
| [Engagement - Polls, Photo Spots, Meetups & Reactions](#engagement---polls-photo-spots-meetups-reactions) | 1 | 9 | `/api/v1/engagement/interactions` |
| [Fursonas & Fursuits](#fursonas-fursuits) | 1 | 15 | `/` |
| [Fursuit Care & Outing Logs](#fursuit-care-outing-logs) | 1 | 2 | `/api/v1/fursuits/{fursuitId}/logs` |
| [Gallery & @Fursona Claims](#gallery-fursona-claims) | 1 | 9 | `/api/v1/artworks` |
| [Identity, Privacy & Blocks](#identity-privacy-blocks) | 1 | 11 | `/` |
| [Media (RustFS S3)](#media-rustfs-s3) | 1 | 2 | `/api/v1/media` |
| [Media Perceptual Hash Anti-Theft & Blocklist](#media-perceptual-hash-anti-theft-blocklist) | 1 | 4 | `/api/v1/admin` |
| [MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes](#mfa-totp-2fa-25-char-emergency-recovery-codes) | 1 | 7 | `/api/v1/auth` |
| [Moderation, Tasks, Sensitive Words & Audit](#moderation-tasks-sensitive-words-audit) | 1 | 9 | `/` |
| [Muted Tags & Keywords](#muted-tags-keywords) | 1 | 3 | `/api/v1/users/me/muted-filters` |
| [Notifications](#notifications) | 1 | 5 | `/api/v1/notifications` |
| [OAuth 2.1 / OIDC Client Admin](#oauth-21-oidc-client-admin) | 1 | 2 | `/api/v1/admin/oidc/clients` |
| [Open Platform Public API (X-API-Key)](#open-platform-public-api-x-api-key) | 1 | 4 | `/api/open/v1` |
| [Ops & Security Alert Webhooks](#ops-security-alert-webhooks) | 1 | 3 | `/api/v1/admin/webhooks` |
| [Passkey / WebAuthn (FIDO2)](#passkey-webauthn-fido2) | 1 | 6 | `/api/v1/auth/passkeys` |
| [Penalties & Unban](#penalties-unban) | 1 | 9 | `/` |
| [Personal Data Export (PIPL Compliance)](#personal-data-export-pipl-compliance) | 1 | 1 | `/` |
| [Phone Binding SPI (Stores Hash Only)](#phone-binding-spi-stores-hash-only) | 1 | 2 | `/api/v1/users/me/phone` |
| [Profile Showcase & Fursona Alternate Forms](#profile-showcase-fursona-alternate-forms) | 1 | 4 | `/api/v1/profile-showcase` |
| [Public Bootstrap Capabilities](#public-bootstrap-capabilities) | 1 | 1 | `/` |
| [Read-Only RSS Feeds](#read-only-rss-feeds) | 1 | 2 | `/api/v1/rss` |
| [Search (Postgres + Reserved Elasticsearch SPI)](#search-postgres-reserved-elasticsearch-spi) | 1 | 1 | `/api/v1/search` |
| [Search - Faceted & Trending Tags](#search---faceted-trending-tags) | 1 | 2 | `/api/v1/search` |
| [Share Cards (Aggregated Payload for React Rendering)](#share-cards-aggregated-payload-for-react-rendering) | 1 | 2 | `/` |
| [Share Cards - oEmbed & OpenGraph](#share-cards---oembed-opengraph) | 1 | 2 | `/api/v1` |
| [Social (Light Public Interactions - No DM)](#social-light-public-interactions---no-dm) | 1 | 10 | `/api/v1/social` |
| [Species Taxonomy & Tag Aliases](#species-taxonomy-tag-aliases) | 1 | 5 | `/` |
| [User Growth, Levels & Points](#user-growth-levels-points) | 1 | 7 | `/api/v1/growth` |
| [Worlds (Lore Universes)](#worlds-lore-universes) | 1 | 5 | `/api/v1/worlds` |

## 5. 全部业务 API 明细

### Account Deletion

#### AccountDeletionController（3 个端点）

> 源码：[AccountDeletionController.java](../src/main/java/com/fuzstar/backend/identity/AccountDeletionController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/account/deletion/disclaimer` | 公开 | - | Get current deletion disclaimer text, version, and cooling-off days |
| `POST` | `/api/v1/account/deletion/request` | JWT 登录 | `@RateLimit` | Request account deletion (enters cooling-off period and revokes all sessions) |
| `POST` | `/api/v1/account/deletion/cancel` | JWT 登录 | `@RateLimit` | Cancel pending deletion during cooling-off period |

### Admin - 360 Diagnostics & Sensitive Word Dry-Run

#### AdminOpsToolkitController（3 个端点）

> 源码：[AdminOpsToolkitController.java](../src/main/java/com/fuzstar/backend/platform/controller/AdminOpsToolkitController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/ops/users/{userId}/360` | ROLE_ADMIN | - | Masked 360 diagnostic view for user support & appeal reviews |
| `POST` | `/api/v1/admin/ops/sensitive-words/dry-run` | ROLE_ADMIN | - | Test sample text against active sensitive words before publishing changes |
| `POST` | `/api/v1/admin/ops/sensitive-words/batch-import` | ROLE_ADMIN | - | `batchImport()`（batch import） |

### Admin - Dynamic Mail Config & Custom Templates

#### AdminMailController（8 个端点）

> 源码：[AdminMailController.java](../src/main/java/com/fuzstar/backend/mail/controller/AdminMailController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/mail/config` | ROLE_ADMIN | - | Get dynamic SMTP mail configuration (password masked) |
| `PUT` | `/api/v1/admin/mail/config` | ROLE_ADMIN | `@RateLimit` | Update dynamic SMTP mail configuration (password encrypted at rest) |
| `GET` | `/api/v1/admin/mail/templates` | ROLE_ADMIN | - | `listTemplates()`（list templates） |
| `GET` | `/api/v1/admin/mail/templates/{code}` | ROLE_ADMIN | - | `getTemplate()`（get template） |
| `PUT` | `/api/v1/admin/mail/templates/{code}` | ROLE_ADMIN | `@RateLimit` | Create or update a custom database-backed email template |
| `DELETE` | `/api/v1/admin/mail/templates/{code}` | ROLE_ADMIN | - | `deleteTemplate()`（delete template） |
| `POST` | `/api/v1/admin/mail/templates/{code}/preview` | ROLE_ADMIN | - | `preview()`（preview） |
| `POST` | `/api/v1/admin/mail/test-send` | ROLE_ADMIN | `@RateLimit` | `testSend()`（test send） |

### Admin - Four-Eyes Dual Approval

#### FourEyesApprovalController（4 个端点）

> 源码：[FourEyesApprovalController.java](../src/main/java/com/fuzstar/backend/compliance/approval/controller/FourEyesApprovalController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/approvals` | ROLE_ADMIN | `@RateLimit` | Submit a high-risk administrative action for four-eyes approval |
| `GET` | `/api/v1/admin/approvals/pending` | ROLE_ADMIN | - | List pending four-eyes approval requests |
| `POST` | `/api/v1/admin/approvals/{id}/approve` | ROLE_ADMIN | `@RateLimit` | Approve a pending request (must be a different administrator) |
| `POST` | `/api/v1/admin/approvals/{id}/reject` | ROLE_ADMIN | `@RateLimit` | Reject a pending request (must be a different administrator) |

### Admin - Multi-Provider SMS Configuration

#### AdminSmsConfigController（3 个端点）

> 源码：[AdminSmsConfigController.java](../src/main/java/com/fuzstar/backend/identity/sms/AdminSmsConfigController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/sms/providers` | ROLE_ADMIN | - | List SMS providers, active selection, and masked configuration status |
| `PUT` | `/api/v1/admin/sms/active` | ROLE_ADMIN | `@RateLimit` | Switch active SMS provider and dry-run mode |
| `PUT` | `/api/v1/admin/sms/providers/{provider}` | ROLE_ADMIN | `@RateLimit` | Update SMS provider settings (secrets encrypted at rest) |

### Admin Governance Analytics

#### AdminAnalyticsController（1 个端点）

> 源码：[AdminAnalyticsController.java](../src/main/java/com/fuzstar/backend/admin/controller/AdminAnalyticsController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/analytics/overview` | ROLE_ADMIN / ROLE_MODERATOR | - | Cached governance overview metrics (30s TTL) |

### Albums (Photographer Collections)

#### AlbumController（6 个端点）

> 源码：[AlbumController.java](../src/main/java/com/fuzstar/backend/gallery/controller/AlbumController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/albums` | JWT 登录 | - | Create a photography/artwork album |
| `GET` | `/api/v1/albums` | 公开 | - | `list()`（list） |
| `GET` | `/api/v1/albums/{id}` | 公开 | - | `detail()`（detail） |
| `POST` | `/api/v1/albums/{id}/artworks` | JWT 登录 | - | `addArtwork()`（add artwork） |
| `DELETE` | `/api/v1/albums/{id}/artworks/{artworkId}` | JWT 登录 | - | `removeArtwork()`（remove artwork） |
| `DELETE` | `/api/v1/albums/{id}` | JWT 登录 | - | `delete()`（delete） |

### Audit

#### AuditController（3 个端点）

> 源码：[AuditController.java](../src/main/java/com/fuzstar/backend/audit/controller/AuditController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/audit/verify` | ROLE_ADMIN | - | `verify()`（verify） |
| `GET` | `/api/v1/admin/audit` | ROLE_ADMIN / ROLE_MODERATOR | - | `recent()`（recent） |
| `GET` | `/api/v1/admin/audit/export` | ROLE_ADMIN | - | `exportJsonl()`（export jsonl） |

### Auth & Sessions

#### AuthController（13 个端点）

> 源码：[AuthController.java](../src/main/java/com/fuzstar/backend/security/auth/AuthController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/otp/send` | 公开 | IP | Send Email OTP (REGISTER, LOGIN, DELETE_ACCOUNT, UNBAN_VERIFY, PASSWORD_RESET) |
| `POST` | `/api/v1/auth/register` | 公开 | IP | Register a new account with Email OTP and optional dynamic invite code |
| `POST` | `/api/v1/auth/login` | 公开 | IP | Login with username/email + password |
| `POST` | `/api/v1/auth/login/mfa` | 公开 | IP | Complete login with TOTP code or 25-character emergency recovery code |
| `POST` | `/api/v1/auth/login/otp` | 公开 | IP | Passwordless login with Email OTP |
| `POST` | `/api/v1/auth/refresh` | 公开 | IP | Rotate refresh token (replay of old token revokes entire session family) |
| `POST` | `/api/v1/auth/logout` | JWT 登录 | - | Logout current session or all devices |
| `GET` | `/api/v1/auth/sessions` | JWT 登录 | - | List active session families |
| `GET` | `/api/v1/auth/sessions/details` | JWT 登录 | - | List active online devices with device label and last active time |
| `DELETE` | `/api/v1/auth/sessions/{familyId}` | JWT 登录 | - | Revoke a specific session family |
| `DELETE` | `/api/v1/auth/sessions/others` | JWT 登录 | - | Revoke all active sessions except the specified current session family |
| `POST` | `/api/v1/auth/password/change` | JWT 登录 | - | Change password (invalidates all active sessions) |
| `POST` | `/api/v1/auth/password/reset` | 公开 | IP | Reset forgotten password via Email OTP (invalidates all sessions) |

#### StepUpAuthController（2 个端点）

> 源码：[StepUpAuthController.java](../src/main/java/com/fuzstar/backend/security/stepup/StepUpAuthController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/step-up` | JWT 登录 | USER_OR_IP | Re-authenticate (password or TOTP) to unlock sensitive operations for a short window |
| `GET` | `/api/v1/auth/step-up/status` | JWT 登录 | - | Check whether current user has an active step-up authentication grant |

### Batch Gallery & Album Import

#### BatchGalleryController（1 个端点）

> 源码：[BatchGalleryController.java](../src/main/java/com/fuzstar/backend/gallery/controller/BatchGalleryController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks/batch-import` | JWT 登录 | - | Batch import uploaded mediaIds into artworks, optional album, and bulk fursona/fursuit tags |

### Community Engagement (Following Feed, Co-Authors, Badges, Announcements)

#### CommunityEngagementController（12 个端点）

> 源码：[CommunityEngagementController.java](../src/main/java/com/fuzstar/backend/community/controller/CommunityEngagementController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/feed/following` | JWT 登录 | - | Strictly chronological cursor-paginated feed from followed users (no recommendation algorithm) |
| `POST` | `/api/v1/artworks/{artworkId}/coauthors` | JWT 登录 | - | Invite a co-author to an artwork (mutual attribution) |
| `POST` | `/api/v1/artworks/coauthors/{id}/review` | JWT 登录 | - | Co-author accepts or rejects mutual attribution invite |
| `GET` | `/api/v1/artworks/{artworkId}/coauthors` | 公开 | - | `listCoauthors()`（list coauthors） |
| `GET` | `/api/v1/badges` | 公开 | - | `listBadges()`（list badges） |
| `GET` | `/api/v1/users/{userId}/badges` | JWT 登录 | - | `listUserBadges()`（list user badges） |
| `PUT` | `/api/v1/users/me/badges/{badgeId}/pin` | JWT 登录 | - | `pinBadge()`（pin badge） |
| `POST` | `/api/v1/admin/badges` | ROLE_ADMIN | - | `createBadge()`（create badge） |
| `POST` | `/api/v1/admin/badges/grant` | ROLE_ADMIN / ROLE_MODERATOR | - | `grantBadge()`（grant badge） |
| `GET` | `/api/v1/announcements` | 公开 | - | `listAnnouncements()`（list announcements） |
| `POST` | `/api/v1/announcements/{id}/ack` | JWT 登录 | - | `ackAnnouncement()`（ack announcement） |
| `POST` | `/api/v1/admin/announcements` | ROLE_ADMIN | - | `createAnnouncement()`（create announcement） |

### Community Guidelines Versioning

#### GuidelinesController（3 个端点）

> 源码：[GuidelinesController.java](../src/main/java/com/fuzstar/backend/community/controller/GuidelinesController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/guidelines/current` | 公开 | - | `current()`（current） |
| `POST` | `/api/v1/guidelines/{version}/ack` | JWT 登录 | - | `ack()`（ack） |
| `POST` | `/api/v1/admin/guidelines` | ROLE_ADMIN | - | `publish()`（publish） |

### Community Prompts (Non-Commercial Theme Events)

#### CommunityPromptController（3 个端点）

> 源码：[CommunityPromptController.java](../src/main/java/com/fuzstar/backend/prompt/controller/CommunityPromptController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/prompts` | 公开 | - | `list()`（list） |
| `GET` | `/api/v1/prompts/{slug}` | 公开 | - | Get prompt detail and artworks matching its tag |
| `POST` | `/api/v1/admin/prompts` | ROLE_ADMIN / ROLE_MODERATOR | - | `create()`（create） |

### Compliance

#### RobotsTxtController（1 个端点）

> 源码：[RobotsTxtController.java](../src/main/java/com/fuzstar/backend/compliance/web/RobotsTxtController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/robots.txt` | 公开 | - | `robotsTxt()`（robots txt） |

### Compliance - Copyright Takedown

#### CopyrightTakedownController（5 个端点）

> 源码：[CopyrightTakedownController.java](../src/main/java/com/fuzstar/backend/compliance/copyright/controller/CopyrightTakedownController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/compliance/copyright/claims` | JWT 登录 | `@RateLimit` | Submit a copyright takedown claim |
| `GET` | `/api/v1/compliance/copyright/claims` | ROLE_ADMIN / ROLE_MODERATOR | - | List copyright takedown claims |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/review` | ROLE_ADMIN / ROLE_MODERATOR | `@RateLimit` | Approve (apply takedown) or reject a copyright claim |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/counter-notice` | JWT 登录 | `@RateLimit` | File a counter-notice against an applied takedown |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/restore` | ROLE_ADMIN / ROLE_MODERATOR | `@RateLimit` | Restore content after reviewing a counter-notice |

### Compliance - Legal Consent

#### LegalConsentController（6 个端点）

> 源码：[LegalConsentController.java](../src/main/java/com/fuzstar/backend/compliance/legal/controller/LegalConsentController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/legal/active` | 公开 | - | List currently active legal documents |
| `GET` | `/api/v1/compliance/legal/pending` | JWT 登录 | - | List mandatory legal documents awaiting user re-consent |
| `GET` | `/api/v1/compliance/legal/history` | JWT 登录 | - | List current user's legal consent ledger |
| `POST` | `/api/v1/compliance/legal/accept` | JWT 登录 | `@RateLimit` | Record user consent for a specific legal document version |
| `POST` | `/api/v1/compliance/legal/withdraw` | JWT 登录 | `@RateLimit` | Withdraw consent for a specific legal document version |
| `POST` | `/api/v1/compliance/legal/admin/publish` | ROLE_ADMIN | `@RateLimit` | Publish a new legal document version |

### Compliance - Minor Protection

#### MinorProtectionController（5 个端点）

> 源码：[MinorProtectionController.java](../src/main/java/com/fuzstar/backend/compliance/age/controller/MinorProtectionController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/minor/status` | JWT 登录 | - | Get current user's age tier, teen mode, and curfew status |
| `POST` | `/api/v1/compliance/minor/declare-birth` | JWT 登录 | `@RateLimit` | Declare birth year and month (locked after submission) |
| `POST` | `/api/v1/compliance/minor/teen-mode/enable` | JWT 登录 | `@RateLimit` | Enable teen mode protected by an independent guardian PIN |
| `POST` | `/api/v1/compliance/minor/teen-mode/disable` | JWT 登录 | `@RateLimit` | Disable teen mode using the guardian PIN |
| `POST` | `/api/v1/compliance/minor/admin/{userId}/mark-minor` | ROLE_ADMIN / ROLE_MODERATOR | `@RateLimit` | Moderator override to mark an account as MINOR_VERIFIED |

### Compliance - Transparency Report

#### TransparencyReportController（1 个端点）

> 源码：[TransparencyReportController.java](../src/main/java/com/fuzstar/backend/compliance/report/TransparencyReportController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/transparency-report` | 公开 | - | Public anonymized community governance and compliance transparency report |

### Content Moderation Appeals

#### ContentAppealController（4 个端点）

> 源码：[ContentAppealController.java](../src/main/java/com/fuzstar/backend/moderation/controller/ContentAppealController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/appeals/content` | JWT 登录 | `@RateLimit` | Submit a content moderation appeal with optional original-work proof mediaIds |
| `GET` | `/api/v1/appeals/content/mine` | JWT 登录 | - | `listMine()`（list mine） |
| `GET` | `/api/v1/admin/appeals/content` | ROLE_ADMIN / ROLE_MODERATOR | - | `listForAdmin()`（list for admin） |
| `POST` | `/api/v1/admin/appeals/content/{id}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | `review()`（review） |

### Convention Schedules (Pure Wiki) & Yearly Recap

#### ConventionScheduleController（6 个端点）

> 源码：[ConventionScheduleController.java](../src/main/java/com/fuzstar/backend/convention/controller/ConventionScheduleController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/conventions/{conventionId}/schedules` | 公开 | - | `listSchedules()`（list schedules） |
| `POST` | `/api/v1/admin/conventions/{conventionId}/schedules` | ROLE_ADMIN / ROLE_MODERATOR | - | `createSchedule()`（create schedule） |
| `POST` | `/api/v1/conventions/schedules/{scheduleId}/bookmark` | JWT 登录 | - | `bookmark()`（bookmark） |
| `DELETE` | `/api/v1/conventions/schedules/{scheduleId}/bookmark` | JWT 登录 | - | `unbookmark()`（unbookmark） |
| `GET` | `/api/v1/conventions/schedules/my-bookmarks` | JWT 登录 | - | `myBookmarks()`（my bookmarks） |
| `GET` | `/api/v1/users/me/yearly-recap` | JWT 登录 | - | Aggregate current user's yearly convention check-ins, fursuit outings, and published artworks |

### Conventions (Pure-Info Wiki - No Ticketing)

#### ConventionController（7 个端点）

> 源码：[ConventionController.java](../src/main/java/com/fuzstar/backend/convention/controller/ConventionController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/conventions` | 公开 | - | List pure-info convention wiki entries |
| `GET` | `/api/v1/conventions/{slug}` | 公开 | - | Standalone pure-info convention wiki detail page (zero ticketing) |
| `POST` | `/api/v1/conventions` | ROLE_ADMIN / ROLE_MODERATOR | - | Create a pure-info convention wiki page (no ticketing fields) |
| `POST` | `/api/v1/conventions/{slug}/checkin` | JWT 登录 | - | Check in to a convention (INTERESTED / ATTENDED / FURSUITING) |
| `DELETE` | `/api/v1/conventions/{slug}/checkin` | JWT 登录 | - | `removeCheckin()`（remove checkin） |
| `GET` | `/api/v1/conventions/{slug}/checkins` | 公开 | - | `listCheckins()`（list checkins） |
| `GET` | `/api/v1/conventions/{slug}/artworks` | 公开 | - | List approved public photos/artworks linked to this convention |

### Conventions - Community Submissions & Organizer Claims

#### ConventionCommunityController（6 个端点）

> 源码：[ConventionCommunityController.java](../src/main/java/com/fuzstar/backend/growth/controller/ConventionCommunityController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/conventions/community/submissions` | JWT 登录 | `@RateLimit` | Submit a new convention wiki entry or correction with official source proof |
| `GET` | `/api/v1/conventions/community/submissions/pending` | ROLE_ADMIN / ROLE_MODERATOR | - | `pending()`（pending） |
| `POST` | `/api/v1/conventions/community/submissions/{id}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | `review()`（review） |
| `POST` | `/api/v1/conventions/community/{conventionId}/claims` | JWT 登录 | `@RateLimit` | Issue a one-time challenge code for official convention organizer claim |
| `POST` | `/api/v1/conventions/community/claims/{claimId}/submit` | JWT 登录 | `@RateLimit` | `submitClaim()`（submit claim） |
| `POST` | `/api/v1/conventions/community/claims/{claimId}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | `reviewClaim()`（review claim） |

### Creator Verification Center

#### CreatorVerificationController（6 个端点）

> 源码：[CreatorVerificationController.java](../src/main/java/com/fuzstar/backend/growth/controller/CreatorVerificationController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/verification/creators/challenge` | JWT 登录 | `@RateLimit` | Issue a one-time external bio verification code for artist/maker/UP/photographer verification |
| `POST` | `/api/v1/verification/creators/{id}/submit` | JWT 登录 | `@RateLimit` | `submitProof()`（submit proof） |
| `GET` | `/api/v1/verification/creators/users/{userId}/badges` | 公开 | - | `badges()`（badges） |
| `GET` | `/api/v1/verification/creators/admin/pending` | ROLE_ADMIN / ROLE_MODERATOR | - | `pending()`（pending） |
| `POST` | `/api/v1/verification/creators/admin/{id}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | `review()`（review） |
| `POST` | `/api/v1/verification/creators/admin/{id}/revoke` | ROLE_ADMIN | - | `revoke()`（revoke） |

### Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)

#### CultureFeatureController（8 个端点）

> 源码：[CultureFeatureController.java](../src/main/java/com/fuzstar/backend/culture/controller/CultureFeatureController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks/{artworkId}/fursuit-tags` | JWT 登录 | - | Tag a fursuit on an artwork (auto-approved if owner, otherwise pending fursuit owner claim) |
| `POST` | `/api/v1/artworks/fursuit-tags/{tagId}/review` | JWT 登录 | - | Fursuit owner approves or rejects a fursuit photo tag claim |
| `GET` | `/api/v1/fursuits/{fursuitId}/tagged-artworks` | 公开 | - | Return-photo wall of approved artworks tagged with a fursuit |
| `POST` | `/api/v1/fursonas/{fursonaId}/hotspots` | JWT 登录 | - | Add a reference sheet annotation hotspot (color swatch / detail note) |
| `GET` | `/api/v1/fursonas/{fursonaId}/hotspots` | 公开 | - | `listHotspots()`（list hotspots） |
| `DELETE` | `/api/v1/fursonas/{fursonaId}/hotspots/{hotspotId}` | JWT 登录 | - | `deleteHotspot()`（delete hotspot） |
| `GET` | `/api/v1/fursonas/{id}/dossier-export` | 公开 | - | Export portable JSON-LD fursona character dossier (profile + hotspots) |
| `GET` | `/api/v1/creators` | 公开 | - | Non-commercial creator directory (no pricing, commissions escrow, or payments) |

### Developer Center & OAuth 2.1 Self-Service

#### DeveloperPortalController（9 个端点）

> 源码：[DeveloperPortalController.java](../src/main/java/com/fuzstar/backend/developer/controller/DeveloperPortalController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/developer/oauth2/guide` | 公开 | - | Public OAuth 2.1 / OIDC integration guide and allowed scopes |
| `POST` | `/api/v1/developer/apps` | JWT 登录 | `@RateLimit` | Create a developer app and auto-register an OAuth 2.1 PKCE client |
| `GET` | `/api/v1/developer/apps` | JWT 登录 | - | `listApps()`（list apps） |
| `DELETE` | `/api/v1/developer/apps/{appId}` | JWT 登录 | - | `revokeApp()`（revoke app） |
| `POST` | `/api/v1/developer/apps/{appId}/keys` | JWT 登录 | `@RateLimit` | Issue a scoped Open API key (plaintext returned once) |
| `GET` | `/api/v1/developer/apps/{appId}/keys` | JWT 登录 | - | `listKeys()`（list keys） |
| `DELETE` | `/api/v1/developer/keys/{keyId}` | JWT 登录 | - | `revokeKey()`（revoke key） |
| `GET` | `/api/v1/developer/apps/{appId}/webhooks/deliveries` | JWT 登录 | - | List recent webhook delivery attempts for a developer app |
| `POST` | `/api/v1/developer/apps/{appId}/webhooks/test` | JWT 登录 | `@RateLimit` | Send a signed test webhook event to the developer app |

### Dynamic Config

#### DynamicConfigController（3 个端点）

> 源码：[DynamicConfigController.java](../src/main/java/com/fuzstar/backend/configcenter/DynamicConfigController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/configs/public` | 公开 | - | Get public runtime configs for React SPA |
| `GET` | `/api/v1/admin/configs` | ROLE_ADMIN | - | List all dynamic configs |
| `PUT` | `/api/v1/admin/configs/{key}` | ROLE_ADMIN | - | Update a dynamic config value and evict Redis cache immediately |

### Ecosystem - Clubs & Free Art Exchange

#### ClubsAndExchangeController（8 个端点）

> 源码：[ClubsAndExchangeController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/ClubsAndExchangeController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/clubs` | JWT 登录 | `@RateLimit` | `createClub()`（create club） |
| `GET` | `/api/v1/ecosystem/clubs` | 公开 | - | `listClubs()`（list clubs） |
| `POST` | `/api/v1/ecosystem/clubs/{clubId}/join` | JWT 登录 | `@RateLimit` | `join()`（join） |
| `POST` | `/api/v1/ecosystem/clubs/{clubId}/leave` | JWT 登录 | `@RateLimit` | `leave()`（leave） |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/events` | JWT 登录 | `@RateLimit` | `createEvent()`（create event） |
| `GET` | `/api/v1/ecosystem/clubs/art-exchange/events` | 公开 | - | `listEvents()`（list events） |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/events/{eventId}/entries` | JWT 登录 | `@RateLimit` | `createEntry()`（create entry） |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/entries/{entryId}/complete` | JWT 登录 | `@RateLimit` | `completeEntry()`（complete entry） |

### Ecosystem - Palettes, Fursuit Care & Convention Checklists

#### EcosystemCultureController（9 个端点）

> 源码：[EcosystemCultureController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/EcosystemCultureController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/culture/fursonas/{fursonaId}/palettes` | JWT 登录 | `@RateLimit` | Save a fursona color palette card |
| `GET` | `/api/v1/ecosystem/culture/fursonas/{fursonaId}/palettes` | 公开 | - | `listPalettes()`（list palettes） |
| `POST` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-logs` | JWT 登录 | `@RateLimit` | `addCareLog()`（add care log） |
| `GET` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-logs` | 公开 | - | `listCareLogs()`（list care logs） |
| `GET` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-reminders` | 公开 | - | `listReminders()`（list reminders） |
| `POST` | `/api/v1/ecosystem/culture/checklists` | JWT 登录 | `@RateLimit` | `createChecklist()`（create checklist） |
| `POST` | `/api/v1/ecosystem/culture/checklists/{checklistId}/items` | JWT 登录 | `@RateLimit` | `addItem()`（add item） |
| `PATCH` | `/api/v1/ecosystem/culture/checklists/items/{itemId}` | JWT 登录 | `@RateLimit` | `toggleItem()`（toggle item） |
| `GET` | `/api/v1/ecosystem/culture/checklists/{checklistId}` | 公开 | - | `getChecklist()`（get checklist） |

### Ecosystem - Provenance & i18n Translations

#### ProvenanceAndI18nController（4 个端点）

> 源码：[ProvenanceAndI18nController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/ProvenanceAndI18nController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/provenance/{artworkId}` | JWT 登录 | `@RateLimit` | `append()`（append） |
| `GET` | `/api/v1/ecosystem/provenance/{artworkId}/bundle` | 公开 | - | `bundle()`（bundle） |
| `PUT` | `/api/v1/ecosystem/i18n/translations` | JWT 登录 | `@RateLimit` | `upsertTranslation()`（upsert translation） |
| `GET` | `/api/v1/ecosystem/i18n/translations` | 公开 | - | `listTranslations()`（list translations） |

### Engagement - Fursona & Fursuit Culture

#### FursonaCultureController（12 个端点）

> 源码：[FursonaCultureController.java](../src/main/java/com/fuzstar/backend/engagement/controller/FursonaCultureController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/culture/relationships` | JWT 登录 | `@RateLimit` | Request a bidirectional fursona relationship |
| `POST` | `/api/v1/engagement/culture/relationships/{id}/respond` | JWT 登录 | `@RateLimit` | Accept or reject a pending fursona relationship |
| `GET` | `/api/v1/engagement/culture/fursonas/{fursonaId}/relationships` | 公开 | - | `listRels()`（list rels） |
| `POST` | `/api/v1/engagement/culture/gift-art` | JWT 登录 | `@RateLimit` | Tag an artwork as gift art for a fursona |
| `POST` | `/api/v1/engagement/culture/gift-art/{id}/respond` | JWT 登录 | `@RateLimit` | Approve or reject gift art inclusion in a fursona gallery |
| `GET` | `/api/v1/engagement/culture/fursonas/{fursonaId}/gift-art` | 公开 | - | `listGiftArt()`（list gift art） |
| `PUT` | `/api/v1/engagement/culture/artworks/{artworkId}/slides` | JWT 登录 | `@RateLimit` | Replace ordered slides and alt-text for a multi-image artwork |
| `GET` | `/api/v1/engagement/culture/artworks/{artworkId}/slides` | 公开 | - | `listSlides()`（list slides） |
| `POST` | `/api/v1/engagement/culture/makers` | JWT 登录 | `@RateLimit` | Create a non-commercial fursuit maker showcase profile |
| `GET` | `/api/v1/engagement/culture/makers` | 公开 | - | `listMakers()`（list makers） |
| `POST` | `/api/v1/engagement/culture/fursuits/{fursuitId}/wip` | JWT 登录 | `@RateLimit` | Append a WIP progress step to a fursuit timeline |
| `GET` | `/api/v1/engagement/culture/fursuits/{fursuitId}/wip` | 公开 | - | `listWip()`（list wip） |

### Engagement - Guestbook, Collections, Social Cards & CW

#### CommunityCurationController（13 个端点）

> 源码：[CommunityCurationController.java](../src/main/java/com/fuzstar/backend/engagement/controller/CommunityCurationController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/curation/guestbook` | JWT 登录 | `@RateLimit` | Post a message on a user or fursona public guestbook |
| `GET` | `/api/v1/engagement/curation/guestbook` | 公开 | - | `listGuestbook()`（list guestbook） |
| `DELETE` | `/api/v1/engagement/curation/guestbook/{id}` | JWT 登录 | `@RateLimit` | `deleteGuestbook()`（delete guestbook） |
| `POST` | `/api/v1/engagement/curation/collections` | JWT 登录 | `@RateLimit` | Create a cross-author curated collection |
| `POST` | `/api/v1/engagement/curation/collections/{collectionId}/items` | JWT 登录 | `@RateLimit` | `addItem()`（add item） |
| `GET` | `/api/v1/engagement/curation/collections` | 公开 | - | `listCollections()`（list collections） |
| `GET` | `/api/v1/engagement/curation/collections/{collectionId}/items` | 公开 | - | `listItems()`（list items） |
| `POST` | `/api/v1/engagement/curation/social-cards` | JWT 登录 | `@RateLimit` | Publish an expiring social card to the exchange plaza |
| `GET` | `/api/v1/engagement/curation/social-cards` | 公开 | - | `listCards()`（list cards） |
| `PUT` | `/api/v1/engagement/curation/artworks/{artworkId}/cw` | JWT 登录 | `@RateLimit` | Set content warning / spoiler tags on an artwork |
| `GET` | `/api/v1/engagement/curation/artworks/{artworkId}/cw` | 公开 | - | `getWarnings()`（get warnings） |
| `PUT` | `/api/v1/engagement/curation/cw-preferences` | JWT 登录 | `@RateLimit` | `setPreference()`（set preference） |
| `GET` | `/api/v1/engagement/curation/cw-preferences` | 公开 | - | `listPreferences()`（list preferences） |

### Engagement - Polls, Photo Spots, Meetups & Reactions

#### CommunityInteractionController（9 个端点）

> 源码：[CommunityInteractionController.java](../src/main/java/com/fuzstar/backend/engagement/controller/CommunityInteractionController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/interactions/polls` | JWT 登录 | `@RateLimit` | Create a community interest poll |
| `POST` | `/api/v1/engagement/interactions/polls/{pollId}/vote` | JWT 登录 | `@RateLimit` | `vote()`（vote） |
| `GET` | `/api/v1/engagement/interactions/polls/{pollId}` | 公开 | - | `getPoll()`（get poll） |
| `POST` | `/api/v1/engagement/interactions/conventions/{conventionId}/photo-spots` | JWT 登录 | `@RateLimit` | `addPhotoSpot()`（add photo spot） |
| `GET` | `/api/v1/engagement/interactions/conventions/{conventionId}/photo-spots` | 公开 | - | `listPhotoSpots()`（list photo spots） |
| `POST` | `/api/v1/engagement/interactions/conventions/{conventionId}/meetups` | JWT 登录 | `@RateLimit` | `createMeetup()`（create meetup） |
| `GET` | `/api/v1/engagement/interactions/conventions/{conventionId}/meetups` | 公开 | - | `listMeetups()`（list meetups） |
| `POST` | `/api/v1/engagement/interactions/reactions/toggle` | JWT 登录 | `@RateLimit` | Toggle a community reaction (PAW, SPARKLE, CAMERA, HUG, HEART, FIRE) |
| `GET` | `/api/v1/engagement/interactions/reactions` | 公开 | - | `summarizeReactions()`（summarize reactions） |

### Fursonas & Fursuits

#### FursonaController（15 个端点）

> 源码：[FursonaController.java](../src/main/java/com/fuzstar/backend/fursona/controller/FursonaController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/fursonas` | JWT 登录 | `@RateLimit` | Create a fursona character dossier |
| `GET` | `/api/v1/fursonas/{id}` | 公开 | - | Get a fursona dossier by ID |
| `GET` | `/api/v1/fursonas` | 公开 | - | List public fursonas (chronological / species filter, no recommendation algorithm) |
| `POST` | `/api/v1/fursuits` | JWT 登录 | `@RateLimit` | Create a fursuit archive entry linked to a fursona |
| `GET` | `/api/v1/fursuits/{id}` | 公开 | - | `getFursuit()`（get fursuit） |
| `PUT` | `/api/v1/fursonas/{id}` | JWT 登录 | - | Update a fursona and automatically save previous version snapshot |
| `DELETE` | `/api/v1/fursonas/{id}` | JWT 登录 | - | `deleteFursona()`（delete fursona） |
| `GET` | `/api/v1/fursonas/{id}/revisions` | 公开 | - | List fursona revision history snapshots |
| `POST` | `/api/v1/fursonas/{id}/images` | JWT 登录 | `@RateLimit` | `addImage()`（add image） |
| `DELETE` | `/api/v1/fursonas/{id}/images/{imageId}` | JWT 登录 | - | `removeImage()`（remove image） |
| `POST` | `/api/v1/fursonas/{id}/relations` | JWT 登录 | `@RateLimit` | `createRelation()`（create relation） |
| `POST` | `/api/v1/fursonas/relations/{relationId}/review` | JWT 登录 | - | `reviewRelation()`（review relation） |
| `GET` | `/api/v1/fursonas/{id}/gallery` | 公开 | - | Aggregated fursona gallery (reference sheets + approved claimed artworks + relations) |
| `PUT` | `/api/v1/fursuits/{id}` | JWT 登录 | - | `updateFursuit()`（update fursuit） |
| `DELETE` | `/api/v1/fursuits/{id}` | JWT 登录 | - | `deleteFursuit()`（delete fursuit） |

### Fursuit Care & Outing Logs

#### FursuitLogController（2 个端点）

> 源码：[FursuitLogController.java](../src/main/java/com/fuzstar/backend/fursona/controller/FursuitLogController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/fursuits/{fursuitId}/logs` | JWT 登录 | `@RateLimit` | Add a CARE_PRIVATE (owner-only) or OUTING_PUBLIC fursuit log entry |
| `GET` | `/api/v1/fursuits/{fursuitId}/logs` | 公开 | - | List fursuit logs (CARE_PRIVATE logs are strictly hidden from non-owners) |

### Gallery & @Fursona Claims

#### ArtworkController（9 个端点）

> 源码：[ArtworkController.java](../src/main/java/com/fuzstar/backend/gallery/controller/ArtworkController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks` | JWT 登录 | `@RateLimit` | Publish artwork/fursuit photo/con photo (enforces human-created declaration, multi-media & @fursona claims) |
| `GET` | `/api/v1/artworks/{id}` | 公开 | - | Get artwork detail with ordered media IDs and approved fursona tags |
| `PUT` | `/api/v1/artworks/{id}` | JWT 登录 | - | `update()`（update） |
| `DELETE` | `/api/v1/artworks/{id}` | JWT 登录 | - | `delete()`（delete） |
| `GET` | `/api/v1/artworks` | 公开 | - | Cursor-paginated public artworks feed (chronological, no personalized algorithm) |
| `POST` | `/api/v1/artworks/claims/{claimId}/review` | JWT 登录 | - | Fursona owner approves or rejects an @fursona tag claim |
| `GET` | `/api/v1/artworks/drafts` | JWT 登录 | - | List current user's draft and scheduled artworks |
| `POST` | `/api/v1/artworks/{id}/publish` | JWT 登录 | - | Publish a draft or scheduled artwork immediately |
| `PUT` | `/api/v1/artworks/{id}/comments-settings` | JWT 登录 | - | Toggle comments on/off or pin a comment on an artwork |

### Identity, Privacy & Blocks

#### IdentityController（11 个端点）

> 源码：[IdentityController.java](../src/main/java/com/fuzstar/backend/identity/IdentityController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/me` | JWT 登录 | - | `me()`（me） |
| `GET` | `/api/v1/users/{username}/profile` | 公开 | - | Get public user profile (enforces privacy settings, birthday visibility, and bilateral block isolation) |
| `PUT` | `/api/v1/users/me` | JWT 登录 | - | Update profile (validates creatorRoles, interestTags, primaryFursonaId, and externalLinks whitelist) |
| `GET` | `/api/v1/users/me/notification-preferences` | JWT 登录 | - | Get current user's customizable notification preferences |
| `PUT` | `/api/v1/users/me/notification-preferences` | JWT 登录 | - | Update current user's customizable notification preferences |
| `GET` | `/api/v1/users/me/privacy` | JWT 登录 | - | `getPrivacy()`（get privacy） |
| `PUT` | `/api/v1/users/me/privacy` | JWT 登录 | - | `updatePrivacy()`（update privacy） |
| `POST` | `/api/v1/blocks/{targetUserId}` | JWT 登录 | - | Block a user (bilateral hard isolation) |
| `DELETE` | `/api/v1/blocks/{targetUserId}` | JWT 登录 | - | `unblock()`（unblock） |
| `GET` | `/api/v1/blocks` | JWT 登录 | - | `listBlocks()`（list blocks） |
| `POST` | `/api/v1/admin/invite-codes` | ROLE_ADMIN | - | Generate an invite code |

### Media (RustFS S3)

#### MediaController（2 个端点）

> 源码：[MediaController.java](../src/main/java/com/fuzstar/backend/media/controller/MediaController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/media/upload` | JWT 登录 | `@RateLimit` | Upload image (forces EXIF/GPS strip, optional tiled watermark, private RustFS bucket) |
| `GET` | `/api/v1/media/{mediaId}/urls` | JWT 登录 | - | Get short-lived presigned display & thumbnail URLs |

### Media Perceptual Hash Anti-Theft & Blocklist

#### MediaHashAdminController（4 个端点）

> 源码：[MediaHashAdminController.java](../src/main/java/com/fuzstar/backend/media/controller/MediaHashAdminController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/media-hashes/blocked` | ROLE_ADMIN / ROLE_MODERATOR | - | `listBlocked()`（list blocked） |
| `POST` | `/api/v1/admin/media-hashes/blocked` | ROLE_ADMIN / ROLE_MODERATOR | - | Add a 16-hex perceptual dHash to the image blocklist |
| `DELETE` | `/api/v1/admin/media-hashes/blocked/{id}` | ROLE_ADMIN / ROLE_MODERATOR | - | `deleteBlocked()`（delete blocked） |
| `GET` | `/api/v1/admin/media/similar` | ROLE_ADMIN / ROLE_MODERATOR | - | Find uploaded images within Hamming distance threshold of a given dHash |

### MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes

#### MfaController（7 个端点）

> 源码：[MfaController.java](../src/main/java/com/fuzstar/backend/security/mfa/MfaController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/mfa/status` | JWT 登录 | - | `status()`（status） |
| `POST` | `/api/v1/auth/mfa/totp/setup` | JWT 登录 | `@RateLimit` | Generate a new TOTP secret and otpauth:// URI |
| `POST` | `/api/v1/auth/mfa/totp/enable` | JWT 登录 | `@RateLimit` | Verify TOTP code, enable 2FA, and issue 25-character emergency recovery codes |
| `POST` | `/api/v1/auth/mfa/totp/disable` | JWT 登录 | `@RateLimit` | Disable TOTP 2FA using a TOTP code or 25-character emergency recovery code |
| `POST` | `/api/v1/auth/recovery-codes/regenerate` | JWT 登录 | `@RateLimit` | Generate a fresh batch of 25-character emergency recovery codes (supports step-up verification) |
| `GET` | `/api/v1/auth/recovery-codes/status` | JWT 登录 | - | Get unused count and masked hints for emergency recovery codes |
| `POST` | `/api/v1/auth/recovery-codes/verify` | JWT 登录 | `@RateLimit` | Verify and consume a single-use 25-character emergency recovery code |

### Moderation, Tasks, Sensitive Words & Audit

#### ModerationController（9 个端点）

> 源码：[ModerationController.java](../src/main/java/com/fuzstar/backend/moderation/controller/ModerationController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/reports` | JWT 登录 | `@RateLimit` | Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM) |
| `GET` | `/api/v1/admin/reports` | ROLE_ADMIN / ROLE_MODERATOR | - | `listReports()`（list reports） |
| `POST` | `/api/v1/admin/reports/{id}/handle` | ROLE_ADMIN / ROLE_MODERATOR | - | `handleReport()`（handle report） |
| `GET` | `/api/v1/admin/moderation/tasks` | ROLE_ADMIN / ROLE_MODERATOR | - | List moderation tasks queue (PENDING / APPROVED / REJECTED) |
| `POST` | `/api/v1/admin/moderation/tasks/{id}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | Approve or reject a moderation task and update target entity status |
| `GET` | `/api/v1/admin/sensitive-words` | ROLE_ADMIN / ROLE_MODERATOR | - | `listSensitiveWords()`（list sensitive words） |
| `POST` | `/api/v1/admin/sensitive-words` | ROLE_ADMIN | - | Add a dynamic sensitive word and reload in-memory cache immediately |
| `DELETE` | `/api/v1/admin/sensitive-words/{id}` | ROLE_ADMIN | - | `deleteSensitiveWord()`（delete sensitive word） |
| `GET` | `/api/v1/admin/audit-logs` | ROLE_ADMIN | - | List recent security and governance audit logs |

### Muted Tags & Keywords

#### MutedFilterController（3 个端点）

> 源码：[MutedFilterController.java](../src/main/java/com/fuzstar/backend/social/controller/MutedFilterController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/me/muted-filters` | JWT 登录 | - | `list()`（list） |
| `POST` | `/api/v1/users/me/muted-filters` | JWT 登录 | - | Add a muted TAG or KEYWORD filter for personal feed filtering |
| `DELETE` | `/api/v1/users/me/muted-filters/{id}` | JWT 登录 | - | `delete()`（delete） |

### Notifications

#### NotificationController（5 个端点）

> 源码：[NotificationController.java](../src/main/java/com/fuzstar/backend/social/controller/NotificationController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/notifications/stream` | JWT 登录 | `@RateLimit` | Subscribe to real-time notification SSE stream |
| `GET` | `/api/v1/notifications` | JWT 登录 | - | List notifications for current user |
| `GET` | `/api/v1/notifications/unread-count` | JWT 登录 | - | `unreadCount()`（unread count） |
| `POST` | `/api/v1/notifications/{id}/read` | JWT 登录 | `@RateLimit` | `markRead()`（mark read） |
| `POST` | `/api/v1/notifications/read-all` | JWT 登录 | `@RateLimit` | `markAllRead()`（mark all read） |

### OAuth 2.1 / OIDC Client Admin

#### OidcClientAdminController（2 个端点）

> 源码：[OidcClientAdminController.java](../src/main/java/com/fuzstar/backend/security/idp/OidcClientAdminController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/oidc/clients` | ROLE_ADMIN | - | Register an OAuth 2.1 + OIDC client (strictly enforces PKCE and exact redirect URIs) |
| `GET` | `/api/v1/admin/oidc/clients/{clientId}` | ROLE_ADMIN | - | `get()`（get） |

### Open Platform Public API (X-API-Key)

#### OpenApiController（4 个端点）

> 源码：[OpenApiController.java](../src/main/java/com/fuzstar/backend/developer/controller/OpenApiController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/open/v1/health` | Open API (`X-API-Key`) | - | `health()`（health） |
| `GET` | `/api/open/v1/artworks` | Open API (`X-API-Key`) | - | List public published artworks (requires X-API-Key with read:artworks) |
| `GET` | `/api/open/v1/fursonas/{id}` | Open API (`X-API-Key`) | - | Get a public fursona profile (requires X-API-Key with read:fursonas) |
| `GET` | `/api/open/v1/conventions` | Open API (`X-API-Key`) | - | List public convention wiki entries (requires X-API-Key with read:conventions) |

### Ops & Security Alert Webhooks

#### OpsWebhookController（3 个端点）

> 源码：[OpsWebhookController.java](../src/main/java/com/fuzstar/backend/ops/controller/OpsWebhookController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/webhooks` | ROLE_ADMIN | - | `list()`（list） |
| `POST` | `/api/v1/admin/webhooks` | ROLE_ADMIN | - | `create()`（create） |
| `DELETE` | `/api/v1/admin/webhooks/{id}` | ROLE_ADMIN | - | `delete()`（delete） |

### Passkey / WebAuthn (FIDO2)

#### WebAuthnController（6 个端点）

> 源码：[WebAuthnController.java](../src/main/java/com/fuzstar/backend/security/webauthn/WebAuthnController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/passkeys` | JWT 登录 | - | `list()`（list） |
| `DELETE` | `/api/v1/auth/passkeys/{id}` | JWT 登录 | - | `delete()`（delete） |
| `POST` | `/api/v1/auth/passkeys/register/options` | JWT 登录 | - | Issue WebAuthn registration challenge & RP metadata |
| `POST` | `/api/v1/auth/passkeys/register/verify` | JWT 登录 | - | Verify challenge and bind a Passkey/FIDO2 public key |
| `POST` | `/api/v1/auth/passkeys/login/options` | 公开 | IP | Issue WebAuthn passwordless login challenge |
| `POST` | `/api/v1/auth/passkeys/login/verify` | 公开 | IP | Verify signed WebAuthn assertion and issue session tokens |

### Penalties & Unban

#### PenaltyController（9 个端点）

> 源码：[PenaltyController.java](../src/main/java/com/fuzstar/backend/penalty/PenaltyController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/penalties/me` | JWT 登录 | - | List my penalties |
| `GET` | `/api/v1/penalties/pledge-template` | 公开 | - | Get current compliance pledge template for PLEDGE unban |
| `POST` | `/api/v1/penalties/{id}/unban/verify` | JWT 登录 | `@RateLimit` | Unban via Email OTP verification |
| `POST` | `/api/v1/penalties/{id}/unban/password-reset` | JWT 登录 | `@RateLimit` | Unban via Email OTP + password reset |
| `POST` | `/api/v1/penalties/{id}/unban/pledge` | JWT 登录 | `@RateLimit` | Unban by signing compliance pledge |
| `POST` | `/api/v1/penalties/{id}/appeals` | JWT 登录 | `@RateLimit` | Submit appeal against a penalty |
| `POST` | `/api/v1/admin/penalties` | ROLE_ADMIN / ROLE_MODERATOR | - | Issue a penalty (BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION) |
| `POST` | `/api/v1/admin/penalties/{id}/lift` | ROLE_ADMIN | - | Manually lift a penalty |
| `POST` | `/api/v1/admin/penalties/appeals/{appealId}/review` | ROLE_ADMIN / ROLE_MODERATOR | - | Approve or reject a penalty appeal |

### Personal Data Export (PIPL Compliance)

#### DataExportController（1 个端点）

> 源码：[DataExportController.java](../src/main/java/com/fuzstar/backend/identity/DataExportController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/account/data-export` | JWT 登录 | `@RateLimit` | Export current user's personal data archive (JSON; excludes password/phone hashes) |

### Phone Binding SPI (Stores Hash Only)

#### PhoneVerificationController（2 个端点）

> 源码：[PhoneVerificationController.java](../src/main/java/com/fuzstar/backend/identity/sms/PhoneVerificationController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/users/me/phone/send-otp` | JWT 登录 | `@RateLimit` | Send SMS binding OTP via configured identity.sms.provider |
| `POST` | `/api/v1/users/me/phone/bind` | JWT 登录 | `@RateLimit` | Verify SMS OTP and bind phone_hash only (no plaintext phone stored) |

### Profile Showcase & Fursona Alternate Forms

#### ProfileAndFormsController（4 个端点）

> 源码：[ProfileAndFormsController.java](../src/main/java/com/fuzstar/backend/platform/controller/ProfileAndFormsController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/profile-showcase/fursonas/{fursonaId}/forms` | JWT 登录 | `@RateLimit` | Add an alternate form / outfit tab to a fursona |
| `GET` | `/api/v1/profile-showcase/fursonas/{fursonaId}/forms` | 公开 | - | `listForms()`（list forms） |
| `PUT` | `/api/v1/profile-showcase/me` | JWT 登录 | `@RateLimit` | Update current user's profile showcase (pinned artworks, badges, accent color) |
| `GET` | `/api/v1/profile-showcase/users/{userId}` | 公开 | - | `getShowcase()`（get showcase） |

### Public Bootstrap Capabilities

#### BootstrapCapabilitiesController（1 个端点）

> 源码：[BootstrapCapabilitiesController.java](../src/main/java/com/fuzstar/backend/configcenter/BootstrapCapabilitiesController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/bootstrap` | 公开 | - | Aggregated first-load bootstrap payload for React SPA (15s cache) |

### Read-Only RSS Feeds

#### RssFeedController（2 个端点）

> 源码：[RssFeedController.java](../src/main/java/com/fuzstar/backend/community/controller/RssFeedController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/rss/artworks` | 公开 | - | RSS 2.0 feed of latest public approved artworks |
| `GET` | `/api/v1/rss/users/{username}` | 公开 | - | RSS 2.0 feed for a creator's public artworks |

### Search (Postgres + Reserved Elasticsearch SPI)

#### SearchController（1 个端点）

> 源码：[SearchController.java](../src/main/java/com/fuzstar/backend/search/SearchController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/search` | 公开 | `@RateLimit` | Search fursonas, artworks, and pure-info conventions (provider controlled by search.provider) |

### Search - Faceted & Trending Tags

#### FacetedSearchController（2 个端点）

> 源码：[FacetedSearchController.java](../src/main/java/com/fuzstar/backend/platform/controller/FacetedSearchController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/search/trending-tags` | 公开 | - | Pure count-based trending public tags (no opaque recommendation algorithm) |
| `GET` | `/api/v1/search/faceted` | 公开 | - | Multi-filter chronological search by kind, tag, and keyword |

### Share Cards (Aggregated Payload for React Rendering)

#### ShareCardController（2 个端点）

> 源码：[ShareCardController.java](../src/main/java/com/fuzstar/backend/card/ShareCardController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/{username}/card` | 公开 | - | Aggregated social introduction card (扩列名片) payload |
| `GET` | `/api/v1/fursonas/{id}/card` | 公开 | - | Aggregated fursona reference share card payload |

### Share Cards - oEmbed & OpenGraph

#### OEmbedShareController（2 个端点）

> 源码：[OEmbedShareController.java](../src/main/java/com/fuzstar/backend/platform/controller/OEmbedShareController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/oembed` | 公开 | - | Return oEmbed metadata for QQ/Discord/Telegram/Bluesky link previews |
| `GET` | `/api/v1/share/og/{type}/{id}` | JWT 登录 | - | `og()`（og） |

### Social (Light Public Interactions - No DM)

#### SocialController（10 个端点）

> 源码：[SocialController.java](../src/main/java/com/fuzstar/backend/social/controller/SocialController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/social/follows/{targetUserId}` | JWT 登录 | `@RateLimit` | `follow()`（follow） |
| `DELETE` | `/api/v1/social/follows/{targetUserId}` | JWT 登录 | - | `unfollow()`（unfollow） |
| `POST` | `/api/v1/social/artworks/{artworkId}/like` | JWT 登录 | `@RateLimit` | `like()`（like） |
| `DELETE` | `/api/v1/social/artworks/{artworkId}/like` | JWT 登录 | - | `unlike()`（unlike） |
| `POST` | `/api/v1/social/artworks/{artworkId}/bookmark` | JWT 登录 | `@RateLimit` | `bookmark()`（bookmark） |
| `DELETE` | `/api/v1/social/artworks/{artworkId}/bookmark` | JWT 登录 | - | `unbookmark()`（unbookmark） |
| `GET` | `/api/v1/social/bookmarks` | JWT 登录 | - | List current user's bookmarked artworks |
| `POST` | `/api/v1/social/artworks/{artworkId}/comments` | JWT 登录 | `@RateLimit` | Post a comment on an artwork |
| `DELETE` | `/api/v1/social/comments/{commentId}` | JWT 登录 | - | `deleteComment()`（delete comment） |
| `GET` | `/api/v1/social/artworks/{artworkId}/comments` | JWT 登录 | - | `listComments()`（list comments） |

### Species Taxonomy & Tag Aliases

#### TaxonomyController（5 个端点）

> 源码：[TaxonomyController.java](../src/main/java/com/fuzstar/backend/taxonomy/controller/TaxonomyController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/taxonomy/species` | 公开 | - | List enabled species taxonomy tree nodes |
| `POST` | `/api/v1/admin/taxonomy/species` | ROLE_ADMIN | - | Create a species taxonomy node |
| `GET` | `/api/v1/taxonomy/tag-aliases` | 公开 | - | List configured tag synonym/alias mappings |
| `POST` | `/api/v1/admin/taxonomy/tag-aliases` | ROLE_ADMIN / ROLE_MODERATOR | - | Create or update a tag alias mapping |
| `POST` | `/api/v1/taxonomy/normalize` | JWT 登录 | `@RateLimit` | Normalize tag list via configured aliases |

### User Growth, Levels & Points

#### GrowthController（7 个端点）

> 源码：[GrowthController.java](../src/main/java/com/fuzstar/backend/growth/controller/GrowthController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/growth/me` | JWT 登录 | - | `me()`（me） |
| `POST` | `/api/v1/growth/checkin` | JWT 登录 | `@RateLimit` | Perform daily check-in to earn configurable XP, points, and streak bonus |
| `GET` | `/api/v1/growth/me/ledger` | JWT 登录 | - | `ledger()`（ledger） |
| `GET` | `/api/v1/growth/levels` | 公开 | - | `levels()`（levels） |
| `GET` | `/api/v1/growth/leaderboard` | 公开 | - | `leaderboard()`（leaderboard） |
| `PUT` | `/api/v1/growth/admin/levels/{levelNo}` | ROLE_ADMIN | - | Dynamically configure a growth level threshold, title, badge, and perks |
| `DELETE` | `/api/v1/growth/admin/levels/{levelNo}` | ROLE_ADMIN | - | Delete a custom growth level configuration (level 1 cannot be deleted) |

### Worlds (Lore Universes)

#### WorldController（5 个端点）

> 源码：[WorldController.java](../src/main/java/com/fuzstar/backend/world/controller/WorldController.java)

| 方法 | 路径 | 鉴权 / 角色 | 限流 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/worlds` | JWT 登录 | - | Create a lore world / universe |
| `GET` | `/api/v1/worlds` | 公开 | - | `list()`（list） |
| `GET` | `/api/v1/worlds/{slug}` | 公开 | - | `detail()`（detail） |
| `POST` | `/api/v1/worlds/{worldId}/fursonas` | JWT 登录 | - | `addFursona()`（add fursona） |
| `POST` | `/api/v1/worlds/members/{memberId}/review` | JWT 登录 | - | `reviewMember()`（review member） |
