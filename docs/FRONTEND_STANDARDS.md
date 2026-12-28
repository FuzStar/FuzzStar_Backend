# FuzzStar 前端开发规范（反屎山 · 人类 & AI 强制约束）

> **定位**：本文档是 FuzzStar 独立 React 前端的强制工程规范，专门用来约束**人类开发者**与**AI 编程助手**，防止出现巨型组件、`any` 满天飞、请求散落、`useEffect` 套娃、并发刷新踢下线、硬编码配置、AI 廉价审美 UI 等「屎山」问题。  
> **用法**：可直接将本文档复制为独立 React 前端仓库根目录的 `AGENTS.md`。  
> **配套后端文档**：[FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md) · [API_REFERENCE.md](./API_REFERENCE.md) · [HANDOVER.md](./HANDOVER.md)

---

## 0. 不可突破的产品与合规红线（对齐后端）

1. **纯 SFW（全年龄）**：禁止编写任何 NSFW 开关、滤镜、标签或成人内容界面。
2. **纯人工原创（禁 AI）**：禁止集成 AI 生图/文案生成入口；作品/返图上传表单**必须**显式包含「纯人工原创声明」勾选框（未勾选后端返回 `HUMAN_DECLARATION_REQUIRED`）。
3. **零支付 / 零交易 / 零票务**：禁止钱包、充值、打赏、担保、二手市场、展会购票组件；展会、装师目录、约稿展示板均为纯信息展示。
4. **受限破冰私信（无私信群聊 / 无开放收件箱）**：不设计群聊/聊天室与开放私信收件箱；互动以评论、留言板、@提及、表态、免费同好聚会为主。受限 1v1 私信仅为「未互关递 1 条纯文字 → 对方回复或回关后解锁完整对话」形态：破冰输入禁图/链接/@、限字数，未解锁消息折叠至「陌生人消息」分区且不弹实时通知；未成年模式下入口强制收窄、成年↔未成年禁建会话；开关与阈值从 `GET /api/v1/bootstrap` 或 `/api/v1/configs/public` 动态读取。
5. **默认时间线排序**：列表默认 `CHRONOLOGICAL`，禁止做「猜你喜欢」黑盒推荐流。
6. **零硬编码配置**：功能开关、上传上限、允许格式、DPoP 模式（`auth.dpop.mode`）、免责协议版本、保证书模板、成长等级曲线**必须**从 `GET /api/v1/bootstrap` 或 `/api/v1/configs/public` 动态读取，**禁止写死在 `.ts`/`.tsx` 中**。

---

## 1. 锁定技术栈与「禁止造轮子」

| 领域 | 锁定选型 | 禁止事项 |
| :--- | :--- | :--- |
| 框架与语言 | **React 19 + TypeScript**（`strict: true`、`noUncheckedIndexedAccess: true`） | 禁止 `.js`/`.jsx` 业务代码；禁止 `any`、`as unknown as X`、`@ts-ignore` |
| 构建与路由 | **Vite + React Router v7**（按页面懒加载） | 禁止手写 Hash 路由或巨型 `switch` 渲染页面 |
| 服务端状态 | **TanStack Query v5** | 禁止在 `useEffect` 里手写 `fetch` + `useState` 管理接口数据 |
| 客户端状态 | **Zustand**（仅纯 UI 状态 & 内存态 Auth Session） | 禁止把接口列表/详情塞进 Zustand/Redux 或 Context |
| 样式与组件 | **Tailwind CSS v4 + HeroUI v3**（Apache 2.0，免费核心；样式包 `@heroui/styles` 与行为包 `@heroui/react` 解耦，可按需降级 headless） | 禁止重复造 Modal/Dropdown/Tooltip/Tabs 轮子；禁止手写内联 `style={{}}` 堆积；禁止引入 HeroUI Pro 付费组件 |
| 表单与校验 | **React Hook Form + Zod** | 禁止手写几十个 `useState` 管理表单字段与校验 |
| API 类型契约 | **`openapi-typescript`**（从后端 `GET /v3/api-docs` 生成 `src/shared/api/schema.d.ts`） | 禁止手写与后端 DTO 漂移的重复 interface |
| 图标 | **Lucide React** | 禁止用 Emoji 充当导航/按钮/状态图标 |
| 装饰背景 | **轻量 WebGL shader 背景**（单引 `three` 画全屏 plane，不引 React Three Fiber / Drei 整套管线） | 禁止为纯装饰背景引入完整 3D 管线；首屏零阻塞、移动端弱网降级为静态渐变；禁止炫光粒子堆砌（反 AI 廉价 UI） |

