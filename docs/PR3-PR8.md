# PR3–PR8 交付说明（Java 21 + Spring Boot，保持原语言与原架构）

对应需求：PR3 原语言提升访问速度/减轻服务器压力；PR4 加固数据接口/企业级防篡改；PR5 极高速度响应；PR6 检查 SMTP 并美化发件页面（参考 Claude 邮件 1–4）；PR7 同类代码减负；PR8 检查其他漏洞及 bug。

## PR3 / PR5：访问速度与服务器压力

- 开启 HTTP 响应压缩（`server.compression.*`，JSON/JS/HTML/文本/SVG，≥1KB）。
- 新增 `PublicContentCache`（Caffeine，公共非个性化 GET 30 秒缓存，写路径按前缀失效）：fursona 列表/公开详情、fursuit 公开详情、artwork feed、convention 列表/详情、评论列表。
- 新增 `AuthStateCache`（Caffeine，用户 5 秒、惩罚列表 10 秒）；`JwtAuthenticationFilter` 与 `PenaltyGuardService` 不再每个认证请求打两次 DB。
- `PenaltyGuardService.listActive` 改为只读过滤过期惩罚，读路径不再 `UPDATE`；过期落库交给既定定时任务并批量清缓存。
- `DynamicConfigService` 增加 5 秒 L1 本地缓存 + 10 秒公共配置缓存；更新配置时同时清 Redis 与本地缓存。
- 所有写路径（创建 fursona/fursuit/artwork/comment、罚款、删除账号、配置更新等）主动失效相关缓存，避免脏读。
- `RefreshTokenService.rotate` 改为 Redis Lua 原子 `HGET/HSET/EXPIRE`，修复并发刷新竞态与重复签发。

## PR4：数据接口加固与防篡改

- 新增 `ResponseIntegrityFilter`：对 `/api/**` JSON 响应计算 HMAC-SHA256，签名规范为 `method\nrequestURI\ntraceId\n` + 原始响应体，返回头：
  - `X-FuzzStar-Signature: v1=<hex>`
  - `X-FuzzStar-Signature-Alg: HMAC-SHA256`
  - 通过环境变量 `FUZZSTAR_INTEGRITY_KEY` 配置密钥；留空时自动关闭签名（便于本地开发）。
- 新增审计哈希链（V10 迁移）：`audit_logs` 增加 `trace_id`、`prev_hash`、`entry_hash`；每条审计记录包含前一条哈希并计算自身 SHA-256，写入时使用 PostgreSQL 事务级 advisory lock 串行化，防并发分叉。
- `AuditService` 写入注册、密码/OTP 登录、登出、会话吊销、罚款/申诉/解封、内容发布、评论、举报处理、配置修改、注销申请/取消等事件；`ip_hash` 仅存哈希，不存明文 IP。
- 新增管理员校验接口：`GET /api/v1/admin/audit/verify`（仅 ADMIN，重算整条链并返回 `valid/checked/firstBrokenId/lastHash`）；`GET /api/v1/admin/audit`（ADMIN/MODERATOR）。
- 新增 `TraceIdFilter`：只接受 `[A-Za-z0-9._-]{8,64}` 的入站 `X-Trace-Id`，否则生成随机 ID，写入 MDC/响应头。
- 新增 `ClientIpResolver`：仅当直连 peer 属于 `TRUSTED_PROXIES`（IP/CIDR 列表）时解析 `X-Forwarded-For`，默认空列表即完全忽略 XFF，防止伪造 IP 绕过限流。
- `DynamicRateLimitInterceptor` 接入 `ClientIpResolver`。
- CORS 禁止通配符 origin：凭据开启时只允许配置中的显式 `http(s)` origin（丢弃 `*` 与含通配符的 pattern）。
- 登出清理 refresh cookie 与写入一致，带 `HttpOnly/Secure/SameSite`。
- 管理员/权限接口保持 Spring Security `@PreAuthorize` 与方法级权限。

## PR6：SMTP 检查与品牌邮件页面

- SMTP 配置新增 `MAIL_SMTP_SSL`、连接/读/写超时（默认 5s/8s/8s），兼容 STARTTLS 与 SMTPS。
- OTP 邮件从纯文本升级为 HTML + 纯文本 alternative（`MimeMessageHelper`），模板 `EmailTemplateService` 参考 Claude 截图风格：
  - 米白画布 `#f5f2ea`、橙色 `✷` 标 `#d97757`、衬线大标题、黑色 `#141413` CTA 按钮、验证码卡片、极简页脚；
  - 按 `REGISTER/LOGIN/DELETE_ACCOUNT/UNBAN_VERIFY/PASSWORD_RESET` 输出中文文案；
  - 所有动态值 HTML 转义，防注入；
  - 发送失败自动清理冷却与 OTP，避免用户被锁；冷却占用改为 Redis `setIfAbsent` 原子操作；验证码比较保持常量时间。
- 配置项：`PUBLIC_URL`（品牌链接与按钮跳转）。

## PR7：同类代码减负

- 统一 `ApiResponse`/`BusinessException` 路径，抽取：
  - `AuthStateCache` / `PublicContentCache` 共用 Caffeine 缓存层；
  - `ClientIpResolver` 统一 IP 解析，移除限流器中重复 XFF 逻辑；
  - `EmailTemplateService` 集中所有 OTP 邮件文案与布局；
  - `AuditService` 集中哈希链与审计字段生成。
