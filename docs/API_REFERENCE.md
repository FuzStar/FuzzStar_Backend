# FuzzStar 后端全量 API 参考文档

> 本文档由 `node scripts/generate-api-docs.mjs` 自动扫描源码控制器注解生成，覆盖当前全部业务接口（**Flyway V1–V24**）。
> 每次新增/修改控制器后，请重新运行 `node scripts/generate-api-docs.mjs` 保持同步。
>
> 相关专题指南：
> - 人 + AI 接手文档：[HANDOVER.md](./HANDOVER.md)
> - 前端对接指南：[FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md)
> - 开放平台与 OAuth 2.1 指南：[OPEN_PLATFORM_GUIDE.md](./OPEN_PLATFORM_GUIDE.md)
> - 在线 OpenAPI / Swagger UI（仅 `dev` profile 默认开启）：`/swagger-ui.html`、`/v3/api-docs`

- **控制器总数**：`92`
- **业务端点总数**：`519`
- **模块分组数（`@Tag`）**：`91`
- **技术栈**：Java 21 · Spring Boot 4.2.0 · Spring Security 7.0 · OAuth 2.1 / OIDC · PostgreSQL 17 · Redis 7 · Flyway V1–V24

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
  "timestamp": "2026-12-28T10:00:00Z"
}
```

### 1.2 认证与请求头

| 请求头 | 说明 |
| :--- | :--- |
| `Authorization: Bearer <JWT>` | 标准用户 / 管理员会话令牌（由 `/api/v1/auth/login` 或 OAuth 2.1 `/oauth2/token` 签发） |
| `Authorization: DPoP <JWT>` + `DPoP: <proof>` | RFC 9449 Sender-Constrained 令牌方案（受 `auth.dpop.mode` 控制：`OPTIONAL` / `REQUIRED`） |
| `X-API-Key: <key>` | 开放平台接口（`/api/open/v1/**`）调用凭证，由开发者中心签发 |
| `Idempotency-Key: <uuid>` | 可选幂等键，用于防重复提交写操作 |
| `X-Trace-Id: <id>` | 可选链路追踪 ID，服务端原样透传并返回 |
| `X-RateLimit-Limit` / `X-RateLimit-Remaining` | 开放平台 API Key 限流响应头 |
| `X-FuzzStar-Signature` / `X-FuzzStar-Signature-Alg` | 响应 / Webhook 签名相关暴露头 |
| `DPoP-Nonce` | 服务端暴露的 DPoP Nonce 响应头 |

> **鉴权说明**：表格中的「公开 / JWT 登录 / ROLE_* / X-API-Key」综合了 `@PreAuthorize` 与 `SecurityConfig.java` 的过滤链规则。标为「公开」的接口仍可在携带有效 JWT 时识别当前用户上下文。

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
| `ACCOUNT_MEMORIALIZED` | `FORBIDDEN` | Account has been memorialized |
| `PENALTY_IRREVOCABLE` | `FORBIDDEN` | This penalty is irrevocable |
| `PENALTY_METHOD_NOT_ALLOWED` | `BAD_REQUEST` | Unban method not allowed for this penalty |
| `DISCLAIMER_NOT_ACCEPTED` | `BAD_REQUEST` | Current disclaimer version must be accepted |
| `INVITE_CODE_REQUIRED` | `BAD_REQUEST` | Invite code is required |
| `INVITE_CODE_INVALID` | `BAD_REQUEST` | Invite code is invalid or exhausted |
| `HUMAN_DECLARATION_REQUIRED` | `BAD_REQUEST` | Human-created (non-AI) declaration is required |
| `CONTENT_BLOCKED` | `UNPROCESSABLE_CONTENT` | Content rejected by safety policy |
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
| `GET/POST` | `/oauth2/authorize` | 已登录 | OAuth 2.1 授权端点（强制 PKCE） |
| `POST` | `/oauth2/token` | Client 认证 | OAuth 2.1 令牌签发 / 刷新端点 |
| `POST` | `/oauth2/revoke` | Client 认证 | OAuth 2.1 令牌吊销端点 |
| `POST` | `/oauth2/introspect` | Client 认证 | OAuth 2.1 令牌自省端点 |
| `GET/POST` | `/userinfo` | Bearer Token | OIDC UserInfo 端点 |
| `GET` | `/v3/api-docs` | 公开（仅 `dev` 默认开启） | SpringDoc OpenAPI 3 JSON 描述 |
| `GET` | `/swagger-ui.html` | 公开（仅 `dev` 默认开启） | Swagger UI 交互文档 |
| `GET` | `/actuator/health` | 公开 | 健康检查探针（Liveness / Readiness） |

## 4. 模块目录

| 模块（`@Tag`） | 控制器数 | 端点数 | 代表前缀 |
| :--- | :---: | :---: | :--- |
| [Account Deletion](#account-deletion) | 1 | 3 | `/api/v1/account/deletion` |
| [Admin - 360 Diagnostics & Sensitive Word Dry-Run](#admin---360-diagnostics-sensitive-word-dry-run) | 1 | 3 | `/api/v1/admin/ops` |
| [Admin - Bulk Cleanup Console (Anti-Spam Purge)](#admin---bulk-cleanup-console-anti-spam-purge) | 1 | 1 | `/api/v1/admin/ops` |
| [Admin - Custom Roles & Permissions (RBAC)](#admin---custom-roles-permissions-rbac) | 1 | 9 | `/api/v1/admin/roles` |
| [Admin - Dynamic Mail Config & Custom Templates](#admin---dynamic-mail-config-custom-templates) | 1 | 8 | `/api/v1/admin/mail` |
| [Admin - Forum Boards, Moderators & Trust Levels](#admin---forum-boards-moderators-trust-levels) | 1 | 6 | `/api/v1/admin/forum` |
| [Admin - Four-Eyes Dual Approval](#admin---four-eyes-dual-approval) | 1 | 4 | `/api/v1/admin/approvals` |
| [Admin - Moderation Ticket Notes & Action Templates](#admin---moderation-ticket-notes-action-templates) | 1 | 4 | `/api/v1/admin/moderation` |
| [Admin - Multi-Provider SMS Configuration](#admin---multi-provider-sms-configuration) | 1 | 3 | `/api/v1/admin/sms` |
| [Admin - Risk Engine Rules, Entity Lists & Events](#admin---risk-engine-rules-entity-lists-events) | 1 | 4 | `/api/v1/admin/risk` |
| [Admin - Transactional Outbox & Pluggable MQ](#admin---transactional-outbox-pluggable-mq) | 1 | 3 | `/api/v1/admin/outbox` |
| [Admin Governance Analytics](#admin-governance-analytics) | 1 | 1 | `/api/v1/admin/analytics` |
| [Albums (Photographer Collections)](#albums-photographer-collections) | 1 | 6 | `/api/v1/albums`, `/api/v1/albums/{id}` |
| [Artwork Co-Authors (Multi-Creator Collaboration)](#artwork-co-authors-multi-creator-collaboration) | 1 | 3 | `/api/v1/artworks/{artworkId}`, `/api/v1/artworks/collab-credits` |
| [AuditController](#auditcontroller) | 1 | 3 | `/api/v1/admin/audit` |
| [Auth - QR Code Login](#auth---qr-code-login) | 1 | 7 | `/api/v1/auth/qr` |
| [Auth & Sessions](#auth-sessions) | 2 | 15 | `/api/v1/auth/otp`, `/api/v1/auth/register` |
| [Batch Gallery & Album Import](#batch-gallery-album-import) | 1 | 1 | `/api/v1/artworks/batch-import` |
| [City Maps](#city-maps) | 1 | 5 | `/api/v1/conventions/map`, `/api/v1/community/map` |
| [Community Engagement (Following Feed, Co-Authors, Badges, Announcements)](#community-engagement-following-feed-co-authors-badges-announcements) | 1 | 13 | `/api/v1/feed/following`, `/api/v1/artworks/{artworkId}` |
| [Community Guidelines Versioning](#community-guidelines-versioning) | 1 | 3 | `/api/v1/guidelines/current`, `/api/v1/guidelines/{version}` |
| [Community Prompts (Non-Commercial Theme Events)](#community-prompts-non-commercial-theme-events) | 1 | 3 | `/api/v1/prompts`, `/api/v1/prompts/{slug}` |
| [Compliance - Copyright Takedown](#compliance---copyright-takedown) | 1 | 5 | `/api/v1/compliance/copyright` |
| [Compliance - Legal Consent](#compliance---legal-consent) | 1 | 6 | `/api/v1/compliance/legal` |
| [Compliance - Minor Protection](#compliance---minor-protection) | 1 | 5 | `/api/v1/compliance/minor` |
| [Compliance - Transparency Report](#compliance---transparency-report) | 1 | 1 | `/api/v1/compliance/transparency-report` |
| [Content Moderation Appeals](#content-moderation-appeals) | 1 | 4 | `/api/v1/appeals/content`, `/api/v1/admin/appeals` |
| [Content Warnings (CW), Series Collections & Relationship Tiers](#content-warnings-cw-series-collections-relationship-tiers) | 1 | 7 | `/api/v1/content-warnings`, `/api/v1/content-warnings/{targetType}` |
| [Convention Schedules (Pure Wiki) & Yearly Recap](#convention-schedules-pure-wiki-yearly-recap) | 1 | 6 | `/api/v1/conventions/{conventionId}`, `/api/v1/admin/conventions` |
| [Conventions - Community Submissions & Organizer Claims](#conventions---community-submissions-organizer-claims) | 1 | 6 | `/api/v1/conventions/community` |
| [Conventions (Pure-Info Wiki - No Ticketing)](#conventions-pure-info-wiki---no-ticketing) | 1 | 7 | `/api/v1/conventions`, `/api/v1/conventions/{slug}` |
| [Creator / Maker Schedule & Queue Board (Display-Only)](#creator-maker-schedule-queue-board-display-only) | 1 | 7 | `/api/v1/creators/schedules` |
| [Creator Insights Dashboard](#creator-insights-dashboard) | 1 | 1 | `/api/v1/creators/insights` |
| [Creator Tools (Commission Boards, Photo Claims, Social Bindings)](#creator-tools-commission-boards-photo-claims-social-bindings) | 1 | 13 | `/api/v1/creators/boards`, `/api/v1/creators/photo-claims` |
| [Creator Verification Center](#creator-verification-center) | 1 | 6 | `/api/v1/verification/creators` |
| [Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)](#culture-features-fursuit-tagging-ref-hotspots-creator-directory) | 1 | 8 | `/api/v1/artworks/{artworkId}`, `/api/v1/artworks/fursuit-tags` |
| [Developer Center & OAuth 2.1 Self-Service](#developer-center-oauth-21-self-service) | 1 | 9 | `/api/v1/developer/oauth2`, `/api/v1/developer/apps` |
| [Device & Session Security](#device-session-security) | 1 | 2 | `/api/v1/auth/devices` |
| [Direct Messages (Restricted Icebreaker 1v1)](#direct-messages-restricted-icebreaker-1v1) | 1 | 8 | `/api/v1/dm/leads`, `/api/v1/dm/conversations` |
| [Direct Messages Enhancements (SSE & Internal Cards)](#direct-messages-enhancements-sse-internal-cards) | 1 | 2 | `/api/v1/dm/stream`, `/api/v1/dm/capabilities` |
| [Dynamic Config](#dynamic-config) | 1 | 3 | `/api/v1/configs/public`, `/api/v1/admin/configs` |
| [Ecosystem - Clubs & Free Art Exchange](#ecosystem---clubs-free-art-exchange) | 1 | 8 | `/api/v1/ecosystem/clubs` |
| [Ecosystem - Palettes, Fursuit Care & Convention Checklists](#ecosystem---palettes-fursuit-care-convention-checklists) | 1 | 9 | `/api/v1/ecosystem/culture` |
| [Ecosystem - Provenance & i18n Translations](#ecosystem---provenance-i18n-translations) | 1 | 4 | `/api/v1/ecosystem/provenance`, `/api/v1/ecosystem/i18n` |
| [eKYC Strong Identity Verification (Tencent Cloud)](#ekyc-strong-identity-verification-tencent-cloud) | 1 | 4 | `/api/v1/kyc/capabilities`, `/api/v1/kyc/me` |
| [Engagement - Fursona & Fursuit Culture](#engagement---fursona-fursuit-culture) | 1 | 12 | `/api/v1/engagement/culture` |
| [Engagement - Guestbook, Collections, Social Cards & CW](#engagement---guestbook-collections-social-cards-cw) | 1 | 13 | `/api/v1/engagement/curation` |
| [Engagement - Polls, Photo Spots, Meetups & Reactions](#engagement---polls-photo-spots-meetups-reactions) | 1 | 9 | `/api/v1/engagement/interactions` |
| [Fandom Deep Logic (OC Rules/Relations & Photo Tag Disputes)](#fandom-deep-logic-oc-rulesrelations-photo-tag-disputes) | 1 | 6 | `/api/v1/fursonas/{fursonaId}`, `/api/v1/artworks/{artworkId}` |
| [Forum (Boards, Topics, Posts, Trust & Wiki)](#forum-boards-topics-posts-trust-wiki) | 1 | 40 | `/api/v1/forum/boards`, `/api/v1/forum/topics` |
| [Forum Enhancements (Drafts, Edit Locks, Revisions, Subscriptions)](#forum-enhancements-drafts-edit-locks-revisions-subscriptions) | 1 | 9 | `/api/v1/forum/v2` |
| [Friend Map Admin](#friend-map-admin) | 1 | 1 | `/api/v1/admin/community` |
| [Friend Plaza & Matching](#friend-plaza-matching) | 1 | 3 | `/api/v1/community/map` |
| [Fursona OC Ownership Transfer & Provenance Chain](#fursona-oc-ownership-transfer-provenance-chain) | 1 | 3 | `/api/v1/fursonas/{fursonaId}`, `/api/v1/fursonas/transfers` |
| [Fursonas & Fursuits](#fursonas-fursuits) | 1 | 15 | `/api/v1/fursonas`, `/api/v1/fursonas/{id}` |
| [Fursuit Care & Outing Logs](#fursuit-care-outing-logs) | 1 | 2 | `/api/v1/fursuits/{fursuitId}` |
| [Gallery & @Fursona Claims](#gallery-fursona-claims) | 1 | 9 | `/api/v1/artworks`, `/api/v1/artworks/{id}` |
| [Identity, Privacy & Blocks](#identity-privacy-blocks) | 1 | 11 | `/api/v1/users/me`, `/api/v1/users/{username}` |
| [Media (RustFS S3)](#media-rustfs-s3) | 1 | 5 | `/api/v1/media/upload`, `/api/v1/media/upload-clip` |
| [Media Perceptual Hash Anti-Theft & Blocklist](#media-perceptual-hash-anti-theft-blocklist) | 1 | 4 | `/api/v1/admin/media-hashes`, `/api/v1/admin/media` |
| [Memorial Accounts](#memorial-accounts) | 1 | 5 | `/api/v1/memorials/{username}`, `/api/v1/memorials/requests` |
| [Memorial Accounts Phase 2 (Legacy Contacts, Tributes, Featured)](#memorial-accounts-phase-2-legacy-contacts-tributes-featured) | 1 | 8 | `/api/v1/memorials/legacy-contacts`, `/api/v1/memorials/{memorialUserId}` |
| [MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes](#mfa-totp-2fa-25-char-emergency-recovery-codes) | 1 | 7 | `/api/v1/auth/mfa`, `/api/v1/auth/recovery-codes` |
| [Moderation, Tasks, Sensitive Words & Audit](#moderation-tasks-sensitive-words-audit) | 1 | 10 | `/api/v1/reports`, `/api/v1/admin/reports` |
| [Muted Tags & Keywords](#muted-tags-keywords) | 1 | 3 | `/api/v1/users/me` |
| [Notification Channel Preferences & DND Quiet Hours](#notification-channel-preferences-dnd-quiet-hours) | 1 | 2 | `/api/v1/notifications/preferences` |
| [Notifications](#notifications) | 1 | 5 | `/api/v1/notifications/stream`, `/api/v1/notifications` |
| [OAuth 2.1 / OIDC Client Admin](#oauth-21-oidc-client-admin) | 1 | 2 | `/api/v1/admin/oidc` |
| [Open Group Chat (SSE + WebSocket Dual Transport)](#open-group-chat-sse-websocket-dual-transport) | 1 | 13 | `/api/v1/chat/capabilities`, `/api/v1/chat/rooms` |
| [Open Platform Public API (X-API-Key)](#open-platform-public-api-x-api-key) | 1 | 4 | `/api/open/v1/health`, `/api/open/v1/artworks` |
| [Ops & Security Alert Webhooks](#ops-security-alert-webhooks) | 1 | 3 | `/api/v1/admin/webhooks` |
| [Passkey / WebAuthn (FIDO2)](#passkey-webauthn-fido2) | 1 | 6 | `/api/v1/auth/passkeys` |
| [Penalties & Unban](#penalties-unban) | 1 | 9 | `/api/v1/penalties/me`, `/api/v1/penalties/pledge-template` |
| [Personal Data Export (PIPL Compliance)](#personal-data-export-pipl-compliance) | 1 | 3 | `/api/v1/account/data-export` |
| [Phone Binding SPI (Stores Hash Only)](#phone-binding-spi-stores-hash-only) | 1 | 2 | `/api/v1/users/me` |
| [Pluggable Recommendation Engine SPI](#pluggable-recommendation-engine-spi) | 1 | 4 | `/api/v1/feed/recommendations` |
| [Profile Showcase & Fursona Alternate Forms](#profile-showcase-fursona-alternate-forms) | 1 | 4 | `/api/v1/profile-showcase/fursonas`, `/api/v1/profile-showcase/me` |
| [Public Bootstrap Capabilities](#public-bootstrap-capabilities) | 1 | 1 | `/api/v1/bootstrap` |
| [Read-Only RSS Feeds](#read-only-rss-feeds) | 1 | 2 | `/api/v1/rss/artworks`, `/api/v1/rss/users` |
| [Reputation Ladder & Reporter Credibility](#reputation-ladder-reporter-credibility) | 1 | 3 | `/api/v1/reputation/me`, `/api/v1/admin/reputation` |
| [RobotsTxtController](#robotstxtcontroller) | 1 | 1 | `/robots.txt` |
| [Search - Faceted & Trending Tags](#search---faceted-trending-tags) | 1 | 2 | `/api/v1/search/trending-tags`, `/api/v1/search/faceted` |
| [Search (Postgres + Reserved Elasticsearch SPI)](#search-postgres-reserved-elasticsearch-spi) | 1 | 1 | `/api/v1/search` |
| [Search Synonyms & Query Expansion](#search-synonyms-query-expansion) | 1 | 4 | `/api/v1/search/synonyms`, `/api/v1/admin/search` |
| [Share Cards - oEmbed & OpenGraph](#share-cards---oembed-opengraph) | 1 | 2 | `/api/v1/oembed`, `/api/v1/share/og` |
| [Share Cards (Aggregated Payload for React Rendering)](#share-cards-aggregated-payload-for-react-rendering) | 1 | 2 | `/api/v1/users/{username}`, `/api/v1/fursonas/{id}` |
| [Social (Light Public Interactions - Restricted Icebreaker DM)](#social-light-public-interactions---restricted-icebreaker-dm) | 1 | 12 | `/api/v1/social/follows`, `/api/v1/social/artworks` |
| [Species Taxonomy & Tag Aliases](#species-taxonomy-tag-aliases) | 1 | 5 | `/api/v1/taxonomy/species`, `/api/v1/admin/taxonomy` |
| [Unified 5-Provider CAPTCHA SPI](#unified-5-provider-captcha-spi) | 1 | 1 | `/api/v1/auth/captcha` |
| [User Growth, Levels & Points](#user-growth-levels-points) | 1 | 7 | `/api/v1/growth/me`, `/api/v1/growth/checkin` |
| [Worlds (Lore Universes)](#worlds-lore-universes) | 1 | 5 | `/api/v1/worlds`, `/api/v1/worlds/{slug}` |

## 5. 全量接口明细

### Account Deletion

#### AccountDeletionController（3 个端点）

> 源码：[AccountDeletionController.java](../src/main/java/com/fuzstar/backend/identity/AccountDeletionController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/account/deletion/disclaimer` | 公开 | Get current deletion disclaimer text, version, and cooling-off days |
| `POST` | `/api/v1/account/deletion/request` | JWT 登录 | Request account deletion (enters cooling-off period and revokes all sessions) · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/account/deletion/cancel` | JWT 登录 | Cancel pending deletion during cooling-off period · 限流: `ratelimit.auth_per_minute` |

### Admin - 360 Diagnostics & Sensitive Word Dry-Run

#### AdminOpsToolkitController（3 个端点）

> 源码：[AdminOpsToolkitController.java](../src/main/java/com/fuzstar/backend/platform/controller/AdminOpsToolkitController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/ops/users/{userId}/360` | JWT 登录 | Masked 360 diagnostic view for user support & appeal reviews |
| `POST` | `/api/v1/admin/ops/sensitive-words/dry-run` | JWT 登录 | Test sample text against active sensitive words before publishing changes |
| `POST` | `/api/v1/admin/ops/sensitive-words/batch-import` | JWT 登录 | - |

### Admin - Bulk Cleanup Console (Anti-Spam Purge)

#### AdminBulkCleanupController（1 个端点）

> 源码：[AdminBulkCleanupController.java](../src/main/java/com/fuzstar/backend/admin/controller/AdminBulkCleanupController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/ops/users/{userId}/purge-recent` | ROLE_ADMIN | Preview (dryRun=true) or soft-purge recent artworks, comments, forum posts, and chat messages by user |

### Admin - Custom Roles & Permissions (RBAC)

#### AdminRbacController（9 个端点）

> 源码：[AdminRbacController.java](../src/main/java/com/fuzstar/backend/security/rbac/controller/AdminRbacController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/roles/permissions` | JWT 登录 | List all registered RBAC permission keys |
| `GET` | `/api/v1/admin/roles` | JWT 登录 | List built-in and custom RBAC roles with assigned permissions |
| `POST` | `/api/v1/admin/roles` | JWT 登录 | Create a custom role with optional initial permission keys |
| `PUT` | `/api/v1/admin/roles/{roleId}` | JWT 登录 | Update a custom role display metadata or enabled flag |
| `PUT` | `/api/v1/admin/roles/{roleId}/permissions` | JWT 登录 | Replace the full permission set of a role |
| `DELETE` | `/api/v1/admin/roles/{roleId}` | JWT 登录 | Delete a custom role (built-in system roles cannot be deleted) |
| `POST` | `/api/v1/admin/roles/{roleId}/users/{userId}` | JWT 登录 | Assign a role to a user |
| `DELETE` | `/api/v1/admin/roles/{roleId}/users/{userId}` | JWT 登录 | Revoke a role from a user |
| `GET` | `/api/v1/admin/roles/users/{userId}` | JWT 登录 | Inspect a user's custom roles and effective permissions |

### Admin - Dynamic Mail Config & Custom Templates

#### AdminMailController（8 个端点）

> 源码：[AdminMailController.java](../src/main/java/com/fuzstar/backend/mail/controller/AdminMailController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/mail/config` | JWT 登录 | Get dynamic SMTP mail configuration (password masked) |
| `PUT` | `/api/v1/admin/mail/config` | JWT 登录 | Update dynamic SMTP mail configuration (password encrypted at rest) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/admin/mail/templates` | JWT 登录 | - |
| `GET` | `/api/v1/admin/mail/templates/{code}` | JWT 登录 | - |
| `PUT` | `/api/v1/admin/mail/templates/{code}` | JWT 登录 | Create or update a custom database-backed email template · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/admin/mail/templates/{code}` | JWT 登录 | - |
| `POST` | `/api/v1/admin/mail/templates/{code}/preview` | JWT 登录 | - |
| `POST` | `/api/v1/admin/mail/test-send` | JWT 登录 | 限流: `ratelimit.auth_per_minute` |

### Admin - Forum Boards, Moderators & Trust Levels

#### AdminForumController（6 个端点）

> 源码：[AdminForumController.java](../src/main/java/com/fuzstar/backend/forum/controller/AdminForumController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/forum/boards` | JWT 登录 | Create a forum board |
| `PUT` | `/api/v1/admin/forum/boards/{boardId}` | JWT 登录 | Update forum board rules and settings |
| `POST` | `/api/v1/admin/forum/boards/{boardId}/moderators/{userId}` | JWT 登录 | Grant board moderator permission to a user |
| `DELETE` | `/api/v1/admin/forum/boards/{boardId}/moderators/{userId}` | JWT 登录 | Revoke board moderator permission from a user |
| `PUT` | `/api/v1/admin/forum/users/{userId}/trust-level` | JWT 登录 | Manually override and optionally lock a user's forum trust level (TL0-TL4) |
| `GET` | `/api/v1/admin/forum/anonymous/reveal` | JWT 登录 | Reveal real author of an anonymous forum topic or post (audited) |

### Admin - Four-Eyes Dual Approval

#### FourEyesApprovalController（4 个端点）

> 源码：[FourEyesApprovalController.java](../src/main/java/com/fuzstar/backend/compliance/approval/controller/FourEyesApprovalController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/approvals` | JWT 登录 | Submit a high-risk administrative action for four-eyes approval · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/admin/approvals/pending` | JWT 登录 | List pending four-eyes approval requests |
| `POST` | `/api/v1/admin/approvals/{id}/approve` | JWT 登录 | Approve a pending request (must be a different administrator) · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/admin/approvals/{id}/reject` | JWT 登录 | Reject a pending request (must be a different administrator) · 限流: `ratelimit.write_per_minute` |

### Admin - Moderation Ticket Notes & Action Templates

#### ModerationCollaborationController（4 个端点）

> 源码：[ModerationCollaborationController.java](../src/main/java/com/fuzstar/backend/moderation/collab/ModerationCollaborationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/moderation/tasks/{taskId}/notes` | JWT 登录 | Add an internal staff-only note to a moderation task |
| `GET` | `/api/v1/admin/moderation/tasks/{taskId}/notes` | JWT 登录 | List internal staff notes on a moderation task |
| `GET` | `/api/v1/admin/moderation/templates` | JWT 登录 | List standardized moderation response templates |
| `PUT` | `/api/v1/admin/moderation/templates` | ROLE_ADMIN | Admin: create or update a moderation action template |

### Admin - Multi-Provider SMS Configuration

#### AdminSmsConfigController（3 个端点）

> 源码：[AdminSmsConfigController.java](../src/main/java/com/fuzstar/backend/identity/sms/AdminSmsConfigController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/sms/providers` | JWT 登录 | List SMS providers, active selection, and masked configuration status |
| `PUT` | `/api/v1/admin/sms/active` | JWT 登录 | Switch active SMS provider and dry-run mode · 限流: `ratelimit.write_per_minute` |
| `PUT` | `/api/v1/admin/sms/providers/{provider}` | JWT 登录 | Update SMS provider settings (secrets encrypted at rest) · 限流: `ratelimit.write_per_minute` |

### Admin - Risk Engine Rules, Entity Lists & Events

#### RiskAdminController（4 个端点）

> 源码：[RiskAdminController.java](../src/main/java/com/fuzstar/backend/risk/controller/RiskAdminController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/risk/rules` | JWT 登录 | List all risk engine rules |
| `POST` | `/api/v1/admin/risk/rules` | JWT 登录 | Create or update a risk rule |
| `GET` | `/api/v1/admin/risk/events` | JWT 登录 | List recent triggered risk events |
| `POST` | `/api/v1/admin/risk/entities` | JWT 登录 | Add an entry to risk white/black/gray entity list |

### Admin - Transactional Outbox & Pluggable MQ

#### AdminOutboxController（3 个端点）

> 源码：[AdminOutboxController.java](../src/main/java/com/fuzstar/backend/common/outbox/AdminOutboxController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/outbox/dead` | JWT 登录 | List dead-letter outbox events |
| `POST` | `/api/v1/admin/outbox/{id}/retry` | JWT 登录 | Replay a dead-letter outbox event |
| `GET` | `/api/v1/admin/outbox/mq-providers` | JWT 登录 | List active MQ provider and reserved MQ adapters status |

### Admin Governance Analytics

#### AdminAnalyticsController（1 个端点）

> 源码：[AdminAnalyticsController.java](../src/main/java/com/fuzstar/backend/admin/controller/AdminAnalyticsController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/analytics/overview` | JWT 登录 | Cached governance overview metrics (30s TTL) |

### Albums (Photographer Collections)

#### AlbumController（6 个端点）

> 源码：[AlbumController.java](../src/main/java/com/fuzstar/backend/gallery/controller/AlbumController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/albums` | JWT 登录 | Create a photography/artwork album · 开关: `feature.albums.enabled` |
| `GET` | `/api/v1/albums` | JWT 登录 | 开关: `feature.albums.enabled` |
| `GET` | `/api/v1/albums/{id}` | 公开 | 开关: `feature.albums.enabled` |
| `POST` | `/api/v1/albums/{id}/artworks` | JWT 登录 | 开关: `feature.albums.enabled` |
| `DELETE` | `/api/v1/albums/{id}/artworks/{artworkId}` | JWT 登录 | - |
| `DELETE` | `/api/v1/albums/{id}` | JWT 登录 | - |

### Artwork Co-Authors (Multi-Creator Collaboration)

#### ArtworkCoauthorController（3 个端点）

> 源码：[ArtworkCoauthorController.java](../src/main/java/com/fuzstar/backend/gallery/coauthor/controller/ArtworkCoauthorController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks/{artworkId}/collab-credits` | JWT 登录 | Invite a co-author to credit on a collaborative artwork · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/artworks/collab-credits/{inviteId}/respond` | JWT 登录 | Accept or decline a co-author credit invitation · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/artworks/{artworkId}/collab-credits` | 公开 | List confirmed co-authors on an artwork |

### AuditController

#### AuditController（3 个端点）

> 源码：[AuditController.java](../src/main/java/com/fuzstar/backend/audit/controller/AuditController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/audit/verify` | JWT 登录 | - |
| `GET` | `/api/v1/admin/audit` | ROLE_MODERATOR | - |
| `GET` | `/api/v1/admin/audit/export` | JWT 登录 | - |

### Auth - QR Code Login

#### QrLoginController（7 个端点）

> 源码：[QrLoginController.java](../src/main/java/com/fuzstar/backend/security/qr/QrLoginController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/qr/create` | 公开 | Create a QR code login session (returns qrPayload + PC-only pollSecret + optional confirmCode) · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.auth_per_minute` |
| `GET` | `/api/v1/auth/qr/{qrId}/status` | 公开 | Poll QR code login status (recommended 2s interval) · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.default_per_minute` |
| `GET` | `/api/v1/auth/qr/{qrId}/events` | 公开 | Subscribe to QR code login status changes via Server-Sent Events (SSE) · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/qr/{qrId}/scan` | JWT 登录 | Mark QR code as scanned by the authenticated mobile client · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/auth/qr/{qrId}/confirm` | JWT 登录 | Confirm QR code login from mobile (verifies confirmCode and optional step-up) · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/qr/{qrId}/cancel` | JWT 登录 | Cancel a scanned QR code login from mobile · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/auth/qr/{qrId}/exchange` | 公开 | Atomically exchange a confirmed QR session for a PC token pair · 开关: `feature.qr_login.enabled` · 限流: `ratelimit.auth_per_minute` |

### Auth & Sessions

#### AuthController（13 个端点）

> 源码：[AuthController.java](../src/main/java/com/fuzstar/backend/security/auth/AuthController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/otp/send` | 公开 | Send Email OTP (REGISTER, LOGIN, DELETE_ACCOUNT, UNBAN_VERIFY, PASSWORD_RESET) · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/register` | 公开 | Register a new account with Email OTP and optional dynamic invite code · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/login` | 公开 | Login with username/email + password · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/login/mfa` | 公开 | Complete login with TOTP code or 25-character emergency recovery code · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/login/otp` | 公开 | Passwordless login with Email OTP · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/refresh` | 公开 | Rotate refresh token (replay of old token revokes entire session family) · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/logout` | JWT 登录 | Logout current session or all devices |
| `GET` | `/api/v1/auth/sessions` | JWT 登录 | List active session families |
| `GET` | `/api/v1/auth/sessions/details` | JWT 登录 | List active online devices with device label and last active time |
| `DELETE` | `/api/v1/auth/sessions/{familyId}` | JWT 登录 | Revoke a specific session family |
| `DELETE` | `/api/v1/auth/sessions/others` | JWT 登录 | Revoke all active sessions except the specified current session family |
| `POST` | `/api/v1/auth/password/change` | JWT 登录 | Change password (invalidates all active sessions) |
| `POST` | `/api/v1/auth/password/reset` | 公开 | Reset forgotten password via Email OTP (invalidates all sessions) · 限流: `ratelimit.auth_per_minute` |

#### StepUpAuthController（2 个端点）

> 源码：[StepUpAuthController.java](../src/main/java/com/fuzstar/backend/security/stepup/StepUpAuthController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/step-up` | JWT 登录 | Re-authenticate (password or TOTP) to unlock sensitive operations for a short window · 限流: `ratelimit.auth_per_minute` |
| `GET` | `/api/v1/auth/step-up/status` | JWT 登录 | Check whether current user has an active step-up authentication grant |

### Batch Gallery & Album Import

#### BatchGalleryController（1 个端点）

> 源码：[BatchGalleryController.java](../src/main/java/com/fuzstar/backend/gallery/controller/BatchGalleryController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks/batch-import` | JWT 登录 | Batch import uploaded mediaIds into artworks, optional album, and bulk fursona/fursuit tags · 开关: `feature.batch_import.enabled` |

### City Maps

#### CityMapController（5 个端点）

> 源码：[CityMapController.java](../src/main/java/com/fuzstar/backend/map/controller/CityMapController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/conventions/map` | 公开 | List city-level convention clusters (no exact venue coordinates) · 限流: `ratelimit.default_per_minute` |
| `GET` | `/api/v1/community/map/users` | JWT 登录 | List city-level opt-in member count bubbles (authenticated, anti-scraping) · 限流: `ratelimit.default_per_minute` |
| `GET` | `/api/v1/community/map/users/cities/{cityCode}` | JWT 登录 | Paginated opt-in friend-finding cards for one city (authenticated, strict anti-scraping) · 限流: `ratelimit.default_per_minute` |
| `GET` | `/api/v1/community/map/me` | JWT 登录 | Get current user's map opt-in setting and safety notice · 限流: `ratelimit.default_per_minute` |
| `PUT` | `/api/v1/community/map/me` | JWT 登录 | Update current user's map opt-in setting (default OFF for everyone including minors) · 限流: `ratelimit.default_per_minute` |

### Community Engagement (Following Feed, Co-Authors, Badges, Announcements)

#### CommunityEngagementController（13 个端点）

> 源码：[CommunityEngagementController.java](../src/main/java/com/fuzstar/backend/community/controller/CommunityEngagementController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/feed/following` | JWT 登录 | Strictly chronological cursor-paginated feed from followed users (no recommendation algorithm) |
| `POST` | `/api/v1/artworks/{artworkId}/coauthors` | JWT 登录 | Invite a co-author to an artwork (mutual attribution) |
| `POST` | `/api/v1/artworks/coauthors/{id}/review` | JWT 登录 | Co-author accepts or rejects mutual attribution invite |
| `GET` | `/api/v1/artworks/{artworkId}/coauthors` | 公开 | - |
| `GET` | `/api/v1/badges` | JWT 登录 | 开关: `feature.badges.enabled` |
| `GET` | `/api/v1/users/{userId}/badges` | JWT 登录 | 开关: `feature.badges.enabled` |
| `GET` | `/api/v1/users/{userId}/all-badges` | JWT 登录 | Unified public badges view combining community badges and approved creator verification badges |
| `PUT` | `/api/v1/users/me/badges/{badgeId}/pin` | JWT 登录 | - |
| `POST` | `/api/v1/admin/badges` | JWT 登录 | - |
| `POST` | `/api/v1/admin/badges/grant` | ROLE_MODERATOR | - |
| `GET` | `/api/v1/announcements` | JWT 登录 | 开关: `feature.announcements.enabled` |
| `POST` | `/api/v1/announcements/{id}/ack` | JWT 登录 | - |
| `POST` | `/api/v1/admin/announcements` | ROLE_ADMIN | - |

### Community Guidelines Versioning

#### GuidelinesController（3 个端点）

> 源码：[GuidelinesController.java](../src/main/java/com/fuzstar/backend/community/controller/GuidelinesController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/guidelines/current` | 公开 | - |
| `POST` | `/api/v1/guidelines/{version}/ack` | JWT 登录 | - |
| `POST` | `/api/v1/admin/guidelines` | JWT 登录 | - |

### Community Prompts (Non-Commercial Theme Events)

#### CommunityPromptController（3 个端点）

> 源码：[CommunityPromptController.java](../src/main/java/com/fuzstar/backend/prompt/controller/CommunityPromptController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/prompts` | JWT 登录 | 开关: `feature.prompts.enabled` |
| `GET` | `/api/v1/prompts/{slug}` | 公开 | Get prompt detail and artworks matching its tag · 开关: `feature.prompts.enabled` |
| `POST` | `/api/v1/admin/prompts` | JWT 登录 | - |

### Compliance - Copyright Takedown

#### CopyrightTakedownController（5 个端点）

> 源码：[CopyrightTakedownController.java](../src/main/java/com/fuzstar/backend/compliance/copyright/controller/CopyrightTakedownController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/compliance/copyright/claims` | JWT 登录 | Submit a copyright takedown claim · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/compliance/copyright/claims` | JWT 登录 | List copyright takedown claims |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/review` | JWT 登录 | Approve (apply takedown) or reject a copyright claim · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/counter-notice` | JWT 登录 | File a counter-notice against an applied takedown · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/compliance/copyright/claims/{id}/restore` | JWT 登录 | Restore content after reviewing a counter-notice · 限流: `ratelimit.write_per_minute` |

### Compliance - Legal Consent

#### LegalConsentController（6 个端点）

> 源码：[LegalConsentController.java](../src/main/java/com/fuzstar/backend/compliance/legal/controller/LegalConsentController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/legal/active` | 公开 | List currently active legal documents |
| `GET` | `/api/v1/compliance/legal/pending` | JWT 登录 | List mandatory legal documents awaiting user re-consent |
| `GET` | `/api/v1/compliance/legal/history` | JWT 登录 | List current user's legal consent ledger |
| `POST` | `/api/v1/compliance/legal/accept` | JWT 登录 | Record user consent for a specific legal document version · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/compliance/legal/withdraw` | JWT 登录 | Withdraw consent for a specific legal document version · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/compliance/legal/admin/publish` | JWT 登录 | Publish a new legal document version · 限流: `ratelimit.write_per_minute` |

### Compliance - Minor Protection

#### MinorProtectionController（5 个端点）

> 源码：[MinorProtectionController.java](../src/main/java/com/fuzstar/backend/compliance/age/controller/MinorProtectionController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/minor/status` | JWT 登录 | Get current user's age tier, teen mode, and curfew status |
| `POST` | `/api/v1/compliance/minor/declare-birth` | JWT 登录 | Declare birth year and month (locked after submission) · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/compliance/minor/teen-mode/enable` | JWT 登录 | Enable teen mode protected by an independent guardian PIN · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/compliance/minor/teen-mode/disable` | JWT 登录 | Disable teen mode using the guardian PIN · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/compliance/minor/admin/{userId}/mark-minor` | JWT 登录 | Moderator override to mark an account as MINOR_VERIFIED · 限流: `ratelimit.write_per_minute` |

### Compliance - Transparency Report

#### TransparencyReportController（1 个端点）

> 源码：[TransparencyReportController.java](../src/main/java/com/fuzstar/backend/compliance/report/TransparencyReportController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/compliance/transparency-report` | 公开 | Public anonymized community governance and compliance transparency report |

### Content Moderation Appeals

#### ContentAppealController（4 个端点）

> 源码：[ContentAppealController.java](../src/main/java/com/fuzstar/backend/moderation/controller/ContentAppealController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/appeals/content` | JWT 登录 | Submit a content moderation appeal with optional original-work proof mediaIds · 开关: `feature.content_appeal.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/appeals/content/mine` | JWT 登录 | - |
| `GET` | `/api/v1/admin/appeals/content` | JWT 登录 | - |
| `POST` | `/api/v1/admin/appeals/content/{id}/review` | JWT 登录 | - |

### Content Warnings (CW), Series Collections & Relationship Tiers

#### CommunityDeepLogicController（7 个端点）

> 源码：[CommunityDeepLogicController.java](../src/main/java/com/fuzstar/backend/community/logic/CommunityDeepLogicController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `PUT` | `/api/v1/content-warnings` | JWT 登录 | Attach or update Content Warning (CW) collapsible mask metadata · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/content-warnings/{targetType}/{targetId}` | JWT 登录 | Get Content Warning (CW) mask metadata for an item |
| `POST` | `/api/v1/series` | JWT 登录 | Create an ordered content series / collection · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/series/{seriesId}/items` | JWT 登录 | Add or reorder an item inside a content series · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/series/{seriesId}/items` | JWT 登录 | List items inside a content series in reading order |
| `PUT` | `/api/v1/social/relationships/{targetUserId}/tier` | JWT 登录 | Set relationship tier (FOLLOW / CLOSE_FRIEND / SPECIAL_CARE) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/social/relationships/tiers` | JWT 登录 | List my tiered relationships |

### Convention Schedules (Pure Wiki) & Yearly Recap

#### ConventionScheduleController（6 个端点）

> 源码：[ConventionScheduleController.java](../src/main/java/com/fuzstar/backend/convention/controller/ConventionScheduleController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/conventions/{conventionId}/schedules` | 公开 | - |
| `POST` | `/api/v1/admin/conventions/{conventionId}/schedules` | JWT 登录 | - |
| `POST` | `/api/v1/conventions/schedules/{scheduleId}/bookmark` | JWT 登录 | - |
| `DELETE` | `/api/v1/conventions/schedules/{scheduleId}/bookmark` | JWT 登录 | - |
| `GET` | `/api/v1/conventions/schedules/my-bookmarks` | JWT 登录 | - |
| `GET` | `/api/v1/users/me/yearly-recap` | JWT 登录 | Aggregate current user's yearly convention check-ins, fursuit outings, and published artworks |

### Conventions - Community Submissions & Organizer Claims

#### ConventionCommunityController（6 个端点）

> 源码：[ConventionCommunityController.java](../src/main/java/com/fuzstar/backend/growth/controller/ConventionCommunityController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/conventions/community/submissions` | JWT 登录 | Submit a new convention wiki entry or correction with official source proof · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/conventions/community/submissions/pending` | 公开 | - |
| `POST` | `/api/v1/conventions/community/submissions/{id}/review` | JWT 登录 | - |
| `POST` | `/api/v1/conventions/community/{conventionId}/claims` | JWT 登录 | Issue a one-time challenge code for official convention organizer claim · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/conventions/community/claims/{claimId}/submit` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/conventions/community/claims/{claimId}/review` | JWT 登录 | - |

### Conventions (Pure-Info Wiki - No Ticketing)

#### ConventionController（7 个端点）

> 源码：[ConventionController.java](../src/main/java/com/fuzstar/backend/convention/controller/ConventionController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/conventions` | JWT 登录 | List pure-info convention wiki entries · 开关: `feature.convention.enabled` |
| `GET` | `/api/v1/conventions/{slug}` | 公开 | Standalone pure-info convention wiki detail page (zero ticketing) · 开关: `feature.convention.enabled` |
| `POST` | `/api/v1/conventions` | JWT 登录 | Create a pure-info convention wiki page (no ticketing fields) |
| `POST` | `/api/v1/conventions/{slug}/checkin` | JWT 登录 | Check in to a convention (INTERESTED / ATTENDED / FURSUITING) · 开关: `feature.convention.enabled` |
| `DELETE` | `/api/v1/conventions/{slug}/checkin` | JWT 登录 | - |
| `GET` | `/api/v1/conventions/{slug}/checkins` | 公开 | - |
| `GET` | `/api/v1/conventions/{slug}/artworks` | 公开 | List approved public photos/artworks linked to this convention |

### Creator / Maker Schedule & Queue Board (Display-Only)

#### CreatorScheduleController（7 个端点）

> 源码：[CreatorScheduleController.java](../src/main/java/com/fuzstar/backend/creator/schedule/controller/CreatorScheduleController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `PUT` | `/api/v1/creators/schedules/me` | JWT 登录 | Update my commission status light and showcase profile (no payments) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/creators/schedules/{creatorId}` | 公开 | Get a creator's schedule board and public queue slots |
| `POST` | `/api/v1/creators/schedules/me/slots` | JWT 登录 | Add a queue slot to my schedule board · 限流: `ratelimit.write_per_minute` |
| `PATCH` | `/api/v1/creators/schedules/me/slots/{slotId}` | JWT 登录 | Update a queue slot stage or progress · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/creators/schedules/me/slots/{slotId}` | JWT 登录 | Delete a queue slot from my schedule board |
| `POST` | `/api/v1/creators/schedules/{creatorId}/subscribe` | JWT 登录 | Subscribe to open-slot notifications for a creator · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/creators/schedules/{creatorId}/subscribe` | JWT 登录 | Unsubscribe from open-slot notifications for a creator |

### Creator Insights Dashboard

#### CreatorInsightsController（1 个端点）

> 源码：[CreatorInsightsController.java](../src/main/java/com/fuzstar/backend/creator/insights/CreatorInsightsController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/creators/insights/me` | 公开 | Get aggregated creator performance metrics for my account |

### Creator Tools (Commission Boards, Photo Claims, Social Bindings)

#### CreatorToolsController（13 个端点）

> 源码：[CreatorToolsController.java](../src/main/java/com/fuzstar/backend/creator/controller/CreatorToolsController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/creators/boards/{userId}` | 公开 | Get public info-only commission board and queue slots (no payment data) |
| `PUT` | `/api/v1/creators/boards/me` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/creators/boards/me/slots` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `PATCH` | `/api/v1/creators/boards/me/slots/{slotId}` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/creators/boards/me/slots/{slotId}` | JWT 登录 | - |
| `POST` | `/api/v1/creators/photo-claims` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/creators/photo-claims/incoming` | 公开 | - |
| `POST` | `/api/v1/creators/photo-claims/{id}/review` | JWT 登录 | - |
| `GET` | `/api/v1/creators/fursuits/{fursuitId}/claimed-photos` | 公开 | - |
| `GET` | `/api/v1/creators/social-bindings/me` | 公开 | - |
| `POST` | `/api/v1/creators/social-bindings` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/creators/social-bindings/{provider}` | JWT 登录 | - |
| `POST` | `/api/v1/creators/verifications/{id}/auto-verify` | JWT 登录 | Attempt SSRF-safe automated challenge code verification on creator profile URL · 限流: `ratelimit.auth_per_minute` |

### Creator Verification Center

#### CreatorVerificationController（6 个端点）

> 源码：[CreatorVerificationController.java](../src/main/java/com/fuzstar/backend/growth/controller/CreatorVerificationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/verification/creators/challenge` | JWT 登录 | Issue a one-time external bio verification code for artist/maker/UP/photographer verification · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/verification/creators/{id}/submit` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/verification/creators/users/{userId}/badges` | 公开 | - |
| `GET` | `/api/v1/verification/creators/admin/pending` | JWT 登录 | - |
| `POST` | `/api/v1/verification/creators/admin/{id}/review` | JWT 登录 | - |
| `POST` | `/api/v1/verification/creators/admin/{id}/revoke` | ROLE_ADMIN | - |

### Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)

#### CultureFeatureController（8 个端点）

> 源码：[CultureFeatureController.java](../src/main/java/com/fuzstar/backend/culture/controller/CultureFeatureController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks/{artworkId}/fursuit-tags` | JWT 登录 | Tag a fursuit on an artwork (auto-approved if owner, otherwise pending fursuit owner claim) |
| `POST` | `/api/v1/artworks/fursuit-tags/{tagId}/review` | JWT 登录 | Fursuit owner approves or rejects a fursuit photo tag claim |
| `GET` | `/api/v1/fursuits/{fursuitId}/tagged-artworks` | 公开 | Return-photo wall of approved artworks tagged with a fursuit |
| `POST` | `/api/v1/fursonas/{fursonaId}/hotspots` | JWT 登录 | Add a reference sheet annotation hotspot (color swatch / detail note) |
| `GET` | `/api/v1/fursonas/{fursonaId}/hotspots` | 公开 | - |
| `DELETE` | `/api/v1/fursonas/{fursonaId}/hotspots/{hotspotId}` | JWT 登录 | - |
| `GET` | `/api/v1/fursonas/{id}/dossier-export` | 公开 | Export portable JSON-LD fursona character dossier (profile + hotspots) |
| `GET` | `/api/v1/creators` | JWT 登录 | Non-commercial creator directory (no pricing, commissions escrow, or payments) · 开关: `feature.creator_directory.enabled` |

### Developer Center & OAuth 2.1 Self-Service

#### DeveloperPortalController（9 个端点）

> 源码：[DeveloperPortalController.java](../src/main/java/com/fuzstar/backend/developer/controller/DeveloperPortalController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/developer/oauth2/guide` | 公开 | Public OAuth 2.1 / OIDC integration guide and allowed scopes |
| `POST` | `/api/v1/developer/apps` | JWT 登录 | Create a developer app and auto-register an OAuth 2.1 PKCE client · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/developer/apps` | JWT 登录 | - |
| `DELETE` | `/api/v1/developer/apps/{appId}` | JWT 登录 | - |
| `POST` | `/api/v1/developer/apps/{appId}/keys` | JWT 登录 | Issue a scoped Open API key (plaintext returned once) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/developer/apps/{appId}/keys` | JWT 登录 | - |
| `DELETE` | `/api/v1/developer/keys/{keyId}` | JWT 登录 | - |
| `GET` | `/api/v1/developer/apps/{appId}/webhooks/deliveries` | JWT 登录 | List recent webhook delivery attempts for a developer app |
| `POST` | `/api/v1/developer/apps/{appId}/webhooks/test` | JWT 登录 | Send a signed test webhook event to the developer app · 限流: `ratelimit.write_per_minute` |

### Device & Session Security

#### DeviceSecurityController（2 个端点）

> 源码：[DeviceSecurityController.java](../src/main/java/com/fuzstar/backend/security/device/DeviceSecurityController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `PUT` | `/api/v1/auth/devices/{familyId}/label` | JWT 登录 | Assign a custom friendly name to a logged-in device session · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/auth/devices/{familyId}/trust` | JWT 登录 | Mark or unmark a device session as trusted · 限流: `ratelimit.write_per_minute` |

### Direct Messages (Restricted Icebreaker 1v1)

#### DmController（8 个端点）

> 源码：[DmController.java](../src/main/java/com/fuzstar/backend/dm/controller/DmController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/dm/leads` | JWT 登录 | Send a single plain-text icebreaker (optionally carrying a whitelisted internal card) to a non-mutual user · 开关: `feature.dm.enabled` · 限流: `ratelimit.dm_per_minute` |
| `GET` | `/api/v1/dm/conversations` | JWT 登录 | List own conversations (cursor paginated) · 开关: `feature.dm.enabled` |
| `GET` | `/api/v1/dm/conversations/{conversationId}/messages` | JWT 登录 | List messages in a conversation (cursor paginated, participant only) · 开关: `feature.dm.enabled` |
| `POST` | `/api/v1/dm/conversations/{conversationId}/messages` | JWT 登录 | Send a message; the recipient's first reply unlocks a PENDING conversation · 开关: `feature.dm.enabled` · 限流: `ratelimit.dm_per_minute` |
| `POST` | `/api/v1/dm/conversations/{conversationId}/read` | JWT 登录 | Mark a conversation as read · 开关: `feature.dm.enabled` · 限流: `ratelimit.dm_per_minute` |
| `DELETE` | `/api/v1/dm/conversations/{conversationId}/messages/{messageId}` | JWT 登录 | Recall own message within window, or delete the other party's message from own view · 开关: `feature.dm.enabled` · 限流: `ratelimit.dm_per_minute` |
| `POST` | `/api/v1/dm/conversations/{conversationId}/hide` | JWT 登录 | Hide a conversation from own list without removing the permanent dedup record · 开关: `feature.dm.enabled` · 限流: `ratelimit.dm_per_minute` |
| `POST` | `/api/v1/dm/messages/{messageId}/reports` | JWT 登录 | Report a DM message into the moderation queue · 开关: `feature.dm.enabled` · 限流: `ratelimit.write_per_minute` |

### Direct Messages Enhancements (SSE & Internal Cards)

#### DmEnhancedController（2 个端点）

> 源码：[DmEnhancedController.java](../src/main/java/com/fuzstar/backend/dm/enhanced/DmEnhancedController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/dm/stream` | JWT 登录 | Subscribe to real-time DM SSE events for the current user |
| `GET` | `/api/v1/dm/capabilities` | JWT 登录 | Get configured DM capabilities and allowed icebreaker card types |

### Dynamic Config

#### DynamicConfigController（3 个端点）

> 源码：[DynamicConfigController.java](../src/main/java/com/fuzstar/backend/configcenter/DynamicConfigController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/configs/public` | 公开 | Get public runtime configs for React SPA |
| `GET` | `/api/v1/admin/configs` | JWT 登录 | List all dynamic configs |
| `PUT` | `/api/v1/admin/configs/{key}` | JWT 登录 | Update a dynamic config value and evict Redis cache immediately |

### Ecosystem - Clubs & Free Art Exchange

#### ClubsAndExchangeController（8 个端点）

> 源码：[ClubsAndExchangeController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/ClubsAndExchangeController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/clubs` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/clubs` | 公开 | - |
| `POST` | `/api/v1/ecosystem/clubs/{clubId}/join` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/ecosystem/clubs/{clubId}/leave` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/events` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/clubs/art-exchange/events` | 公开 | - |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/events/{eventId}/entries` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/ecosystem/clubs/art-exchange/entries/{entryId}/complete` | JWT 登录 | 限流: `ratelimit.write_per_minute` |

### Ecosystem - Palettes, Fursuit Care & Convention Checklists

#### EcosystemCultureController（9 个端点）

> 源码：[EcosystemCultureController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/EcosystemCultureController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/culture/fursonas/{fursonaId}/palettes` | JWT 登录 | Save a fursona color palette card · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/culture/fursonas/{fursonaId}/palettes` | 公开 | - |
| `POST` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-logs` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-logs` | 公开 | - |
| `GET` | `/api/v1/ecosystem/culture/fursuits/{fursuitId}/care-reminders` | 公开 | - |
| `POST` | `/api/v1/ecosystem/culture/checklists` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/ecosystem/culture/checklists/{checklistId}/items` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `PATCH` | `/api/v1/ecosystem/culture/checklists/items/{itemId}` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/culture/checklists/{checklistId}` | 公开 | - |

### Ecosystem - Provenance & i18n Translations

#### ProvenanceAndI18nController（4 个端点）

> 源码：[ProvenanceAndI18nController.java](../src/main/java/com/fuzstar/backend/ecosystem/controller/ProvenanceAndI18nController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/ecosystem/provenance/{artworkId}` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/provenance/{artworkId}/bundle` | 公开 | - |
| `PUT` | `/api/v1/ecosystem/i18n/translations` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/ecosystem/i18n/translations` | 公开 | - |

### eKYC Strong Identity Verification (Tencent Cloud)

#### KycController（4 个端点）

> 源码：[KycController.java](../src/main/java/com/fuzstar/backend/compliance/kyc/controller/KycController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/kyc/capabilities` | 公开 | Get active eKYC provider and whether credentials are configured |
| `GET` | `/api/v1/kyc/me` | JWT 登录 | Get my anonymized eKYC verification status |
| `POST` | `/api/v1/kyc/sessions` | JWT 登录 | Create a Tencent Cloud eKYC verification session · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/kyc/sessions/{bizToken}/complete` | JWT 登录 | Fetch and finalize Tencent Cloud GetDetectInfoEnhanced verification result · 限流: `ratelimit.write_per_minute` |

### Engagement - Fursona & Fursuit Culture

#### FursonaCultureController（12 个端点）

> 源码：[FursonaCultureController.java](../src/main/java/com/fuzstar/backend/engagement/controller/FursonaCultureController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/culture/relationships` | JWT 登录 | Request a bidirectional fursona relationship · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/engagement/culture/relationships/{id}/respond` | JWT 登录 | Accept or reject a pending fursona relationship · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/culture/fursonas/{fursonaId}/relationships` | 公开 | - |
| `POST` | `/api/v1/engagement/culture/gift-art` | JWT 登录 | Tag an artwork as gift art for a fursona · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/engagement/culture/gift-art/{id}/respond` | JWT 登录 | Approve or reject gift art inclusion in a fursona gallery · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/culture/fursonas/{fursonaId}/gift-art` | 公开 | - |
| `PUT` | `/api/v1/engagement/culture/artworks/{artworkId}/slides` | JWT 登录 | Replace ordered slides and alt-text for a multi-image artwork · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/culture/artworks/{artworkId}/slides` | 公开 | - |
| `POST` | `/api/v1/engagement/culture/makers` | JWT 登录 | Create a non-commercial fursuit maker showcase profile · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/culture/makers` | 公开 | - |
| `POST` | `/api/v1/engagement/culture/fursuits/{fursuitId}/wip` | JWT 登录 | Append a WIP progress step to a fursuit timeline · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/culture/fursuits/{fursuitId}/wip` | 公开 | - |

### Engagement - Guestbook, Collections, Social Cards & CW

#### CommunityCurationController（13 个端点）

> 源码：[CommunityCurationController.java](../src/main/java/com/fuzstar/backend/engagement/controller/CommunityCurationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/curation/guestbook` | JWT 登录 | Post a message on a user or fursona public guestbook · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/curation/guestbook` | 公开 | - |
| `DELETE` | `/api/v1/engagement/curation/guestbook/{id}` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/engagement/curation/collections` | JWT 登录 | Create a cross-author curated collection · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/engagement/curation/collections/{collectionId}/items` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/curation/collections` | 公开 | - |
| `GET` | `/api/v1/engagement/curation/collections/{collectionId}/items` | 公开 | - |
| `POST` | `/api/v1/engagement/curation/social-cards` | JWT 登录 | Publish an expiring social card to the exchange plaza · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/curation/social-cards` | 公开 | - |
| `PUT` | `/api/v1/engagement/curation/artworks/{artworkId}/cw` | JWT 登录 | Set content warning / spoiler tags on an artwork · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/curation/artworks/{artworkId}/cw` | 公开 | - |
| `PUT` | `/api/v1/engagement/curation/cw-preferences` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/curation/cw-preferences` | 公开 | - |

### Engagement - Polls, Photo Spots, Meetups & Reactions

#### CommunityInteractionController（9 个端点）

> 源码：[CommunityInteractionController.java](../src/main/java/com/fuzstar/backend/engagement/controller/CommunityInteractionController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/engagement/interactions/polls` | JWT 登录 | Create a community interest poll · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/engagement/interactions/polls/{pollId}/vote` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/interactions/polls/{pollId}` | 公开 | - |
| `POST` | `/api/v1/engagement/interactions/conventions/{conventionId}/photo-spots` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/interactions/conventions/{conventionId}/photo-spots` | 公开 | - |
| `POST` | `/api/v1/engagement/interactions/conventions/{conventionId}/meetups` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/interactions/conventions/{conventionId}/meetups` | 公开 | - |
| `POST` | `/api/v1/engagement/interactions/reactions/toggle` | JWT 登录 | Toggle a community reaction (PAW, SPARKLE, CAMERA, HUG, HEART, FIRE) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/engagement/interactions/reactions` | 公开 | - |

### Fandom Deep Logic (OC Rules/Relations & Photo Tag Disputes)

#### FandomDeepLogicController（6 个端点）

> 源码：[FandomDeepLogicController.java](../src/main/java/com/fuzstar/backend/fursona/deep/FandomDeepLogicController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `PUT` | `/api/v1/fursonas/{fursonaId}/rules` | JWT 登录 | Update OC ownership/retransfer/derivative policy rules · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/fursonas/{fursonaId}/relations` | JWT 登录 | Add a relation edge (CP/FAMILY/FRIEND/RIVAL/SAME_WORLD) between fursonas · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/fursonas/{fursonaId}/relations` | 公开 | List relationship graph edges for a fursona |
| `POST` | `/api/v1/artworks/{artworkId}/tag-disputes` | JWT 登录 | Submit a 'not me' or privacy/minor blur dispute for a photo tag · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/admin/fursonas/transfers/{transferId}/freeze` | JWT 登录 | Admin/Mod: freeze or unfreeze a disputed fursona transfer |
| `POST` | `/api/v1/admin/photo-tag-disputes/{disputeId}/resolve` | JWT 登录 | Admin/Mod: resolve or reject a photo tag privacy dispute |

### Forum (Boards, Topics, Posts, Trust & Wiki)

#### ForumController（40 个端点）

> 源码：[ForumController.java](../src/main/java/com/fuzstar/backend/forum/controller/ForumController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/forum/boards` | JWT 登录 | List active forum boards |
| `GET` | `/api/v1/forum/boards/{slug}` | 公开 | Get forum board detail by slug |
| `PUT` | `/api/v1/forum/boards/{boardId}/subscription` | JWT 登录 | Subscribe to a forum board (WATCHING/TRACKING/NORMAL/MUTED) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/topics` | JWT 登录 | List forum topics with BUMP/LATEST/HOT/ESSENCE/MOST_REPLIED sorting |
| `GET` | `/api/v1/forum/hot` | 公开 | List hot forum topics in the configured sliding window |
| `GET` | `/api/v1/forum/essence` | 公开 | List essence (featured) forum topics |
| `POST` | `/api/v1/forum/topics` | JWT 登录 | Create a forum topic (supports embedded furry cards, anonymous, wiki, and poll) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/topics/{topicId}` | 公开 | Get forum topic detail |
| `GET` | `/api/v1/forum/topics/{topicId}/posts` | 公开 | List floor posts for a topic (supports onlyAuthor and fromPostNumber) |
| `POST` | `/api/v1/forum/topics/{topicId}/posts` | JWT 登录 | Reply to a forum topic (enforces lock, slow-mode, mute, and TL link check) · 限流: `ratelimit.write_per_minute` |
| `PUT` | `/api/v1/forum/posts/{postId}` | JWT 登录 | Edit a forum post or wiki post (records revision history) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/posts/{postId}/revisions` | 公开 | List edit history revisions for a forum post |
| `DELETE` | `/api/v1/forum/posts/{postId}` | JWT 登录 | Soft delete a forum post (placeholder kept to preserve floor numbering) |
| `POST` | `/api/v1/forum/posts/{postId}/like` | JWT 登录 | Like a forum post · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/forum/posts/{postId}/like` | JWT 登录 | Unlike a forum post |
| `POST` | `/api/v1/forum/posts/{postId}/reactions` | JWT 登录 | Add an emoji reaction to a forum post · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/forum/posts/{postId}/reactions` | JWT 登录 | Remove an emoji reaction from a forum post |
| `PUT` | `/api/v1/forum/topics/{topicId}/read-state` | JWT 登录 | Update user's last read floor number for a topic |
| `PUT` | `/api/v1/forum/topics/{topicId}/subscription` | JWT 登录 | Set topic subscription level (WATCHING/TRACKING/NORMAL/MUTED) |
| `POST` | `/api/v1/forum/bookmarks` | JWT 登录 | Bookmark a forum topic or floor post with optional reminder · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/bookmarks` | JWT 登录 | List my forum bookmarks |
| `DELETE` | `/api/v1/forum/bookmarks/{bookmarkId}` | JWT 登录 | Delete a forum bookmark |
| `PUT` | `/api/v1/forum/drafts` | JWT 登录 | Auto-save a forum topic/reply draft · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/drafts` | JWT 登录 | List my saved forum drafts |
| `DELETE` | `/api/v1/forum/drafts/{draftKey}` | JWT 登录 | Delete a saved forum draft |
| `GET` | `/api/v1/forum/polls/{pollId}` | 公开 | Get forum poll results |
| `POST` | `/api/v1/forum/polls/{pollId}/vote` | JWT 登录 | Vote on a forum topic poll · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/me/trust-level` | JWT 登录 | Get current user's forum trust level (TL0-TL4) and metrics |
| `POST` | `/api/v1/forum/topics/{topicId}/solved` | JWT 登录 | Mark a floor post as the accepted best answer |
| `PATCH` | `/api/v1/forum/topics/{topicId}/pin` | JWT 登录 | Pin or unpin a topic (NONE/BOARD/GLOBAL) |
| `PATCH` | `/api/v1/forum/topics/{topicId}/essence` | JWT 登录 | Toggle essence (featured) flag on a topic |
| `PATCH` | `/api/v1/forum/topics/{topicId}/lock` | JWT 登录 | Lock or unlock a topic |
| `PATCH` | `/api/v1/forum/topics/{topicId}/sink` | JWT 登录 | Sink or unsink a topic (stops bumping on new replies) |
| `PATCH` | `/api/v1/forum/topics/{topicId}/slow-mode` | JWT 登录 | Configure per-topic reply slow mode interval in seconds |
| `PATCH` | `/api/v1/forum/topics/{topicId}/wiki` | JWT 登录 | Toggle collaborative wiki mode on a topic OP post |
| `POST` | `/api/v1/forum/topics/{topicId}/move` | JWT 登录 | Move a topic to another board |
| `POST` | `/api/v1/forum/topics/{topicId}/merge` | JWT 登录 | Merge a topic's posts into a target topic |
| `POST` | `/api/v1/forum/topics/{topicId}/split` | JWT 登录 | Split selected posts into a new topic |
| `GET` | `/api/v1/forum/rss` | 公开 | Global forum RSS 2.0 feed |
| `GET` | `/api/v1/forum/boards/{slug}/rss` | 公开 | Per-board forum RSS 2.0 feed |

### Forum Enhancements (Drafts, Edit Locks, Revisions, Subscriptions)

#### ForumEnhancedController（9 个端点）

> 源码：[ForumEnhancedController.java](../src/main/java/com/fuzstar/backend/forum/enhanced/controller/ForumEnhancedController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/forum/v2/drafts` | JWT 登录 | Create or autosave a forum post draft · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/forum/v2/drafts` | JWT 登录 | List my autosaved forum drafts |
| `DELETE` | `/api/v1/forum/v2/drafts/{draftId}` | JWT 登录 | Delete one of my forum drafts · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/forum/v2/posts/{postId}/edit-lock` | JWT 登录 | Acquire or renew an edit conflict lock on a forum post · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/forum/v2/posts/{postId}/edit-lock` | JWT 登录 | Release an edit conflict lock on a forum post |
| `GET` | `/api/v1/forum/v2/posts/{postId}/revisions` | JWT 登录 | List revision history for a forum post |
| `POST` | `/api/v1/forum/v2/threads/{threadId}/subscription` | JWT 登录 | Subscribe to a forum thread · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/forum/v2/threads/{threadId}/subscription` | JWT 登录 | Unsubscribe from a forum thread |
| `GET` | `/api/v1/forum/v2/subscriptions` | JWT 登录 | List my forum thread subscriptions |

### Friend Map Admin

#### FriendMapAdminController（1 个端点）

> 源码：[FriendMapAdminController.java](../src/main/java/com/fuzstar/backend/map/controller/FriendMapAdminController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/community/map/users/{userId}/takedown` | JWT 登录 | Remove user from map/plaza, clear tagline/tags, and optionally suspend re-enabling |

### Friend Plaza & Matching

#### FriendPlazaController（3 个端点）

> 源码：[FriendPlazaController.java](../src/main/java/com/fuzstar/backend/map/controller/FriendPlazaController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/community/map/plaza` | JWT 登录 | Browse opted-in friend-finding plaza (authenticated, email-verified, anti-scraping) · 限流: `ratelimit.default_per_minute` |
| `GET` | `/api/v1/community/map/matches` | JWT 登录 | Explainable friend-finding matches scored by city, tags, species, and shared conventions · 限流: `ratelimit.default_per_minute` |
| `POST` | `/api/v1/community/map/me/bump` | JWT 登录 | Bump own friend-finding card to top (subject to cooldown) · 限流: `ratelimit.default_per_minute` |

### Fursona OC Ownership Transfer & Provenance Chain

#### FursonaTransferController（3 个端点）

> 源码：[FursonaTransferController.java](../src/main/java/com/fuzstar/backend/fursona/transfer/controller/FursonaTransferController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/fursonas/{fursonaId}/transfers` | JWT 登录 | Initiate an OC/fursona ownership transfer to another user · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/fursonas/transfers/{transferId}/respond` | JWT 登录 | Accept or reject an incoming fursona ownership transfer · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/fursonas/{fursonaId}/provenance` | 公开 | View immutable ownership transfer provenance history for a fursona |

### Fursonas & Fursuits

#### FursonaController（15 个端点）

> 源码：[FursonaController.java](../src/main/java/com/fuzstar/backend/fursona/controller/FursonaController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/fursonas` | JWT 登录 | Create a fursona character dossier · 开关: `feature.fursona.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/fursonas/{id}` | 公开 | Get a fursona dossier by ID |
| `GET` | `/api/v1/fursonas` | JWT 登录 | List public fursonas (chronological / species filter, no recommendation algorithm) |
| `POST` | `/api/v1/fursuits` | JWT 登录 | Create a fursuit archive entry linked to a fursona · 开关: `feature.fursuit.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/fursuits/{id}` | 公开 | - |
| `PUT` | `/api/v1/fursonas/{id}` | JWT 登录 | Update a fursona and automatically save previous version snapshot · 开关: `feature.fursona.enabled` |
| `DELETE` | `/api/v1/fursonas/{id}` | JWT 登录 | - |
| `GET` | `/api/v1/fursonas/{id}/revisions` | 公开 | List fursona revision history snapshots |
| `POST` | `/api/v1/fursonas/{id}/images` | JWT 登录 | 开关: `feature.fursona.enabled` · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/fursonas/{id}/images/{imageId}` | JWT 登录 | - |
| `POST` | `/api/v1/fursonas/{id}/relations` | JWT 登录 | 开关: `feature.fursona.enabled` · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/fursonas/relations/{relationId}/review` | JWT 登录 | - |
| `GET` | `/api/v1/fursonas/{id}/gallery` | 公开 | Aggregated fursona gallery (reference sheets + approved claimed artworks + relations) |
| `PUT` | `/api/v1/fursuits/{id}` | JWT 登录 | 开关: `feature.fursuit.enabled` |
| `DELETE` | `/api/v1/fursuits/{id}` | JWT 登录 | - |

### Fursuit Care & Outing Logs

#### FursuitLogController（2 个端点）

> 源码：[FursuitLogController.java](../src/main/java/com/fuzstar/backend/fursona/controller/FursuitLogController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/fursuits/{fursuitId}/logs` | JWT 登录 | Add a CARE_PRIVATE (owner-only) or OUTING_PUBLIC fursuit log entry · 开关: `feature.fursuit.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/fursuits/{fursuitId}/logs` | 公开 | List fursuit logs (CARE_PRIVATE logs are strictly hidden from non-owners) |

### Gallery & @Fursona Claims

#### ArtworkController（9 个端点）

> 源码：[ArtworkController.java](../src/main/java/com/fuzstar/backend/gallery/controller/ArtworkController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/artworks` | JWT 登录 | Publish artwork/fursuit photo/con photo (enforces human-created declaration, multi-media & @fursona claims) · 开关: `feature.gallery.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/artworks/{id}` | 公开 | Get artwork detail with ordered media IDs and approved fursona tags |
| `PUT` | `/api/v1/artworks/{id}` | JWT 登录 | 开关: `feature.gallery.enabled` |
| `DELETE` | `/api/v1/artworks/{id}` | JWT 登录 | - |
| `GET` | `/api/v1/artworks` | JWT 登录 | Cursor-paginated public artworks feed (supports configured recommendation strategy and one-click chronological opt-out) · 开关: `feature.gallery.enabled` |
| `POST` | `/api/v1/artworks/claims/{claimId}/review` | JWT 登录 | Fursona owner approves or rejects an @fursona tag claim |
| `GET` | `/api/v1/artworks/drafts` | JWT 登录 | List current user's draft and scheduled artworks |
| `POST` | `/api/v1/artworks/{id}/publish` | JWT 登录 | Publish a draft or scheduled artwork immediately |
| `PUT` | `/api/v1/artworks/{id}/comments-settings` | JWT 登录 | Toggle comments on/off or pin a comment on an artwork |

### Identity, Privacy & Blocks

#### IdentityController（11 个端点）

> 源码：[IdentityController.java](../src/main/java/com/fuzstar/backend/identity/IdentityController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/me` | JWT 登录 | - |
| `GET` | `/api/v1/users/{username}/profile` | 公开 | Get public user profile (enforces privacy settings, birthday visibility, and bilateral block isolation) |
| `PUT` | `/api/v1/users/me` | JWT 登录 | Update profile (validates creatorRoles, interestTags, primaryFursonaId, and externalLinks whitelist) |
| `GET` | `/api/v1/users/me/notification-preferences` | JWT 登录 | Get current user's customizable notification preferences |
| `PUT` | `/api/v1/users/me/notification-preferences` | JWT 登录 | Update current user's customizable notification preferences |
| `GET` | `/api/v1/users/me/privacy` | JWT 登录 | - |
| `PUT` | `/api/v1/users/me/privacy` | JWT 登录 | - |
| `POST` | `/api/v1/blocks/{targetUserId}` | JWT 登录 | Block a user (bilateral hard isolation) |
| `DELETE` | `/api/v1/blocks/{targetUserId}` | JWT 登录 | - |
| `GET` | `/api/v1/blocks` | JWT 登录 | - |
| `POST` | `/api/v1/admin/invite-codes` | JWT 登录 | Generate an invite code |

### Media (RustFS S3)

#### MediaController（5 个端点）

> 源码：[MediaController.java](../src/main/java/com/fuzstar/backend/media/controller/MediaController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/media/upload` | JWT 登录 | Upload image (forces EXIF/GPS strip, optional tiled watermark, private RustFS bucket) · 开关: `feature.media.upload_enabled` · 限流: `ratelimit.upload_per_minute` |
| `POST` | `/api/v1/media/upload-clip` | JWT 登录 | Upload short clip or animated image (GIF/WebM/MP4) validated via ShortClipValidator · 开关: `feature.media.upload_enabled` · 限流: `ratelimit.upload_per_minute` |
| `POST` | `/api/v1/media/direct-upload/presign` | JWT 登录 | Issue a presigned S3 PUT URL for direct client upload · 开关: `feature.media.upload_enabled` · 限流: `ratelimit.upload_per_minute` |
| `POST` | `/api/v1/media/direct-upload/{uploadId}/complete` | JWT 登录 | Finalize a completed S3 direct upload and create a MediaAsset record · 开关: `feature.media.upload_enabled` |
| `GET` | `/api/v1/media/{mediaId}/urls` | JWT 登录 | Get short-lived presigned display & thumbnail URLs |

### Media Perceptual Hash Anti-Theft & Blocklist

#### MediaHashAdminController（4 个端点）

> 源码：[MediaHashAdminController.java](../src/main/java/com/fuzstar/backend/media/controller/MediaHashAdminController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/media-hashes/blocked` | JWT 登录 | - |
| `POST` | `/api/v1/admin/media-hashes/blocked` | JWT 登录 | Add a 16-hex perceptual dHash to the image blocklist |
| `DELETE` | `/api/v1/admin/media-hashes/blocked/{id}` | JWT 登录 | - |
| `GET` | `/api/v1/admin/media/similar` | JWT 登录 | Find uploaded images within Hamming distance threshold of a given dHash |

### Memorial Accounts

#### MemorialAccountController（5 个端点）

> 源码：[MemorialAccountController.java](../src/main/java/com/fuzstar/backend/identity/memorial/controller/MemorialAccountController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/memorials/{username}` | 公开 | View public memorial profile information for a memorialized account |
| `POST` | `/api/v1/memorials/requests` | JWT 登录 | Submit a memorialization or reversal request (requires four-eyes admin approval) · 开关: `feature.memorial_account.enabled` · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/admin/memorials/requests` | JWT 登录 | Admin: list memorial account requests |
| `POST` | `/api/v1/admin/memorials/requests/{id}/approve` | JWT 登录 | Admin: approve a memorial account request (strictly forbids self-approval) |
| `POST` | `/api/v1/admin/memorials/requests/{id}/reject` | JWT 登录 | Admin: reject a memorial account request |

### Memorial Accounts Phase 2 (Legacy Contacts, Tributes, Featured)

#### MemorialPhase2Controller（8 个端点）

> 源码：[MemorialPhase2Controller.java](../src/main/java/com/fuzstar/backend/identity/memorial/phase2/controller/MemorialPhase2Controller.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/memorials/legacy-contacts` | JWT 登录 | Designate a legacy contact for my account · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/memorials/legacy-contacts/{id}/respond` | JWT 登录 | Accept or decline a legacy contact invitation · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/memorials/legacy-contacts/me` | JWT 登录 | List my designated legacy contacts |
| `POST` | `/api/v1/memorials/{memorialUserId}/tributes` | JWT 登录 | Submit a flower or message tribute to a memorialized profile · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/memorials/{memorialUserId}/tributes` | 公开 | List visible tributes on a memorialized profile |
| `GET` | `/api/v1/memorials/{memorialUserId}/featured` | 公开 | List featured read-only items on a memorialized profile |
| `POST` | `/api/v1/admin/memorials/tributes/{tributeId}/review` | JWT 登录 | Admin: approve or reject a memorial tribute |
| `POST` | `/api/v1/admin/memorials/{memorialUserId}/featured` | JWT 登录 | Admin: add a featured read-only item to a memorialized profile |

### MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes

#### MfaController（7 个端点）

> 源码：[MfaController.java](../src/main/java/com/fuzstar/backend/security/mfa/MfaController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/mfa/status` | JWT 登录 | - |
| `POST` | `/api/v1/auth/mfa/totp/setup` | JWT 登录 | Generate a new TOTP secret and otpauth:// URI · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/mfa/totp/enable` | JWT 登录 | Verify TOTP code, enable 2FA, and issue 25-character emergency recovery codes · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/mfa/totp/disable` | JWT 登录 | Disable TOTP 2FA using a TOTP code or 25-character emergency recovery code · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/recovery-codes/regenerate` | JWT 登录 | Generate a fresh batch of 25-character emergency recovery codes (supports step-up verification) · 限流: `ratelimit.auth_per_minute` |
| `GET` | `/api/v1/auth/recovery-codes/status` | JWT 登录 | Get unused count and masked hints for emergency recovery codes |
| `POST` | `/api/v1/auth/recovery-codes/verify` | JWT 登录 | Verify and consume a single-use 25-character emergency recovery code · 限流: `ratelimit.auth_per_minute` |

### Moderation, Tasks, Sensitive Words & Audit

#### ModerationController（10 个端点）

> 源码：[ModerationController.java](../src/main/java/com/fuzstar/backend/moderation/controller/ModerationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/reports` | JWT 登录 | Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/admin/reports` | JWT 登录 | - |
| `POST` | `/api/v1/admin/reports/{id}/handle` | JWT 登录 | - |
| `GET` | `/api/v1/admin/moderation/tasks` | JWT 登录 | List moderation tasks queue (PENDING / APPROVED / REJECTED) |
| `POST` | `/api/v1/admin/moderation/tasks/{id}/claim` | JWT 登录 | Atomically claim a pending moderation task to prevent double review |
| `POST` | `/api/v1/admin/moderation/tasks/{id}/review` | JWT 登录 | Approve or reject a moderation task and update target entity status |
| `GET` | `/api/v1/admin/sensitive-words` | JWT 登录 | - |
| `POST` | `/api/v1/admin/sensitive-words` | ROLE_ADMIN | Add a dynamic sensitive word and reload in-memory cache immediately |
| `DELETE` | `/api/v1/admin/sensitive-words/{id}` | ROLE_ADMIN | - |
| `GET` | `/api/v1/admin/audit-logs` | JWT 登录 | List recent security and governance audit logs |

### Muted Tags & Keywords

#### MutedFilterController（3 个端点）

> 源码：[MutedFilterController.java](../src/main/java/com/fuzstar/backend/social/controller/MutedFilterController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/me/muted-filters` | JWT 登录 | - |
| `POST` | `/api/v1/users/me/muted-filters` | JWT 登录 | Add a muted TAG or KEYWORD filter for personal feed filtering |
| `DELETE` | `/api/v1/users/me/muted-filters/{id}` | JWT 登录 | - |

### Notification Channel Preferences & DND Quiet Hours

#### NotificationPreferenceController（2 个端点）

> 源码：[NotificationPreferenceController.java](../src/main/java/com/fuzstar/backend/social/preference/NotificationPreferenceController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/notifications/preferences` | JWT 登录 | Get my notification channel toggles, digest mode, and DND quiet hours |
| `PUT` | `/api/v1/notifications/preferences` | JWT 登录 | Update my notification channel toggles, digest mode, and DND quiet hours |

### Notifications

#### NotificationController（5 个端点）

> 源码：[NotificationController.java](../src/main/java/com/fuzstar/backend/social/controller/NotificationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/notifications/stream` | JWT 登录 | Subscribe to real-time notification SSE stream · 限流: `ratelimit.auth_per_minute` |
| `GET` | `/api/v1/notifications` | JWT 登录 | List notifications for current user |
| `GET` | `/api/v1/notifications/unread-count` | JWT 登录 | - |
| `POST` | `/api/v1/notifications/{id}/read` | JWT 登录 | 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/notifications/read-all` | JWT 登录 | 限流: `ratelimit.write_per_minute` |

### OAuth 2.1 / OIDC Client Admin

#### OidcClientAdminController（2 个端点）

> 源码：[OidcClientAdminController.java](../src/main/java/com/fuzstar/backend/security/idp/OidcClientAdminController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/oidc/clients` | JWT 登录 | Register an OAuth 2.1 + OIDC client (strictly enforces PKCE and exact redirect URIs) |
| `GET` | `/api/v1/admin/oidc/clients/{clientId}` | JWT 登录 | - |

### Open Group Chat (SSE + WebSocket Dual Transport)

#### GroupChatController（13 个端点）

> 源码：[GroupChatController.java](../src/main/java/com/fuzstar/backend/chat/controller/GroupChatController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/chat/capabilities` | 公开 | Get configured group chat transport mode and policy |
| `GET` | `/api/v1/chat/rooms` | JWT 登录 | List active public group chat rooms |
| `POST` | `/api/v1/chat/rooms` | JWT 登录 | Create a group chat room · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/chat/rooms/{roomId}/join` | JWT 登录 | Join a group chat room · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/chat/rooms/{roomId}/invite` | JWT 登录 | Invite a member into a private or managed group chat room · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/chat/rooms/{roomId}/leave` | JWT 登录 | Leave a group chat room |
| `POST` | `/api/v1/chat/rooms/{roomId}/ws-ticket` | JWT 登录 | Issue a single-use 30s WebSocket handshake ticket for this room · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages` | JWT 登录 | List recent messages in a group chat room |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages/sync` | JWT 登录 | Incremental delta sync: fetch messages strictly after afterId in ascending order |
| `POST` | `/api/v1/chat/rooms/{roomId}/messages` | JWT 登录 | Send a message to a group chat room (supports idempotent clientMsgId) · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/chat/rooms/{roomId}/messages/{messageId}` | JWT 登录 | Recall a message in a group chat room |
| `POST` | `/api/v1/chat/rooms/{roomId}/members/{userId}/mute` | JWT 登录 | Mute or unmute a member in a group chat room · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/chat/rooms/{roomId}/stream` | JWT 登录 | Subscribe to SSE real-time stream for a group chat room |

### Open Platform Public API (X-API-Key)

#### OpenApiController（4 个端点）

> 源码：[OpenApiController.java](../src/main/java/com/fuzstar/backend/developer/controller/OpenApiController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/open/v1/health` | X-API-Key | - |
| `GET` | `/api/open/v1/artworks` | X-API-Key | List public published artworks (requires X-API-Key with read:artworks) |
| `GET` | `/api/open/v1/fursonas/{id}` | X-API-Key | Get a public fursona profile (requires X-API-Key with read:fursonas) |
| `GET` | `/api/open/v1/conventions` | X-API-Key | List public convention wiki entries (requires X-API-Key with read:conventions) |

### Ops & Security Alert Webhooks

#### OpsWebhookController（3 个端点）

> 源码：[OpsWebhookController.java](../src/main/java/com/fuzstar/backend/ops/controller/OpsWebhookController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/admin/webhooks` | JWT 登录 | - |
| `POST` | `/api/v1/admin/webhooks` | JWT 登录 | - |
| `DELETE` | `/api/v1/admin/webhooks/{id}` | JWT 登录 | - |

### Passkey / WebAuthn (FIDO2)

#### WebAuthnController（6 个端点）

> 源码：[WebAuthnController.java](../src/main/java/com/fuzstar/backend/security/webauthn/WebAuthnController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/passkeys` | JWT 登录 | - |
| `DELETE` | `/api/v1/auth/passkeys/{id}` | JWT 登录 | - |
| `POST` | `/api/v1/auth/passkeys/register/options` | JWT 登录 | Issue WebAuthn registration challenge & RP metadata |
| `POST` | `/api/v1/auth/passkeys/register/verify` | JWT 登录 | Verify challenge and bind a Passkey/FIDO2 public key |
| `POST` | `/api/v1/auth/passkeys/login/options` | 公开 | Issue WebAuthn passwordless login challenge · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/auth/passkeys/login/verify` | 公开 | Verify signed WebAuthn assertion and issue session tokens · 限流: `ratelimit.auth_per_minute` |

### Penalties & Unban

#### PenaltyController（9 个端点）

> 源码：[PenaltyController.java](../src/main/java/com/fuzstar/backend/penalty/PenaltyController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/penalties/me` | JWT 登录 | List my penalties |
| `GET` | `/api/v1/penalties/pledge-template` | 公开 | Get current compliance pledge template for PLEDGE unban |
| `POST` | `/api/v1/penalties/{id}/unban/verify` | JWT 登录 | Unban via Email OTP verification · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/penalties/{id}/unban/password-reset` | JWT 登录 | Unban via Email OTP + password reset · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/penalties/{id}/unban/pledge` | JWT 登录 | Unban by signing compliance pledge · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/penalties/{id}/appeals` | JWT 登录 | Submit appeal against a penalty · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/admin/penalties` | JWT 登录 | Issue a penalty (BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION) |
| `POST` | `/api/v1/admin/penalties/{id}/lift` | ROLE_ADMIN | Manually lift a penalty |
| `POST` | `/api/v1/admin/penalties/appeals/{appealId}/review` | JWT 登录 | Approve or reject a penalty appeal |

### Personal Data Export (PIPL Compliance)

#### DataExportController（3 个端点）

> 源码：[DataExportController.java](../src/main/java/com/fuzstar/backend/identity/DataExportController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/account/data-export` | JWT 登录 | Export current user's personal data archive (JSON; excludes password/phone hashes) · 限流: `ratelimit.default_per_minute` |
| `POST` | `/api/v1/account/data-export/async` | JWT 登录 | Create an async ZIP personal data export archive uploaded to private S3 · 限流: `ratelimit.auth_per_minute` |
| `GET` | `/api/v1/account/data-export/jobs/{jobId}` | JWT 登录 | Get async data export job status and presigned download URL |

### Phone Binding SPI (Stores Hash Only)

#### PhoneVerificationController（2 个端点）

> 源码：[PhoneVerificationController.java](../src/main/java/com/fuzstar/backend/identity/sms/PhoneVerificationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/users/me/phone/send-otp` | JWT 登录 | Send SMS binding OTP via configured identity.sms.provider · 限流: `ratelimit.auth_per_minute` |
| `POST` | `/api/v1/users/me/phone/bind` | JWT 登录 | Verify SMS OTP and bind phone_hash only (no plaintext phone stored) · 限流: `ratelimit.auth_per_minute` |

### Pluggable Recommendation Engine SPI

#### RecommendationController（4 个端点）

> 源码：[RecommendationController.java](../src/main/java/com/fuzstar/backend/recommendation/controller/RecommendationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/feed/recommendations/capabilities` | 公开 | Get current recommendation strategy and opt-out settings |
| `GET` | `/api/v1/feed/recommendations/signals` | JWT 登录 | List my recorded interest signals |
| `POST` | `/api/v1/feed/recommendations/signals` | JWT 登录 | Record or update an interest signal for ranking · 限流: `ratelimit.write_per_minute` |
| `POST` | `/api/v1/feed/recommendations/rank` | JWT 登录 | Rank a batch of candidates with the configured strategy and transparent score reasons |

### Profile Showcase & Fursona Alternate Forms

#### ProfileAndFormsController（4 个端点）

> 源码：[ProfileAndFormsController.java](../src/main/java/com/fuzstar/backend/platform/controller/ProfileAndFormsController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/profile-showcase/fursonas/{fursonaId}/forms` | JWT 登录 | Add an alternate form / outfit tab to a fursona · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/profile-showcase/fursonas/{fursonaId}/forms` | 公开 | - |
| `PUT` | `/api/v1/profile-showcase/me` | JWT 登录 | Update current user's profile showcase (pinned artworks, badges, accent color) · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/profile-showcase/users/{userId}` | 公开 | - |

### Public Bootstrap Capabilities

#### BootstrapCapabilitiesController（1 个端点）

> 源码：[BootstrapCapabilitiesController.java](../src/main/java/com/fuzstar/backend/configcenter/BootstrapCapabilitiesController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/bootstrap` | 公开 | Aggregated first-load bootstrap payload for React SPA (15s cache) |

### Read-Only RSS Feeds

#### RssFeedController（2 个端点）

> 源码：[RssFeedController.java](../src/main/java/com/fuzstar/backend/community/controller/RssFeedController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/rss/artworks` | 公开 | RSS 2.0 feed of latest public approved artworks |
| `GET` | `/api/v1/rss/users/{username}` | 公开 | RSS 2.0 feed for a creator's public artworks |

### Reputation Ladder & Reporter Credibility

#### ReputationController（3 个端点）

> 源码：[ReputationController.java](../src/main/java/com/fuzstar/backend/risk/reputation/ReputationController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/reputation/me` | JWT 登录 | Get my current reputation score and ladder tier |
| `POST` | `/api/v1/admin/reputation/{userId}/adjust` | JWT 登录 | Admin: adjust a user's reputation score |
| `POST` | `/api/v1/admin/moderation/reporters/{userId}/outcome` | JWT 登录 | Admin/Mod: record report outcome to update reporter credibility and prevent abuse |

### RobotsTxtController

#### RobotsTxtController（1 个端点）

> 源码：[RobotsTxtController.java](../src/main/java/com/fuzstar/backend/compliance/web/RobotsTxtController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/robots.txt` | 公开 | - |

### Search - Faceted & Trending Tags

#### FacetedSearchController（2 个端点）

> 源码：[FacetedSearchController.java](../src/main/java/com/fuzstar/backend/platform/controller/FacetedSearchController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/search/trending-tags` | 公开 | Count-based trending public tags (uses PostgreSQL snapshot table when populated) |
| `GET` | `/api/v1/search/faceted` | 公开 | Multi-filter chronological search by kind, tag (PostgreSQL GIN), keyword (pg_trgm), and cursor |

### Search (Postgres + Reserved Elasticsearch SPI)

#### SearchController（1 个端点）

> 源码：[SearchController.java](../src/main/java/com/fuzstar/backend/search/SearchController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/search` | JWT 登录 | Search fursonas, artworks, and pure-info conventions (provider controlled by search.provider) · 开关: `feature.search.enabled` · 限流: `ratelimit.default_per_minute` |

### Search Synonyms & Query Expansion

#### SearchSynonymController（4 个端点）

> 源码：[SearchSynonymController.java](../src/main/java/com/fuzstar/backend/search/synonym/controller/SearchSynonymController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/search/synonyms/expand` | 公开 | Expand a fandom search term using configured synonyms |
| `GET` | `/api/v1/admin/search/synonyms` | JWT 登录 | Admin: list all search synonyms |
| `PUT` | `/api/v1/admin/search/synonyms` | JWT 登录 | Admin: create or update a search synonym group |
| `DELETE` | `/api/v1/admin/search/synonyms/{id}` | JWT 登录 | Admin: delete a search synonym group |

### Share Cards - oEmbed & OpenGraph

#### OEmbedShareController（2 个端点）

> 源码：[OEmbedShareController.java](../src/main/java/com/fuzstar/backend/platform/controller/OEmbedShareController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/oembed` | 公开 | Return oEmbed metadata for QQ/Discord/Telegram/Bluesky link previews |
| `GET` | `/api/v1/share/og/{type}/{id}` | 公开 | - |

### Share Cards (Aggregated Payload for React Rendering)

#### ShareCardController（2 个端点）

> 源码：[ShareCardController.java](../src/main/java/com/fuzstar/backend/card/ShareCardController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/users/{username}/card` | 公开 | Aggregated social introduction card (扩列名片) payload |
| `GET` | `/api/v1/fursonas/{id}/card` | 公开 | Aggregated fursona reference share card payload |

### Social (Light Public Interactions - Restricted Icebreaker DM)

#### SocialController（12 个端点）

> 源码：[SocialController.java](../src/main/java/com/fuzstar/backend/social/controller/SocialController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/social/follows/{targetUserId}` | JWT 登录 | 开关: `feature.social.enabled` · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/social/follows/{targetUserId}` | JWT 登录 | - |
| `POST` | `/api/v1/social/artworks/{artworkId}/like` | JWT 登录 | 开关: `feature.social.enabled` · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/social/artworks/{artworkId}/like` | JWT 登录 | - |
| `POST` | `/api/v1/social/artworks/{artworkId}/bookmark` | JWT 登录 | 开关: `feature.social.enabled` · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/social/artworks/{artworkId}/bookmark` | JWT 登录 | - |
| `GET` | `/api/v1/social/bookmarks` | JWT 登录 | List current user's bookmarked artworks |
| `POST` | `/api/v1/social/artworks/{artworkId}/comments` | JWT 登录 | Post a comment on an artwork · 开关: `feature.comment.enabled` · 限流: `ratelimit.write_per_minute` |
| `DELETE` | `/api/v1/social/comments/{commentId}` | JWT 登录 | - |
| `POST` | `/api/v1/social/comments/{commentId}/like` | JWT 登录 | Like a comment (updates like_count for HOT sorting) |
| `DELETE` | `/api/v1/social/comments/{commentId}/like` | JWT 登录 | Unlike a comment |
| `GET` | `/api/v1/social/artworks/{artworkId}/comments` | JWT 登录 | - |

### Species Taxonomy & Tag Aliases

#### TaxonomyController（5 个端点）

> 源码：[TaxonomyController.java](../src/main/java/com/fuzstar/backend/taxonomy/controller/TaxonomyController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/taxonomy/species` | 公开 | List enabled species taxonomy tree nodes |
| `POST` | `/api/v1/admin/taxonomy/species` | JWT 登录 | Create a species taxonomy node |
| `GET` | `/api/v1/taxonomy/tag-aliases` | 公开 | List configured tag synonym/alias mappings |
| `POST` | `/api/v1/admin/taxonomy/tag-aliases` | ROLE_MODERATOR | Create or update a tag alias mapping |
| `POST` | `/api/v1/taxonomy/normalize` | JWT 登录 | Normalize tag list via configured aliases · 限流: `ratelimit.default_per_minute` |

### Unified 5-Provider CAPTCHA SPI

#### CaptchaController（1 个端点）

> 源码：[CaptchaController.java](../src/main/java/com/fuzstar/backend/security/captcha/CaptchaController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/captcha/capabilities` | 公开 | Get active captcha provider, public key, and scene trigger modes |

### User Growth, Levels & Points

#### GrowthController（7 个端点）

> 源码：[GrowthController.java](../src/main/java/com/fuzstar/backend/growth/controller/GrowthController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/growth/me` | JWT 登录 | - |
| `POST` | `/api/v1/growth/checkin` | JWT 登录 | Perform daily check-in to earn configurable XP, points, and streak bonus · 限流: `ratelimit.write_per_minute` |
| `GET` | `/api/v1/growth/me/ledger` | JWT 登录 | - |
| `GET` | `/api/v1/growth/levels` | 公开 | - |
| `GET` | `/api/v1/growth/leaderboard` | 公开 | - |
| `PUT` | `/api/v1/growth/admin/levels/{levelNo}` | JWT 登录 | Dynamically configure a growth level threshold, title, badge, and perks |
| `DELETE` | `/api/v1/growth/admin/levels/{levelNo}` | JWT 登录 | Delete a custom growth level configuration (level 1 cannot be deleted) |

### Worlds (Lore Universes)

#### WorldController（5 个端点）

> 源码：[WorldController.java](../src/main/java/com/fuzstar/backend/world/controller/WorldController.java)

| 方法 | 路径 | 鉴权 | 说明 / 配置 |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/worlds` | JWT 登录 | Create a lore world / universe · 开关: `feature.worlds.enabled` |
| `GET` | `/api/v1/worlds` | JWT 登录 | 开关: `feature.worlds.enabled` |
| `GET` | `/api/v1/worlds/{slug}` | 公开 | 开关: `feature.worlds.enabled` |
| `POST` | `/api/v1/worlds/{worldId}/fursonas` | JWT 登录 | 开关: `feature.worlds.enabled` |
| `POST` | `/api/v1/worlds/members/{memberId}/review` | JWT 登录 | - |