---

## 2. 强制目录结构与单向依赖

```text
src/
├── app/                    # 启动入口、Router、QueryClient、Global Providers、ErrorBoundary
├── pages/                  # 薄路由页面（只做参数读取 + 组合 feature 组件，禁止写业务逻辑）
├── features/               # 按业务域内聚拆分（对应后端模块）
│   ├── auth/               # 登录、注册、MFA、Passkey、Step-Up、DPoP
│   ├── artwork/            # 作品、画廊、上传、合创、CW 内容警示
│   ├── fursona/            # 设子、多形态、色卡、关系网
│   ├── fursuit/            # 兽装档案、养护日志、装师展示
│   ├── convention/         # 展会 Wiki、日程、参展清单、返图认领
│   ├── social/             # 评论（HOT/LATEST/楼中楼）、关注、通知聚合与 SSE
│   ├── moderation/         # 举报、申诉、处罚解封（含保证书/改密/验证）
│   ├── creator/            # 创作者认证、约稿展示板、排单
│   └── developer/          # 开放平台、API Key、Webhook 管理
│       ├── api.ts          # 仅封装本域 HTTP 调用（使用 shared/api/httpClient）
│       ├── queries.ts      # Query Key 工厂 + useQuery / useMutation Hooks
│       ├── schemas.ts      # Zod 表单校验与纯类型映射
│       ├── components/     # 本域展示组件与交互组件
│       └── index.ts        # 对外唯一导出入口（Barrel）
└── shared/                 # 与具体业务无关的基础设施
    ├── api/                # httpClient（Single-Flight 刷新/DPoP/错误码拦截）、schema.d.ts
    ├── auth/               # memoryTokenStore、dpop.ts（WebCrypto + IndexedDB）
    ├── config/             # bootstrap capability hooks
    ├── ui/                 # HeroUI v3 基础原子组件 + 背景 shader 模块
    └── lib/                # 纯工具函数（日期、格式化、安全 URL 校验）
```

### 单向依赖铁律（ESLint `boundaries` / `no-restricted-imports` 强制）

```text
app  ──▶  pages  ──▶  features/<domain>/index.ts  ──▶  shared
```

- ❌ 禁止 `shared` 引用 `features` / `pages` / `app`。
- ❌ 禁止 `features/A` 直接深层引用 `features/B/components/...`（必须走 `features/B/index.ts`）。
- ❌ 禁止组件直接调用 `fetch` 或 `axios`（必须走 `features/*/api.ts` → `shared/api/httpClient.ts`）。
- ❌ 禁止跨顶级域名写死后端 URL（统一走 `import.meta.env.VITE_API_BASE_URL`）。

---

## 3. 反屎山硬指标（AI 必守）

| 指标 | 硬上限 | 超过时怎么办 |
| :--- | :---: | :--- |
| 单文件行数 | **≤ 250 行**（生成的 `schema.d.ts` 除外） | 拆分子组件 / hooks / schemas |
| 单函数 / 组件行数 | **≤ 50 行**（JSX 超过 120 行必拆） | 抽离纯函数或子组件 |
| 组件 Props 数量 | **≤ 7 个** | 合并语义对象或使用 Compound Components |
| JSX 三元表达式嵌套 | **禁止 ≥ 2 层** | 改为提前 `return`、查表对象或子组件 |
| `useEffect` 数量 | 每组件尽量 **0–1 个** | 派生状态直接计算；请求走 TanStack Query；事件逻辑放 handler |
| `console.log` / `eslint-disable` | **0** | 删除调试日志；修好根因而不是关规则 |
| 重复 Query Key 字符串 | **0** | 每个 feature 必须维护 `xxxKeys` 工厂对象 |

### Query Key 工厂规范示例

