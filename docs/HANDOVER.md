# FuzzStar Backend 接手文档（人类 & AI 双读版）

> 本文档面向**新接手的人类工程师**与**AI 编程助手**。阅读完本文档（约 5 分钟）即可掌握仓库边界、架构流转、安全不变量、数据库演进、高频踩坑点与标准交付 SOP。

---

## 0. 速览卡（AI & 人类 30 秒必读）

| 项目 | 值 |
| :--- | :--- |
| **仓库定位** | 兽圈（Furry Fandom）文化社区纯后端服务（聚焦「设子/兽装档案 + 返图关联闭环」） |
| **根包** | `com.fuzstar.backend` |
| **技术栈** | Java 21 · Spring Boot 4.2.0 · Spring Security 7.0 · Spring Authorization Server (OAuth 2.1 + OIDC) · MyBatis-Plus 3.5.19 · Flyway (`V1`–`V41`) · PostgreSQL 17 · Redis 7 · Bucket4j · ShedLock · Micrometer · S3 / RustFS |
| **接口规模** | 92 Controllers · 519 Endpoints · 91 Tags · 33 Error Codes（详见 [API_REFERENCE.md](./API_REFERENCE.md)） |
| **JSON 库** | **Jackson 3**（`tools.jackson.databind.json.JsonMapper`）— 禁止注入 Jackson 2 `ObjectMapper` |
| **工作目录边界** | 仅修改 `FuzzStar_Backend`，**禁止修改兄弟仓库**（如 `h:\Community\Backend`） |
| **在线文档** | Swagger UI / OpenAPI 3 在 `prod` 默认关闭，仅 `dev` profile 开启 |

### 6 条不可突破的产品与合规红线

1. **纯 SFW（全年龄）**：禁止加入 NSFW 开关、标记或成人内容流程。
2. **纯人工原创（禁 AI）**：禁止 AI 生图/生成内容；上传必须携带人工原创声明；保留 `X-Robots-Tag: noai, noimageai` 与动态 `/robots.txt`。
3. **零支付 / 零交易 / 零票务**：禁止钱包、支付、担保、交易市场、约稿托管、展会购票；展会与装师目录仅做纯信息展示与 Wiki。
4. **受限破冰私信（无私信群聊 / 无开放收件箱）**：公开互动（评论、留言板、@提及、表态、免费同好聚会）仍为默认；1v1 私信仅限向未互关用户递 1 条纯文字，对方回复或回关后解锁完整对话，受「每人每日陌生人上限 + 单对永久仅一条」约束，禁群聊、破冰禁图/链接；未成年与成年↔未成年一律禁建会话，由 `feature.dm.enabled` 控制（默认关闭），未成年设置平台强制收窄。
5. **默认时间线排序**：禁止黑盒个性化推荐算法；默认 `CHRONOLOGICAL` / 纯计数统计。
6. **数据最小化**：禁止明文采集或存储身份证号；未成年人保护通过 `AgeVerificationGateway` SPI 与锁定出生年月实现。

### 接手前必读 4 个文件（按顺序）

1. [AGENTS.md](../AGENTS.md) — 强制工程约束与不可违反的安全/合规规则
2. [HANDOVER.md](./HANDOVER.md) — 本文档（架构、SPI、数据库账本、避坑清单）
3. [API_REFERENCE.md](./API_REFERENCE.md) — 全量自动生成的 API 参考文档
4. [FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md) — React 跨顶级域名对接指南（含 DPoP）

---

## 1. 系统架构与领域包地图

### 1.1 请求与异步事件流转图

```mermaid
flowchart LR
    Client["React 前端 / 开放平台 / 管理后台"] --> Filters["Filter 链<br/>TraceId · ResponseIntegrity · Idempotency · JwtAuthenticationFilter(Bearer/DPoP)"]
    Filters --> Interceptors["Interceptor<br/>DynamicRateLimit · GlobalMuteAndMinor"]
    Interceptors --> Controllers["RestControllers<br/>@PreAuthorize · @RequireFeature · @RateLimit"]
    Controllers --> Services["领域 Services<br/>AbacPolicyEngine · DynamicConfigService · AuditLogService"]
    Services --> PG[("PostgreSQL 17<br/>Flyway V1-V41")]
    Services --> Redis[("Redis 7<br/>配置缓存 · Session · RateLimit · PubSub · CounterBuffer")]
    Services --> S3[("S3 / RustFS<br/>私有桶 + 预签名 URL")]
    Services --> Outbox["Transactional Outbox<br/>domain_event_outbox"]
    Outbox --> MQ["MessageQueueRouter<br/>LOCAL_OUTBOX / REDIS_STREAM / KAFKA / RABBITMQ / ROCKETMQ"]
```

