# 客户端多端架构与本机共享登录态预留

## 目标矩阵

- PC：Win / Mac / Linux，前后端分离，形态参考 QQNT，用户偏好 C++。
- 移动端：Android / iOS / 鸿蒙。
- Web：浏览器前端。

## 五端技术栈定稿（2026-12-28 核对）

| 端 | 选型 | 版本 |
| :--- | :--- | :--- |
| 共享核心 | C++20/23 + CMake + Protobuf，独立进程，五端复用 | CMake 4.5.2 · Protobuf 37.1 |
| Web | React 19 + Vite + TS(strict) + Router v7 + TanStack Query v5 + Zustand + Tailwind v4 + HeroUI v3 + RHF/Zod + openapi-typescript + Lucide + `three`（仅轻量 shader 背景） | 按 `FRONTEND_STANDARDS.md`；仅服务手机/PC 浏览器，不给 PC 客户端复用 |
| PC | Electron + 独立 C++ 核心进程，IPC 走 Named Pipe / UDS + Protobuf，渲染层另起一套（不复用 Web React） | Electron 45.8.1 |
| Android | Kotlin 原生 UI + JNI 接 C++ 核心 | Kotlin 2.5.0 · AGP 9.5.3 · NDK 28.2 |
| iOS | Swift 原生 UI + XCFramework 接 C++ 核心 | Swift 6.x（随 Xcode 稳定版） |
| 鸿蒙 | ArkTS 原生 UI（ArkUI）+ NDK/NAPI 接 C++ 核心 | 随 DevEco Studio 稳定版 |

C++ 核心承载网络协议、DPoP ES256 签名、AES-256-GCM 加解密、本地加密存储、业务状态机与数据模型，一次实现五端复用。PC 走 IPC，移动端以静态库接入 JNI / FFI / 鸿蒙 NAPI。

## Web 端架构定稿（2026-12-28）

Web 只服务手机与 PC 浏览器，不复用给 PC 桌面客户端（Electron 渲染层将来另起一套）。

- **双壳 B**：`app/mobile`（底部 TabBar + 单列 + ≥44px + 安全区 + 手势抽屉）与 `app/desktop`（侧栏/顶栏 + 双栏 + 悬停交互）分叉导航与布局骨架；`features/*`、`shared/*`、`pages/*`、TanStack Query、认证链路、bootstrap 配置完全共享。单向依赖 `app → pages → features/<domain>/index.ts → shared` 不破。
- **组件库 HeroUI v3（v3.2.9，Apache 2.0，免费核心）**：替代 `FRONTEND_STANDARDS.md` 原定的 shadcn/ui。开箱 C 端向、React Aria 无障碍齐全；样式包 `@heroui/styles` 与行为包 `@heroui/react` 解耦，不引样式包即可降级 headless，将来要 100% 自定义视觉可无缝切换，无需二次选型。Pro 为付费订阅（Command Palette/Kanban/整页模板等后台向），不引入。
- **装饰背景**：轻量 WebGL shader，单引 `three`（0.187.0）画全屏 plane，不引 React Three Fiber / Drei 整套管线。首屏零阻塞、移动端弱网降级静态渐变，禁炫光粒子堆砌。将来若做 Fursuit 3D 展示等功能性 3D，再按路由懒加载单独引入 `model-viewer` 或 R3F（Fiber 9.8.2 + Drei 10.7.9，配 React 19）。

## 认证与后端改动

全端统一走第一方 `/api/v1/auth/login`（密码 / OTP / MFA / Passkey + BODY_ONLY refresh token + RFC 9449 DPoP + C++ 核心内单飞刷新锁）。OAuth 2.1 暂留给开放平台对外授权。

后端零改动：

- CORS 不触发，请求由 C++ 核心发出而非浏览器。
- `auth.refresh.transport_mode` 默认 `BODY_ONLY`，C++ 核心直接读响应体保管 refresh token，不碰 Cookie。
- `auth.dpop.mode` 默认 `OPTIONAL`，DPoP / 401 单飞刷新 / 会话家族后端已具备。
- OAuth 2.1（`AuthorizationServerConfig`）默认签 opaque token，无自定义 `OAuth2TokenCustomizer` / `JwtGenerator`，过不了 `JwtAuthenticationFilter`（要求 `token_type=access`、`ver`、`role`、`audience`、`jti` 黑名单）；且 `/oauth2/authorize` 的 `/login` 入口无表单页。将来自家客户端要走 OAuth，需补 `OAuth2TokenCustomizer` + `JwtGenerator` 并对接 `/login`，届时才动后端。