```ts
// src/features/artwork/queries.ts
export const artworkKeys = {
  all: ['artworks'] as const,
  lists: () => [...artworkKeys.all, 'list'] as const,
  list: (filters: ArtworkFilters) => [...artworkKeys.lists(), filters] as const,
  detail: (id: string) => [...artworkKeys.all, 'detail', id] as const,
  comments: (id: string, sort: 'HOT' | 'LATEST') => [...artworkKeys.detail(id), 'comments', sort] as const,
};
```

> **注**：后端 Long ID 在 JSON 中超过 JS `Number.MAX_SAFE_INTEGER` 存在精度风险，前端涉及雪花 ID（`userId`、`artworkId`、`commentId` 等）**一律按 `string` 传输与存储，禁止用 `Number(id)` 计算或比较**。

---

## 4. FuzzStar 认证、DPoP、并发刷新与安全铁律

### 4.1 Token 存储与 DPoP

- **Access Token**：**只存内存**（`memoryTokenStore`），**严禁写入 `localStorage` / `sessionStorage` / 普通 Cookie**。
- **Refresh Token**：依赖后端 `HttpOnly` 加密 Cookie（`fs_refresh_token`），所有认证请求必须设置 `credentials: 'include'`。
- **RFC 9449 DPoP**：私钥必须用 WebCrypto `extractable: false` 生成 ES256 密钥对并存于 IndexedDB（参见 [FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md)）：
  - 若 `bootstrap` 中 `auth.dpop.mode` 为 `OPTIONAL` 或 `REQUIRED`，请求携带 `Authorization: DPoP <accessToken>` + `DPoP: <proof>`（含 `htm`、`htu`、`iat`、`jti`、`ath`）。
  - `POST /api/v1/auth/login`、`register`、`refresh` 的 `DPoP` proof **不带 `ath`**。

### 4.2 401 Single-Flight 并发单飞刷新锁（极其重要！）

后端启用了 **Refresh Token 轮换与重放检测**：如果页面同时发出 5 个接口都返回 `401`，**各自并发调用 `/api/v1/auth/refresh` 会触发 `TOKEN_REUSE_DETECTED`，导致整条会话家族被吊销踢下线！**

`httpClient.ts` **必须**使用模块级单飞 Promise 锁：

```ts
let refreshInFlight: Promise<string | null> | null = null;

async function refreshAccessTokenOnce(): Promise<string | null> {
  if (!refreshInFlight) {
    refreshInFlight = doRefresh().finally(() => {
      refreshInFlight = null;
    });
  }
  return refreshInFlight;
}
```

### 4.3 全局 `ErrorCode` 拦截处理契约

`httpClient` 统一解析 `ApiResponse<T>`，禁止在业务组件里到处 `if (err.code === ...)`：

| 后端 `code` | HTTP | 全局统一行为 |
| :--- | :---: | :--- |
| `TOKEN_REUSE_DETECTED` | 401 | 清空内存态 Token、关闭 SSE、强制跳转登录页并提示「登录状态异常已下线」 |
| `STEP_UP_REQUIRED` | 403 | 弹出 Step-Up 二次验证弹窗（调 `POST /api/v1/auth/step-up`），成功后**自动重放原请求** |
| `RECONSENT_REQUIRED` | 403 | 锁定当前操作并引导至 `/api/v1/compliance/legal/pending` 完成协议重签 |
| `AGE_RESTRICTED` | 403 | 弹出未成年人保护 / 宵禁提示，不展示空白报错 |
| `READ_ONLY_MODE` | 503 | 顶部显示只读维护横幅，禁用写操作按钮，保留浏览功能 |
| `ACCOUNT_BANNED` / `ACCOUNT_MUTED` / `FEATURE_RESTRICTED` | 403 | 展示处罚原因与可用解封入口（跳转 `/penalties` 申诉/保证书/验证/改密） |
| `DUAL_APPROVAL_REQUIRED` | 202 | 后台操作提示「已进入双人四眼审批队列」，刷新待审列表 |
| `RATE_LIMITED` / `OTP_COOLDOWN` | 429 | 按倒计时禁用按钮并提示重试，禁止自动死循环重试 |

### 4.4 其余安全与交互不变量