### 1.2 顶层包职责对照表（`com.fuzstar.backend.*`）

| 包名 | 职责说明 |
| :--- | :--- |
| `admin` | 后台治理统计与分析（`AdminAnalyticsController`） |
| `audit` | 审计日志查询与哈希链完整性校验 |
| `card` | 公开分享卡片（白名单字段投影） |
| `common` | 统一响应 `ApiResponse`、`ErrorCode`、异常处理、限流、客户端 IP 解析、TraceId/幂等/签名 Filter、MyBatis TypeHandler、**`common.mq`（MQ SPI 路由器与 5 个适配器）**、**`common.outbox`（Transactional Outbox + DLQ 管理）**、**`common.cluster`（Redis Pub/Sub 集群同步总线）** |
| `community` | 社区公告、规范版本确认、徽章（`community_badges` / `user_badges`）、关注流、合创、RSS、`GET /api/v1/users/{userId}/all-badges` |
| `compliance` | 未成年人保护、双人四眼审批、版权下架与反通知、法律协议重签、透明度报告、`/robots.txt` |
| `config` | Spring 基础设施配置（MyBatis-Plus、OpenAPI、Redis、S3、ShedLock、WebMvc、`ProductionSecretGuard`、`DevSeedRunner`） |
| `configcenter` | `system_configs` 动态配置中心、Redis 缓存、灰度开关（`isFeatureEnabledForUser`）、`/api/v1/bootstrap` |
| `convention` | 展会 Wiki、展期日程表、收藏、打卡与年度回顾 |
| `creator` | 创作者纯展示约稿板/排单、展会返图认领、外部社媒绑定与 SSRF 安全挑战验证 |
| `culture` | 社区文化扩展能力 |
| `developer` | 开放平台、开发者应用、API Key、Webhook 投递（SSRF 防护 + 重试）、`/api/open/v1/**` |
| `ecosystem` | 兽设色卡（`ColorPaletteAndCareService`）、兽装养护日志、参展清单、社团、交换活动、作品溯源、多语言翻译 |
| `engagement` | 内容警示（CW）、轮播图、投票、表态、合集、留言板、装师目录与 WIP、同好聚会 |
| `forum` | 论坛套件（版块、版主、主题帖、楼层回帖、行级锁楼层分配、Markdown/HTML 富文本净化、信任等级 TL0–TL4、Wiki、投票、慢速模式、合并/拆分、匿名可溯源、RSS） |
| `fursona` | 兽设（Fursona）与兽装（Fursuit）核心档案、热点图标注、版本历史、关系网 |
| `gallery` | 作品发布、草稿/定时发布（ShedLock）、相册、批量导入、合创与兽设/兽装标签关联 |
| `growth` | 动态等级曲线（`growth_level_configs`）、积分流水、每日签到、展会社区投稿/主办方认领、创作者认证中心 |
| `identity` | 用户资料、隐私设置、拉黑、通知偏好、一键注销冷静期、同步/异步 ZIP 数据导出、`identity.sms` 多云短信预留 |
| `mail` | 数据库驱动的自定义邮件模板（`email_templates`）与动态 SMTP 配置 |
| `media` | 媒体上传、EXIF 剥离、缩略图、防盗设平铺水印、短片魔数校验、S3 直传预签名、`MediaAccessGuard` / `MediaOwnershipGuard` |
| `moderation` | 举报、审核队列（原子抢锁认领 `claim`）、敏感词 DFA、内容申诉、审计链 `AuditLogService` |
| `ops` | 360 诊断、敏感词 Dry-Run、运维 Webhook、指标扩展 `FuzzStarMetrics`、Redis 写缓冲 `CounterBufferService` |
| `penalty` | 处罚引擎（`BAN` / `MUTE` / `FORCE_OFFLINE` / `FEATURE_RESTRICTION`）、6 种解封方式、封禁联动隐藏近期作品 |
| `platform` | 主页展示柜（`ProfileAndFormsController`）、兽设多形态切换、oEmbed 分享卡片、热搜标签聚合快照 |
| `prompt` | 非商业主题创作活动（Prompts） |
| `search` | 可插拔搜索网关（`PostgresSearchGateway` 默认 + `ElasticsearchSearchGateway` 预留）与 `pg_trgm` / GIN 分面检索 |
| `security` | `SecurityConfig`、JWT + 持久化 Session Family、RFC 9449 DPoP、Step-Up 二次认证、MFA（TOTP + 25 位恢复码）、WebAuthn Passkeys、OAuth 2.1 / OIDC IdP、DB 持久化 JWK 轮换、Fail-Closed ABAC、PII 加密 |
| `social` | 评论（点赞、HOT/LATEST 排序、楼中楼、cursor 分页）、作品互动、关注、屏蔽词、通知聚合与 SSE 推送 |
| `taxonomy` | 物种分类树与标签别名 |
| `world` | 世界观设定集与关联兽设 |

