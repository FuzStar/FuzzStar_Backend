# Development Guardrails

## 分支模型与每次修改前同步
- `main` 只保留稳定可发布代码；日常功能 PR 统一合入 `release/dev` 预发布分支，稳定后由 `release/dev` 合并回 `main`。
- 每次修改前执行 `bash scripts/sync-main.sh release/dev`（默认就是 `release/dev`；同步 main 用 `bash scripts/sync-main.sh main`），先拉取并合并最新上游目标分支，防止覆盖别人提交。
- CI 的 `Branch Up To Date With Main` job 会按 PR 实际目标分支检查 head 是否包含最新上游基线；未同步直接失败。
- PR 必须从个人 Fork 的独立 feature 分支提交，不直接在主仓库创建特性分支。

## Refresh Cookie 加密
- `AuthController` 在 `COOKIE_AND_BODY` 模式下写入的 `fs_refresh_token` 使用 AES-256-GCM 应用层加密，格式为 `v1.<base64url(iv||ciphertext||tag)>`。
- 密钥来源优先级：`FUZZSTAR_COOKIE_ENCRYPTION_KEY`（`fuzzstar.security.cookie-encryption-key`）→ `JWK_MASTER_KEY`（域分离派生）。生产环境建议单独配置 `FUZZSTAR_COOKIE_ENCRYPTION_KEY`。
- Cookie 动态名称从 `auth.refresh.cookie_name` 读取；`SameSite=None` 时强制 `Secure`。
- 旧明文 Cookie 不再接受，部署后需重新登录获取加密 Cookie。