1. **XSS 防护**：禁止裸写 `dangerouslySetInnerHTML`；如需渲染富文本/Markdown，必须经 `DOMPurify.sanitize(...)` 净化，外链统一检查协议只允许 `http:`/`https:` 并加 `rel="noopener noreferrer"`。
2. **写操作幂等性**：发布作品、提交申诉、提交创作者认证、提交版权投诉等写接口，必须附带 `Idempotency-Key: crypto.randomUUID()` 请求头并做提交中防连击禁用。
3. **S3 直传**：大文件/图片上传优先走预签名 PUT URL 直传流程，禁止把 Base64 大图塞进 JSON Body。
4. **内容警示（CW）遮罩**：带 CW 标签的作品**默认遮罩**，用户显式点击「查看」或命中个人 `UserCwPreference` 放行后才展示原图。
5. **SSE 实时通知**：`GET /api/v1/notifications/stream` 携带鉴权头（若用 `fetch` 流式读取，支持断线指数退避重连与 `Last-Event-ID`），页面卸载必须 `AbortController.abort()`。
6. **严禁伪造成功**：接口失败必须回滚乐观更新或给出明确错误提示，禁止 `catch {}` 吞掉异常。

---

## 5. UI/UX 与反「AI 廉价味」设计规范

1. **语义化 Design Tokens**：颜色、圆角、阴影、间距全部通过 Tailwind CSS 主题变量引用（支持明暗模式），禁止在组件里散落写死 `#6366f1`、`bg-purple-600`。
2. **四态齐全**：每个异步视图必须显式实现 **Loading（骨架屏，不滥用全屏转圈）**、**Empty（引导文案 + 操作入口）**、**Error（可读原因 + 重试按钮）**、**Success**。
3. **禁止典型「AI 廉价 UI」**：禁止无意义的紫粉渐变背景、渐变大字、滥用毛玻璃/发光阴影、`New ✨` 闪烁角标、无意义 `animate-pulse` 装饰、满屏大写字母宽字距标签。
4. **兽圈社区专属体验**：
   - 画廊/返图保持原始宽高比防裁切（`object-contain` / 自适应瀑布流），支持多图/ alt-form 切换。
   - 兽设色卡支持 HEX 一键复制与对比度可读文字颜色。
   - 图片展示尊重水印与原图防盗策略，不做绕过处理。
5. **无障碍（a11y）**：所有图标按钮必须有 `aria-label`；模态框支持 `Esc` 关闭与焦点陷阱；保留清晰键盘 `focus-visible` 样式。

---

## 6. 测试、静态门禁与 AI 交付 Checklist

### 6.1 前端仓库必配脚本（CI 全绿才可合并）

```json
{
  "scripts": {
    "gen:api": "openapi-typescript http://localhost:8080/v3/api-docs -o src/shared/api/schema.d.ts",
    "typecheck": "tsc --noEmit",
    "lint": "eslint . --max-warnings=0",
    "test": "vitest run",
    "build": "vite build"
  }
}
```

### 6.2 AI 编码提交前 10 条强制自检清单

- [ ] 未触碰 6 条产品红线（SFW / 纯人工 / 零支付购票 / 受限破冰私信·禁群聊 / 默认时间线 / 零硬编码）？
- [ ] 未新增任何 `any`、`@ts-ignore`、`eslint-disable`、`console.log` 或空 `catch {}`？
- [ ] 所有单文件 ≤ 250 行、单函数 ≤ 50 行、无深层嵌套三元？
- [ ] 所有服务端请求都经 `features/*/api.ts` + `TanStack Query` + `httpClient`，未在 `useEffect` 中手写 `fetch`？
- [ ] 未绕过 `Single-Flight` 刷新锁？Access Token 未落盘 `localStorage`？
- [ ] 所有后端 Long ID 按 `string` 处理，未用 `Number(id)`？
- [ ] 表单使用 `React Hook Form + Zod`，写操作带 `Idempotency-Key` 与防连击状态？
- [ ] 视图具备 Loading / Empty / Error / Retry 四态，图标用 `Lucide` 而非 Emoji？
- [ ] 无裸 `dangerouslySetInnerHTML`，无写死域名或硬编码开关/限额？
- [ ] `pnpm typecheck`、`pnpm lint`、`pnpm test`、`pnpm build` 全部通过（0 error, 0 warning）？