---

## 2. 认证、持久化会话与纵深安全体系

1. **持久化 JWT + Session Family（后端/Redis 重启不掉登录）**：
   - Access Token 为短期 JWT（由 DB 持久化轮换的 `idp_jwk_keys` 签发，重启不失效）。
   - Refresh Token 采用 **Redis + PostgreSQL 双写**（`user_session_families` / `user_refresh_tokens`），支持轮换与重放检测（`TOKEN_REUSE_DETECTED` 直接吊销整条家族）。
   - 刷新 Cookie 通过 `RefreshCookieCipher` AES-256-GCM 加密。
2. **RFC 9449 DPoP（防 JWT 盗用）**：
   - 由 `auth.dpop.mode` 动态控制（默认 `OPTIONAL`，可切 `REQUIRED`）。
   - `DpopProofService` 校验 ES256/RS256 签名、`htm`、`htu`、`iat`、`ath` 与 Redis `jti` 防重放，绑定 `user_session_families.dpop_jkt` 与 JWT `cnf.jkt`。
3. **高危操作 Step-Up 二次认证**：
   - 受 `security.stepup.enforce_high_risk` 控制，已接入动态配置、邮件/短信后台配置、账号注销、OIDC Client 管理。
4. **MFA & Passkeys**：
   - 支持 TOTP、**25 位应急恢复码** 与 WebAuthn Passkeys；TOTP 密钥经 `TotpSecretCipher` 加密落库。
5. **跨域 CORS**：
   - 动态读取 `auth.cors.allowed_origins`（支持跨顶级域名 React 部署），**严格拒绝通配符 `*`**。
6. **Fail-Closed ABAC 与数据防泄露**：
   - 统一使用 `AbacPolicyEngine.canView(...)` / `canViewArtwork(...)`，未知可见性一律拒绝。
   - `SecurityConfig.java` 中 `.authenticated()` 规则必须写在更宽泛的 `permitAll()` GET 通配符之前（如 `/api/v1/artworks/drafts`）。
7. **SSRF 与外呼安全**：
   - 所有用户/管理员提供的外呼 URL 必须经过 `OpsWebhookService.validateSafeUrl(...)`（强制 HTTPS、解析后 IP 黑名单校验、`HttpClient.Redirect.NEVER`）。
8. **审计哈希链**：
   - 敏感后台、处罚、认证与合规操作统一调用 `AuditLogService.record(...)`（PG 事务咨询锁防并发分叉）。

---

## 3. 动态配置中心与可插拔 SPI

### 3.1 `system_configs` 与灰度开关

- 所有阈值、开关、限流、TTL、模板、CORS 均存放在 PostgreSQL `system_configs`（Redis 缓存，后台修改即时失效）。
- `DynamicConfigService.isFeatureEnabledForUser(configKey, userId)` 支持 4 种动态值：
  - `true` / `false` — 全量开/关
  - `ALLOWLIST:1,2,3` — 指定用户 ID 白名单
  - `ROLLOUT:25` — 按 `userId` 稳定哈希放量 25%

### 3.2 六大可插拔 SPI

