# Development Guardrails

## 每次修改前必须先同步 main
- 在仓库根目录执行 `bash scripts/sync-main.sh`，它会在修改前拉取 `origin/main` 并合并到当前分支，防止覆盖别人已合并的提交。
- CI 的 `Branch Up To Date With Main` job 会检查 PR head 是否包含最新 `origin/main`；未同步会直接失败。
- PR 必须从个人 Fork 分支提交，不直接在主仓库创建特性分支。

## Refresh Cookie 加密
- `AuthController` 在 `COOKIE_AND_BODY` 模式下写入的 `fs_refresh_token` 使用 AES-256-GCM 应用层加密，格式为 `v1.<base64url(iv||ciphertext||tag)>`。
- 密钥来源优先级：`FUZZSTAR_COOKIE_ENCRYPTION_KEY`（`fuzzstar.security.cookie-encryption-key`）→ `JWK_MASTER_KEY`（域分离派生）。生产环境建议单独配置 `FUZZSTAR_COOKIE_ENCRYPTION_KEY`。
- Cookie 动态名称从 `auth.refresh.cookie_name` 读取；`SameSite=None` 时强制 `Secure`。
- 旧明文 Cookie 不再接受，部署后需重新登录获取加密 Cookie。
