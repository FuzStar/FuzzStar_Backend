# FuzzStar Backend (`com.fuzstar.backend`)

兽圈（Furry Fandom）文化社区纯后端服务仓库。聚焦「**设子/兽装档案 + 返图关联闭环**」，面向国内中文社区、强制全年龄（SFW）、纯人工原创（禁 AI）、零支付/零交易、零展会购票、V1 无私信群聊、无个性化推荐算法。

## 技术栈
- **Java 21 + Spring Boot 4.2.0**（模块化单体）
- **Spring Security 7.0 + Spring Authorization Server**（OAuth 2.1 / OIDC + 强化 ES256/RS256 JWT + Redis Token Family 轮换与重放检测）
- **PostgreSQL 17 + MyBatis-Plus 3.5.19 + Flyway**
- **Redis 7 + Bucket4j（动态限流）+ ShedLock（分布式定时任务）**
- **AWS SDK for Java v2（通用 S3）+ RustFS**（`forcePathStyle=true`，私有桶 + 短时预签名 URL）
- **Thumbnailator + TwelveMonkeys ImageIO**（强制剥离 EXIF/GPS + 缩略图 + 可配置平铺防盗设水印）
- **jsoup**（XSS 清洗）+ **sensitive-word**（DFA 敏感词拦截）
- **springdoc-openapi 3**（导出标准 OpenAPI 3 契约供独立 React 前端仓库对接）

## 核心治理特性
- **全配置动态化**：业务开关、限流、TTL、CORS、水印、审核模式、免责协议与保证书模板全部存储在 `system_configs`（Redis 缓存 + 后台热更新即时失效）。
- **完整处罚与解封引擎**：支持 `BAN`（封禁）、`MUTE`（禁言）、`FORCE_OFFLINE`（强制下线）、`FEATURE_RESTRICTION`（单功能限制）；支持 6 种解封方式：`VERIFICATION`（验证）、`PASSWORD_RESET`（改密）、`WAIT_EXPIRY`（等待到期）、`APPEAL`（申诉）、`IRREVOCABLE`（不可解除）、`PLEDGE`（保证书解封）。
- **一键注销生命周期**：二次身份验证 + 免责协议留痕 + 冷静期踢下线 + 冷静期内撤销恢复 + 到期自动脱敏清理。

## 本地启动
```bash
# 1. 启动 PostgreSQL 17 + Redis 7 + RustFS + Mailpit
docker compose up -d

# 2. 运行自动化测试
mvn clean test

# 3. 启动服务（自动执行 Flyway V1~V27 迁移；dev profile 默认开启 Swagger UI）
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

- OpenAPI Swagger UI（`dev`）: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON（`dev`）: `http://localhost:8080/v3/api-docs`
- OIDC Discovery: `http://localhost:8080/.well-known/openid-configuration`
- JWKS: `http://localhost:8080/.well-known/jwks.json`
- RustFS Console: `http://localhost:9001`
- Mailpit UI: `http://localhost:8025`

## 文档导航
- [接手文档（人类 & AI 双读）](./docs/HANDOVER.md)
- [全量 API 参考文档（自动生成）](./docs/API_REFERENCE.md)
- [前端对接指南（含 DPoP）](./docs/FRONTEND_API_GUIDE.md)
- [前端开发规范（反屎山 / AI 约束）](./docs/FRONTEND_STANDARDS.md)
- [开放平台与 OAuth 2.1 指南](./docs/OPEN_PLATFORM_GUIDE.md)
- [AI 工程约束 AGENTS.md](./AGENTS.md)
