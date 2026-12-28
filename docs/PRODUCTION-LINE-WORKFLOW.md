# FuzzStar Backend · 产线工序 → 开发流程对照

版本：`0.1.0-SNAPSHOT` · 需求编号：`FSB-2026-12-26-01` · 对应 2026-12-26 公开仓库安全与交付批次。

| 产线工序 | 开发侧落地 | 本项目对应文件/命令 |
| --- | --- | --- |
| 喷码注册 | 唯一标识、需求编号、版本号、构建水印 | `pom.xml`（version、`app.requirement.id`、Jar Manifest）、Git 提交 SHA、PR 记录 |
| SMT | 基础组件、依赖骨架 | Spring Boot 4.2 / Spring Security 7 / MyBatis-Plus / Flyway / Redis / PostgreSQL `pom.xml` |
| 手插件 | 定制模块手动集成 | `src/main/java/com/fuzstar/backend/**` 现有业务模块，不引入新语言与新框架 |
| AOI | 静态扫描、代码审计、Lint | `node scripts/audit-code.mjs`：扫描硬编码密钥、命令执行、SQL 拼接、越权放行与后台鉴权缺失 |
| 锣板 | 模块解耦拆分 | 公共接口按 `platform` / `community` / `card` / `search` 控制器拆分，安全策略统一走 `AbacPolicyEngine` |
| 钩线 | 接口、路由、通信链路 | `SecurityConfig` 路由白名单、OpenAPI `/v3/api-docs`、RSS/OEmbed/Open Platform 公共链路 |
| 穿麦拉片 | 隔离边界、权限控制、沙箱 | `SecurityConfig`、`AbacPolicyEngine`、`@PreAuthorize`、`@RequireFeature`、CORS 动态白名单 |
| 点胶 | 兜底容错、异常捕获 | `BusinessException` + `GlobalExceptionHandler`，审计日志失败不阻断主流程，邮件配置兜底 |
| 装壳 | 收拢统一入口 | `ApiResponse<T>` 统一响应、公开 DTO（如 `PublicCreatorBadge`、`PublicUserBadge`）、分享卡投影 |
| 冲压 | 固化配置、锁定参数 | `pom.xml` 锁定依赖版本与 JDK 21；`application.yml` 默认安全配置；PostgreSQL/Redis/Flyway 迁移固定 |
| 合盖 | 全量集成 | `mvn -B clean test`（单元）+ `mvn -B test -Dtest=FuzzStarCiIntegrationTest`（PostgreSQL 17 + Redis 7） |
| 半成品测试 | 冒烟测试 | `FuzzStarCiIntegrationTest` 通过 MockMvc 冒烟登录、搜索、徽章、开发者 API、健康检查等主流程 |
| 超声 | 核心链路绑定、持久化 | MyBatis-Plus + Flyway + PostgreSQL、Redis 会话/刷新令牌、审计哈希链、S3 媒体元数据 |
| 镭雕 | 埋点、日志、版本水印 | 审计日志 `AuditLogService`（哈希链）、MDC traceId、安全响应头、Jar Manifest 版本信息 |
| 老化 | 长时间压力、稳定性测试 | `PerformanceBenchmarkTest` 性能基准门禁 + GitHub Actions Performance Gate |
| 二次测试 | 全量回归 + 边界测试 | 单元测试全量、`*Security*,*Compliance*,*Approval*,*Minor*,*StepUp*,*KeyRotation*,*RefreshCookie*` 安全门禁 |
| 包装 | 打包构建产物、交付 | CI 构建可执行 JAR 并上传 Actions Artifact；PR 分支即交付包，经 Actions 全绿后交付 |

## 本轮安全修复

- `FacetedSearchController`：`/api/v1/search/trending-tags` 与 `/api/v1/search/faceted` 补上 `moderation_status = APPROVED` 过滤，防止待审/驳回作品出现在公开搜索；标签筛选改为先取候选再过滤截断。
- `ProfileAndFormsController#getShowcase`：加入用户状态、资料可见性与双向拉黑 ABAC 校验；返回前剔除当前访客无权查看的置顶作品与主兽设，避免私密/已删除资源 ID 泄露。
- `CommunityEngagementController`：公开徽章接口改为 `PublicUserBadge` DTO，不再暴露 `grantedBy` 与内部 `grantReason`。
- `ShareCardController`：用户分享卡不再直接序列化 `Fursona`/`Artwork` 实体，改为字段白名单投影，移除审核状态、发布状态、软删除等内部字段。
- `OEmbedShareController`：兽设 oEmbed 校验拥有者账号状态与资料可见性，非公开资料不再被匿名预览。
- `AdminOpsToolkitController` + `AuditLogService`：360 视图只返回与目标用户相关的审计记录，避免把其他用户最近审计混入。
- `pom.xml`：补充构建追溯属性与 Jar Manifest 版本标记。

## 验证命令

```bash
node scripts/audit-code.mjs
mvn -B clean test
mvn -B test -Dtest=FuzzStarCiIntegrationTest   # CI 中由 PostgreSQL 17 + Redis 7 服务提供环境
mvn -B package -DskipTests
```