- 本次后端改造没有搬移语言/框架；保持 Java 21 + Spring Boot 4.2 + MyBatis-Plus + Redis + PostgreSQL。旧前端的“1000KB→500KB”指标属于前端打包体积，本次后端仓库不做虚假声明；后端以减少每请求 DB/Redis 往返和复用代码为主。

## PR8：其他漏洞与 bug 修复

- 刷新令牌并发轮换竞态：Lua 原子状态检查与标记，旧 token 重放仍整族吊销。
- 登录账号枚举/时序：未知用户仍执行一次 Argon2 校验（固定 dummy hash）；邮箱登录统一 trim + 小写；注册先规范化邮箱再消费 OTP。
- `Fursona`/`Fursuit`/`Artwork`/`Convention`/`Moderation`/`Comment`/`Follow`/隐私设置等接口补齐枚举白名单、长度/数量上限、JSON 结构校验、存在性与归属校验；禁止关联他人 fursona、评论不存在的作品/跨作品 parent、举报非法 target/reason、重复处理已结案举报、非法 slug/日期/URL。
- 图片处理：解码前用 `ImageIO ImageReader` 读取头部宽高，先做尺寸/像素总数上限检查，防像素炸弹 OOM；随后仍全量重编码去元数据。
- 水印 label 限长 64 且拒绝控制字符。
- 罚款接口：处罚类型/受限功能/解封方式/目标用户存在性校验；`FORCE_OFFLINE`/`BAN` 仍递增 securityVersion 并吊销全部刷新令牌；写操作后清缓存使封禁立即生效。
- 全局异常处理补齐 malformed JSON/类型不匹配/缺参 400、405、404 映射，避免 500 泄漏。
- 账号注销/取消/执行后清用户缓存，确保状态立即生效；公开接口缓存只缓存 PUBLIC + APPROVED 数据，匿名请求不会命中私有数据。
- Spring Security 过滤链下 `/api/v1/auth/**` 公开端点保持原样；新增审计接口需要 ADMIN/MODERATOR 角色。

## 配置项（环境变量）

| 变量 | 说明 | 默认 |
|---|---|---|
| `FUZZSTAR_INTEGRITY_KEY` | JSON 响应 HMAC 密钥；留空关闭 | 空 |
| `TRUSTED_PROXIES` | 信任反代 IP/CIDR，逗号分隔；留空忽略 XFF | 空 |
| `PUBLIC_URL` | 邮件品牌链接域名 | `https://fuzzstar.org` |
| `MAIL_SMTP_SSL` | 是否启用 SMTPS | `false` |
| `MAIL_SMTP_CONNECTION_TIMEOUT` | SMTP 连接超时 ms | `5000` |
| `MAIL_SMTP_READ_TIMEOUT` | SMTP 读超时 ms | `8000` |
| `MAIL_SMTP_WRITE_TIMEOUT` | SMTP 写超时 ms | `8000` |

## 测试与验证

- 新增单测：`EmailTemplateServiceTest`、`EmailOtpServiceTest`、`ResponseIntegrityFilterTest`、`TraceIdFilterTest`、`ClientIpResolverTest`、`AuditServiceTest`、`DynamicRateLimitInterceptorTest`、`AuthServiceTest`、`PerformanceBenchmarkTest`，扩充 `RefreshTokenServiceTest`、`PenaltyServiceTest`、`ImageSanitizerPipelineTest`。
- CI（`.github/workflows/ci.yml`）：单元测试 job → PostgreSQL 17 + Redis 7 集成测试 job → 打包 → 单次性能回归 job（不做反复 20 轮复测）。
- 本地验证：`mvn test`（单元测试单次验证）与 `mvn -B -Dtest=PerformanceBenchmarkTest test`（性能基线）；批量复测交由 GitHub Actions。
- 影响面复查：仅修改 `FuzzStar_Backend`；未触碰 `FuzzStar_Web_Frontend`；数据库变更仅为 V10 对 `audit_logs` 增加列与索引，向后兼容旧数据（默认空字符串）；新配置均有默认值，未配置时签名关闭、XFF 忽略、SMTP 行为兼容。

## 安全追加修复与同步守卫

- Refresh Token Cookie 使用 AES-256-GCM 应用层加密（`v1.<base64url(iv||ciphertext||tag)>`），动态配置 Cookie 名，`SameSite=None` 强制 `Secure`，登出解密读取并撤销对应会话。
- 改密/OTP 重置密码后立即驱逐 `AuthStateCache`；短信绑定增加原子冷却、失败次数上限与常量时间校验。
- 审计哈希链兼容 V10 迁移前的旧 `audit_logs` 行，不会因旧数据误报断链。
- 每次修改前运行 `bash scripts/sync-main.sh` 同步最新 `origin/main`；CI `Branch Up To Date With Main` job 校验 PR 分支包含最新主分支。
- 环境变量新增 `FUZZSTAR_COOKIE_ENCRYPTION_KEY`（未配置时从 `JWK_MASTER_KEY` 域分离派生）。