| SPI / 入口 | 默认实现 | 预留 / 扩展实现 | 关键配置前缀 |
| :--- | :--- | :--- | :--- |
| **MQ 网关**（`MessageQueueGateway` / `MessageQueueRouter`） | `LocalOutboxMessageQueueGateway` | `REDIS_STREAM` / `KAFKA` / `RABBITMQ` / `ROCKETMQ` | `mq.provider`、`outbox.*` |
| **搜索引擎**（`SearchEngineGateway`） | `PostgresSearchGateway`（`pg_trgm` + GIN） | `ElasticsearchSearchGateway` | `search.*` |
| **短信服务**（`identity.sms`） | 本地/Mock | 阿里云短信（认证/服务）、短信宝、腾讯云短信 | `sms.*` |
| **邮件模板**（`EmailTemplateService`） | 数据库 `email_templates` + SMTP | 支持 `{{var}}` 变量渲染（自动 HTML 转义） | `mail.*` |
| **内容安全**（`ContentSafetyGateway`） | `SensitiveWordSafetyAdapter`（DFA + jsoup） | 可扩展第三方机审网关 | `moderation.*` |
| **对象存储**（`StorageService`） | S3 API（RustFS `forcePathStyle=true`） | 任意 S3 兼容云存储（支持客户端预签名直传） | `media.*` |

---

## 4. 数据库演进账本（Flyway V1–V41）

> **铁律**：严禁修改已落地的 `V1`–`V41` 迁移文件！任何新表/字段/默认配置必须新建 `V42__<desc>.sql`（默认配置用 `ON CONFLICT (config_key) DO NOTHING`）。

| 版本 | 核心内容 |
| :--- | :--- |
| `V1` | 配置中心 `system_configs`、用户身份、账号注销 |
| `V2` | OAuth 2.1 / OIDC IdP 注册客户端与授权记录 |
| `V3` | 媒体资产、防盗设水印配置 |
| `V4` | 兽设（Fursona）与兽装（Fursuit）档案 |
| `V5` | 作品画廊（Gallery）与展会 Wiki |
| `V6` | 社交关系、评论、互动与通知 |
| `V7` | 审核工单、举报、处罚引擎（含保证书/申诉）与审计日志 |
| `V8` | 扩展用户常用资料字段 |
| `V9` | 社区扩展功能（相册、世界观、主题活动、分类学等） |
| `V10` | 审计日志哈希链 |
| `V11` | 社区文化与安全套件（规范、公告、徽章、MFA 等） |
| `V12` | 持久化会话（Session Family）、功能开关与安全加固 |
| `V13` | 内容申诉、展会日程、WebAuthn Passkeys 与数据保留策略 |
| `V14` | 安全与合规套件（未成年人保护、四眼审批、版权下架、法律重签） |
| `V15` | 社区互动 V15（CW 警示、投票、合集、留言板、装师目录、聚会等） |
| `V16` | 文化生态 V16（色卡、养护日志、参展清单、溯源、多语言） |
| `V17` | 开发者开放平台与运维工具（App、API Key、Ops Webhook） |
| `V18` | 开发者 Webhook 投递记录表 |
| `V19` | 展会社区投稿/主办方认领、创作者认证中心、动态成长等级与积分 |
| `V20` | 动态邮件 SMTP 配置与数据库自定义邮件模板 |
| `V21` | 多云短信供应商配置预留（阿里云/短信宝/腾讯云） |
| `V22` | RFC 9449 DPoP（`user_session_families.dpop_jkt`）与令牌吊销配置 |
| `V23` | `pg_trgm` + GIN 索引、约稿展示板、返图认领、社媒绑定、异步导出与热搜快照 |
| `V24` | 通知聚合字段、`comment_likes`、审核工单抢锁认领、`domain_event_outbox` 与 MQ 动态配置 |
| `V25` | 受限破冰私信（默认关闭 `feature.dm.enabled=false`、回复/回关解锁、未成年人隔离与举报） |
| `V26` | 完整论坛套件（版块/版主/主题/楼层/信任等级 TL0–TL4/Wiki/投票/慢速模式/合并拆分/RSS/匿名可溯源） |
| `V27` | 论坛双模式富文本支持（`content_format`：`HTML` + `MARKDOWN`，`jsoup` 白名单净化） |
| `V28` | 扫码登录（Redis 短周期状态机 + 2s 短轮询 + SSE + 可配数字确认码 + 可选 Step-Up + DPoP） |
| `V29` | 纪念账号一期 MVP（默认关闭 `feature.memorial_account.enabled=false`、双人复核、全链路 `MEMORIALIZED` 拦截） |
| `V30` | 可控管理操作强制 TOTP Step-Up（`AdminTotpStepUpInterceptor`）与动态自定义角色/权限 RBAC（`rbac_*` 表、`@rbac.hasPerm(...)`） |
| `V31` | 全量管理端 Controller 细粒度 `@rbac.hasPerm(...)` 权限点补齐与接线（11 个新增权限键），扩展跨用户 IDOR CI 矩阵 |
| `V32` | 论坛 v2（草稿、编辑锁、编辑修订历史 `forum_post_edit_revisions`、订阅）、纪念账号二期扩展与搜索同义词 |
| `V33` | 私信内部卡片引用、已读回执、SSE 推送（Redis Pub/Sub `fs:dm:broadcast`）、设备标签与 MQ 适配配置 |
| `V34` | 创作者公开排单看板（`creator_schedule_slots`）与约稿队列双向同步 |
| `V35` | 开放群聊（SSE + Jakarta WebSocket、短周期 `ws-ticket`、未成年人隔离、私密邀请码、敏感词/链接拦截、Redis Pub/Sub） |
| `V36` | 可配置个性化推荐引擎 SPI（支持 `?chronological=true` 回到纯时间线，过滤多跳屏蔽词） |
| `V37` | 腾讯云 eKYC（`GetDetectInfoEnhanced` + `/complete`）、风控规则引擎与 5 供应商人机验证 SPI（天御/CF/GeeTest v4/reCAPTCHA/hCaptcha） |
| `V38` | P2 大厂深度套件：腾讯云 TMS/IMS 机审 SPI、群聊 `clientMsgId` 幂等与 `/messages/sync`、兽设转移溯源链、作品合创署名单 `artwork_collab_credits`、创作者数据洞察与后台批量清理 |
| `V39` | 深度业务逻辑套件：CW 折叠警示与系列/合集、关注关系分层、兽设转移规则/冷却期/冻结与关系图谱、返图标签争议、动态信誉阶梯与举报人可信度（防滥用静默）、通知渠道偏好与免打扰时段（DND）、审核工单内部备注与标准话术模板 |
| `V40` | 市级展会地图（无精确经纬度）与默认全关的受限同城扩列地图（强制鉴权、分页/深度/跨城日限、`robots.txt` 与 `X-Robots-Tag` 反爬） |
| `V41` | 扩列广场、可解释匹配算法（同城/同省/标签/物种/共同展会/活跃权重可配）、顶置冷却（`map_bumped_at`）、邮箱验证门槛、未成年人对成年人隐藏开关与后台单独下架审计 |