## 本机共享登录态（类 QQ 快捷登录）

QQ 快捷登录的原理：本机已登录 QQ 客户端在 `127.0.0.1:4301` 起本地 HTTP 服务，网页带 `pt_local_token` 询问 `pt_get_uins` 拿到本机已登录账号列表，再用本地票据换授权 code。QQNT 之后也用本地加密 `login.db` 缓存票据与会话。该本地服务早年几乎不校验请求来源，本机任意程序都能查「登着谁」并顺走票据，被黑产滥用后腾讯才逐步收紧。

FuzzStar 没有第二个常驻客户端替用户背书登录态，桌面端本身就是那个客户端，因此对应形态是「本机多个自家应用间共享 C++ 核心保管的会话」，必要时扩展为本机身份源供第三方应用换取受限授权。

### 后端现状代码依据

| 机制 | 位置 | 说明 |
| :--- | :--- | :--- |
| 会话家族 | `RefreshTokenService` / `user_session_families` | 含 `deviceHash`、`deviceLabel`、`dpopJkt`、`revoked`、`createdAt`、`lastUsedAt`、`expiresAt` |
| 会话列表 | `AuthController` `GET /api/v1/auth/sessions/details` | 返回 `deviceLabel`、`createdAt`、`lastUsedAt` |
| 吊销 | `DELETE /sessions/{familyId}`、`/sessions/others` | 现成 |
| 轮换重放 | `RefreshTokenService.ROTATE_SCRIPT` | Redis Lua 原子轮换 + 重放整族吊销 |

两个约束：

1. `deviceHash = sha256Hex(userAgent)`（`AuthService.issuePair`），后端靠 UA 分辨设备，没有真设备指纹。多应用共享同一会话时须用统一 UA 发请求，否则 `auth.refresh.on_device_change`（`LOG_ONLY` / `REVOKE` / `ALERT`）会把共享误判成换设备。
2. `dpopJkt` 绑定在 session family 上，refresh 时强校验一致。一份共享会话必须绑死同一把非导出 DPoP 私钥，由 C++ 核心统一保管在系统钥匙串。

### 决策：B，预留

- A：仅本家应用间共享 C++ 核心保管的会话，后端零改动，靠本机 IPC 鉴权兜底。
- B：扩展为本机身份源，允许第三方应用查「本机登着谁」并换取受限授权，需后端补设备级 SSO 凭证 + 严格授权确认。

选定 B，但本阶段只预留设计位，不写实现。当前工作量几乎全在 C++ 核心的本机安全 IPC 与密钥托管，且不学 QQ 裸奔：调用方鉴权、用户授权确认、授权留痕一项不缺。

### 现在锁死的扩展位（零实现）

| 位置 | 扩展位 |
| :--- | :--- |
| IPC / Protobuf IDL | 预留 `ListLocalAccounts`、`RequestLocalGrant`、`IssueLocalTicket`、`RevokeLocalGrant` 四个方法位与 `client_id / scopes / granted_at` 字段 |
| 本机调用方信任表 | 区分「本家签名应用」与「第三方注册应用」，鉴权闸门按类分流 |
| 后端开关位 | `feature.local_sso.enabled`，布尔、`AUTH` 类、默认 `false`，`ON CONFLICT (config_key) DO NOTHING` seed |
| 授权确认回调 | C++ 核心给 UI 层留 `requestUserConsent(client, scopes)` 抽象，核心不耦合 UI |

### 将来开 B 时后端要动的账

- 新迁移从 `V26__...sql` 起（V25 为最新，严禁改 V1–V25）：建设备级 SSO 凭证表与第三方本机授权记录表，并 seed `feature.local_sso.enabled=false`。
- 签发/校验复用现有 DPoP 绑定、`jti` 黑名单与 `AuditLogService.record` 审计链。
- 对齐 AGENTS.md 红线：OAuth 2.1 严格性、fail-closed ABAC、未成年人硬阻断、`@RateLimit`、审计链。
- 与开放平台 OAuth 2.1 区分：后者是远程授权码，B 是本机身份源背书的本地授权；两者授权入口不同，可共用 token 校验与 `jkt` 绑定底座。