---

## 5. 本地开发、测试与 CI 门禁手册

### 5.1 本地启动与常用命令

```bash
# 1. 启动 PostgreSQL 17 + Redis 7 + RustFS + Mailpit
docker compose up -d

# 2. 启动后端（dev profile 会默认开启 Swagger UI 与种子数据）
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# 3. 静态安全与规范审计（零依赖 Node 脚本）
node scripts/audit-code.mjs

# 4. 重新生成全量 API 文档（改过控制器后必跑）
node scripts/generate-api-docs.mjs

# 5. 运行单元测试（本地默认跳过 CI_INTEGRATION 测试）
mvn -B test

# 6. 运行真实 PostgreSQL 17 + Redis 7 集成测试（与 GitHub Actions 一致）
CI_INTEGRATION=true mvn -B test -Dtest=FuzzStarCiIntegrationTest

# 7. 打包可执行 JAR
mvn -B package -DskipTests
```

> **Windows PowerShell 5.1 提醒**：不要使用 `&&` 或 `||`，请用 `;` 分隔命令。  
> **示例**：`node scripts/audit-code.mjs; mvn -B test`

### 5.2 `dev` vs `prod` 关键差异

- **Swagger / OpenAPI**：`application.yml` 默认关闭 `springdoc.api-docs.enabled` 与 `springdoc.swagger-ui.enabled`；仅在 `dev` profile 开启。
- **生产密钥门禁**：`ProductionSecretGuard` 在非 `dev` 环境下会阻止使用弱默认密钥启动。
- **CI 门禁（`.github/workflows/ci.yml`）**：包含 `unit-tests`、`integration-tests`（PG17 + Redis7）、`performance`、`security-gate` 与 `sync-check`，不得削弱或跳过。

---

## 6. 高频踩坑点与避坑清单（人类 & AI 必看）

1. **MyBatis `@MapperScan` 漏扫**
   - `FuzzStarApplication` 扫描 `com.fuzstar.backend.**.mapper` 与 `com.fuzstar.backend.common.outbox`（后者为历史特例）。
   - **所有新增 `@Mapper` 接口必须放在 `.mapper` 子包下**，否则 Spring 启动会报 `No qualifying bean`。
2. **ShedLock `@SchedulerLock` 返回值**
   - 被 `@SchedulerLock` 标注的定时任务方法**必须返回 `void`**，返回 `int`/`boolean` 等基本类型会在运行时抛 `LockingNotSupportedException`。
3. **Jackson 3**
   - 本项目使用 Spring Boot 4.2 自带的 Jackson 3：`tools.jackson.databind.json.JsonMapper`，不要引入 `com.fasterxml.jackson.databind.ObjectMapper`。
4. **PostgreSQL 数组 / JSONB 实体映射**
   - 必须添加 `@TableName(value = "...", autoResultMap = true)`，并显式指定 `StringArrayTypeHandler` / `LongArrayTypeHandler` / `JsonbStringTypeHandler`。
5. **MyBatis-Plus 单测坑**
   - `LambdaUpdateWrapper` 在无 Spring 上下文的纯 Mockito 单测里容易报 lambda 缓存错误；简单原子更新可优先使用 `UpdateWrapper<T>`（字段名字符串）。
6. **`Map.of(...)` 空值坑**
   - 审计日志、返回值组装遇到可能为 `null` 的字段（如单测 mock 未填 ID）时，使用 `LinkedHashMap` 替代 `Map.of`。
7. **Spring Boot 4.2 严格属性绑定**
   - 不要在 `application.yml` 写入未经验证的属性（例如 Tomcat 分片限制是 `server.tomcat.max-part-count`）。
8. **隐私与 ABAC 对齐**
   - 对兽设/兽装子资源（色卡、养护日志、多形态、分享卡）做读取时，除了校验资源自身 `visibility`，还必须校验拥有者是否已注销/待注销以及 `UserPrivacySetting.profileVisibility`。

---

## 7. 文档索引与变更交付 SOP

### 7.1 文档索引

| 文档 | 受众 | 用途 |
| :--- | :--- | :--- |
| [AGENTS.md](../AGENTS.md) | AI / 人类 | 强制工程红线与约束 |
| [HANDOVER.md](./HANDOVER.md) | AI / 人类 | 本文档：架构、SPI、DB 账本、踩坑清单 |
| [API_REFERENCE.md](./API_REFERENCE.md) | AI / 人类 | 自动生成的全量 API 与错误码手册 |
| [FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md) | 前端 / AI | React 跨域名对接与 DPoP 接入指南 |
| [FRONTEND_STANDARDS.md](./FRONTEND_STANDARDS.md) | 前端 / AI | 前端开发规范（反屎山 / AI 强制约束） |
| [OPEN_PLATFORM_GUIDE.md](./OPEN_PLATFORM_GUIDE.md) | 第三方 / AI | 开放平台、API Key、Webhook 与 OAuth 2.1 指南 |
| [PRODUCTION-LINE-WORKFLOW.md](./PRODUCTION-LINE-WORKFLOW.md) | 人类 / AI | 生产线审核与修复记录 |

### 7.2 标准变更交付 7 步 SOP

1. 阅读 `AGENTS.md` 与相关领域代码，确认未触碰产品红线且不硬编码配置。
2. 如需改表或新增配置，新建 `V<N>__<desc>.sql`（不改历史迁移）。
3. 实现 Controller/Service/Mapper（新 Mapper 放 `.mapper` 包；写接口加 `@RateLimit` 与归属校验；敏感操作写 `AuditLogService`）。
4. 补充**单元测试** + `FuzzStarCiIntegrationTest` **真实实体集成测试**。
5. 若修改了控制器路由或注解，运行 `node scripts/generate-api-docs.mjs` 更新 `docs/API_REFERENCE.md`。
6. 运行 `node scripts/audit-code.mjs`（必须 `0 findings`）与 `mvn -B test`（必须 `0 failures, 0 errors`）。
7. 提交推送并确认 GitHub Actions 全绿。
