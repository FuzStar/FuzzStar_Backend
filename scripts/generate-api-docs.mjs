#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')), '..');
const JAVA_ROOT = path.join(ROOT, 'src', 'main', 'java', 'com', 'fuzstar', 'backend');
const SECURITY_CONFIG = path.join(JAVA_ROOT, 'security', 'config', 'SecurityConfig.java');
const ERROR_CODE_FILE = path.join(JAVA_ROOT, 'common', 'api', 'ErrorCode.java');
const OUT_FILE = path.join(ROOT, 'docs', 'API_REFERENCE.md');

function walk(dir) {
  const results = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...walk(full));
    } else if (entry.isFile() && entry.name.endsWith('.java')) {
      results.push(full);
    }
  }
  return results;
}

function normalizePath(base, sub) {
  const raw = `${base || ''}/${sub || ''}`.replace(/\/+/g, '/');
  if (raw === '' || raw === '/') return '/';
  return raw.startsWith('/') ? raw.replace(/\/$/, '') : `/${raw.replace(/\/$/, '')}`;
}

function extractStringArray(expr) {
  if (!expr) return [''];
  const matches = [...expr.matchAll(/"([^"]*)"/g)].map(m => m[1]);
  return matches.length > 0 ? matches : [''];
}

function parsePermitAllRules(src) {
  const exactAny = [];
  const authGet = [];
  const getRules = [];

  const anyBlock = src.match(/\.requestMatchers\(([\s\S]*?)\)\.permitAll\(\)/);
  if (anyBlock) {
    exactAny.push(...extractStringArray(anyBlock[1]));
  }
  const authGetBlock = src.match(/\.requestMatchers\(HttpMethod\.GET,\s*([\s\S]*?)\)\.authenticated\(\)/);
  if (authGetBlock) {
    authGet.push(...extractStringArray(authGetBlock[1]));
  }
  const getBlock = src.match(/\.requestMatchers\(HttpMethod\.GET,\s*([\s\S]*?)\)\.permitAll\(\)/);
  if (getBlock) {
    getRules.push(...extractStringArray(getBlock[1]));
  }
  return { exactAny, authGet, getRules };
}

function antMatch(pattern, urlPath) {
  const escaped = pattern
    .replace(/[.+?^${}()|[\]\\]/g, '\\$&')
    .replace(/\*\*/g, '___DOUBLE___')
    .replace(/\*/g, '[^/]+')
    .replace(/___DOUBLE___/g, '.*');
  const re = new RegExp(`^${escaped}$`);
  return re.test(urlPath);
}

function inferAuth(httpMethod, apiPath, preAuth, permitRules) {
  if (preAuth) {
    const hasAdmin = preAuth.includes('ADMIN');
    const hasMod = preAuth.includes('MODERATOR');
    if (hasAdmin && hasMod) return 'ROLE_ADMIN / ROLE_MODERATOR';
    if (hasAdmin) return 'ROLE_ADMIN';
    if (hasMod) return 'ROLE_MODERATOR';
    if (preAuth.includes('permitAll')) return '公开';
  }
  if (apiPath.startsWith('/api/open/v1/')) return 'X-API-Key';

  const normalizedForMatch = apiPath.replace(/\{[^}]+\}/g, '1');
  if (httpMethod === 'GET' && permitRules.authGet.some(p => antMatch(p, normalizedForMatch))) {
    return 'JWT 登录';
  }
  if (permitRules.exactAny.some(p => antMatch(p, normalizedForMatch))) {
    return '公开';
  }
  if (httpMethod === 'GET' && permitRules.getRules.some(p => antMatch(p, normalizedForMatch))) {
    return '公开';
  }
  return 'JWT 登录';
}

function slugify(tag) {
  return tag
    .toLowerCase()
    .replace(/[^a-z0-9\u4e00-\u9fa5\s-]/g, '')
    .trim()
    .replace(/\s+/g, '-');
}

function escapeMd(text) {
  return String(text || '').replace(/\|/g, '\\|').replace(/\r?\n/g, ' ').trim();
}

function parseErrorCodes() {
  const src = fs.readFileSync(ERROR_CODE_FILE, 'utf8');
  const codes = [];
  const re = /^\s*([A-Z0-9_]+)\(\s*HttpStatus\.([A-Z0-9_]+)\s*,\s*"([^"]*)"\s*\)\s*[,;]/gm;
  let m;
  while ((m = re.exec(src)) !== null) {
    codes.push({ code: m[1], status: m[2], message: m[3] });
  }
  return codes;
}

function extractAnnotationValue(block, annotationName, attrName = null) {
  const re = attrName
    ? new RegExp(`@${annotationName}\\s*\\([^)]*\\b${attrName}\\s*=\\s*"([^"]*)"`)
    : new RegExp(`@${annotationName}\\s*\\(\\s*"([^"]*)"\\s*\\)`);
  const m = block.match(re);
  return m ? m[1] : null;
}

function parseMappingAnnotation(lineOrBlock) {
  const mappingRe = /@(GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping|RequestMapping)(?:\s*\(([\s\S]*?)\))?/;
  const m = lineOrBlock.match(mappingRe);
  if (!m) return null;
  const ann = m[1];
  const args = m[2] || '';

  let methods = [];
  if (ann === 'GetMapping') methods = ['GET'];
  else if (ann === 'PostMapping') methods = ['POST'];
  else if (ann === 'PutMapping') methods = ['PUT'];
  else if (ann === 'PatchMapping') methods = ['PATCH'];
  else if (ann === 'DeleteMapping') methods = ['DELETE'];
  else {
    const mm = [...args.matchAll(/RequestMethod\.([A-Z]+)/g)].map(x => x[1]);
    methods = mm.length > 0 ? mm : ['GET/POST'];
  }

  let pathExpr = '';
  const named = args.match(/\b(?:value|path)\s*=\s*(\{[^}]*\}|"[^"]*")/);
  if (named) {
    pathExpr = named[1];
  } else {
    const firstPos = args.match(/^\s*(\{[^}]*\}|"[^"]*")/);
    if (firstPos) pathExpr = firstPos[1];
  }
  const paths = pathExpr ? extractStringArray(pathExpr) : [''];
  return { methods, paths };
}

function parseController(filePath, permitRules) {
  const src = fs.readFileSync(filePath, 'utf8');
  if (!/@RestController\b/.test(src) || /@RestControllerAdvice\b/.test(src)) {
    return null;
  }

  const classMatch = src.match(/\bpublic\s+class\s+(\w+)/);
  if (!classMatch) return null;
  const className = classMatch[1];
  const classIdx = classMatch.index;
  const headerBlock = src.slice(0, classIdx);
  const body = src.slice(classIdx);

  const tag = extractAnnotationValue(headerBlock, 'Tag', 'name') || className;
  const classPreAuth = extractAnnotationValue(headerBlock, 'PreAuthorize');

  let basePaths = [''];
  const classReqMap = headerBlock.match(/@RequestMapping\s*\(([\s\S]*?)\)/);
  if (classReqMap) {
    const parsed = parseMappingAnnotation(classReqMap[0]);
    if (parsed) basePaths = parsed.paths;
  }

  const endpoints = [];
  const lines = body.split(/\r?\n/);

  let annLines = [];
  let inClassBody = false;
  let braceDepth = 0;

  for (let i = 0; i < lines.length; i++) {
    const raw = lines[i];
    const trimmed = raw.trim();

    if (!inClassBody) {
      for (const ch of raw) {
        if (ch === '{') {
          inClassBody = true;
          braceDepth = 1;
        }
      }
      continue;
    }

    if (braceDepth === 1) {
      if (trimmed.startsWith('@') || (annLines.length > 0 && !trimmed.startsWith('//') && trimmed !== '' && !/\b(?:public|protected|private)\b/.test(trimmed))) {
        annLines.push(trimmed);
      } else if (trimmed !== '' && !trimmed.startsWith('//') && !trimmed.startsWith('/*') && !trimmed.startsWith('*') && annLines.length > 0) {
        const annBlock = annLines.join(' ');
        const hasMapping = /@(GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping|RequestMapping)\b/.test(annBlock);
        if (hasMapping && trimmed.includes('(')) {
          const parsed = parseMappingAnnotation(annBlock);
          if (parsed) {
            const preAuth = extractAnnotationValue(annBlock, 'PreAuthorize') || classPreAuth;
            const summary = extractAnnotationValue(annBlock, 'Operation', 'summary') || '';
            const rateLimit = extractAnnotationValue(annBlock, 'RateLimit', 'configKey');
            const feature = extractAnnotationValue(annBlock, 'RequireFeature', 'configKey');

            const notes = [];
            if (summary) notes.push(summary);
            if (feature) notes.push(`开关: \`${feature}\``);
            if (rateLimit) notes.push(`限流: \`${rateLimit}\``);

            for (const bp of basePaths) {
              for (const sp of parsed.paths) {
                const fullPath = normalizePath(bp, sp);
                for (const m of parsed.methods) {
                  endpoints.push({
                    method: m,
                    path: fullPath,
                    auth: inferAuth(m, fullPath, preAuth, permitRules),
                    note: notes.join(' · ') || '-',
                  });
                }
              }
            }
          }
        }
        annLines = [];
      } else if (trimmed === '' && annLines.length > 0 && !/@(GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping|RequestMapping)\b/.test(annLines.join(' '))) {
        // Keep annotations across blank lines only if a mapping already started
      }
    } else {
      annLines = [];
    }

    // Track brace depth ignoring string/char literals roughly
    const noStr = raw.replace(/"(?:\\.|[^"\\])*"/g, '""').replace(/'(?:\\.|[^'\\])*'/g, "''").replace(/\/\/.*$/, '');
    for (const ch of noStr) {
      if (ch === '{') braceDepth++;
      else if (ch === '}') braceDepth--;
    }
  }

  if (endpoints.length === 0) return null;

  const relPath = path.relative(ROOT, filePath).replace(/\\/g, '/');
  return { className, tag, relPath, endpoints };
}

function getRepresentativePrefix(controllers) {
  const prefixes = new Set();
  for (const c of controllers) {
    for (const ep of c.endpoints) {
      const segs = ep.path.split('/').filter(Boolean);
      if (segs.length >= 4 && segs[0] === 'api') {
        prefixes.add(`/${segs.slice(0, 4).join('/')}`);
      } else if (segs.length >= 3 && segs[0] === 'api') {
        prefixes.add(`/${segs.slice(0, 3).join('/')}`);
      } else if (segs.length >= 1) {
        prefixes.add(`/${segs[0]}`);
      }
      if (prefixes.size >= 2) break;
    }
    if (prefixes.size >= 2) break;
  }
  return [...prefixes].slice(0, 2).map(p => `\`${p}\``).join(', ');
}

function main() {
  const secSrc = fs.readFileSync(SECURITY_CONFIG, 'utf8');
  const permitRules = parsePermitAllRules(secSrc);
  const errorCodes = parseErrorCodes();

  const files = walk(JAVA_ROOT).sort();
  const controllers = [];
  for (const f of files) {
    const c = parseController(f, permitRules);
    if (c) controllers.push(c);
  }

  const byTag = new Map();
  let totalEndpoints = 0;
  for (const c of controllers) {
    totalEndpoints += c.endpoints.length;
    if (!byTag.has(c.tag)) byTag.set(c.tag, []);
    byTag.get(c.tag).push(c);
  }
  const sortedTags = [...byTag.keys()].sort((a, b) => a.localeCompare(b));

  const out = [];
  out.push('# FuzzStar 后端全量 API 参考文档');
  out.push('');
  out.push('> 本文档由 `node scripts/generate-api-docs.mjs` 自动扫描源码控制器注解生成，覆盖当前全部业务接口（**Flyway V1–V24**）。');
  out.push('> 每次新增/修改控制器后，请重新运行 `node scripts/generate-api-docs.mjs` 保持同步。');
  out.push('>');
  out.push('> 相关专题指南：');
  out.push('> - 人 + AI 接手文档：[HANDOVER.md](./HANDOVER.md)');
  out.push('> - 前端对接指南：[FRONTEND_API_GUIDE.md](./FRONTEND_API_GUIDE.md)');
  out.push('> - 开放平台与 OAuth 2.1 指南：[OPEN_PLATFORM_GUIDE.md](./OPEN_PLATFORM_GUIDE.md)');
  out.push('> - 在线 OpenAPI / Swagger UI（仅 `dev` profile 默认开启）：`/swagger-ui.html`、`/v3/api-docs`');
  out.push('');
  out.push(`- **控制器总数**：\`${controllers.length}\``);
  out.push(`- **业务端点总数**：\`${totalEndpoints}\``);
  out.push(`- **模块分组数（\`@Tag\`）**：\`${sortedTags.length}\``);
  out.push('- **技术栈**：Java 21 · Spring Boot 4.2.0 · Spring Security 7.0 · OAuth 2.1 / OIDC · PostgreSQL 17 · Redis 7 · Flyway V1–V24');
  out.push('');
  out.push('## 1. 通用约定');
  out.push('');
  out.push('### 1.1 统一响应封装 `ApiResponse<T>`');
  out.push('');
  out.push('除文件下载、RSS、`/robots.txt`、SSE 事件流及 OAuth 2.1 标准端点外，业务接口统一返回 JSON `ApiResponse<T>`：');
  out.push('');
  out.push('```json');
  out.push('{');
  out.push('  "success": true,');
  out.push('  "code": "OK",');
  out.push('  "message": "ok",');
  out.push('  "data": {},');
  out.push('  "traceId": "abc123",');
  out.push('  "timestamp": "2026-12-28T10:00:00Z"');
  out.push('}');
  out.push('```');
  out.push('');
  out.push('### 1.2 认证与请求头');
  out.push('');
  out.push('| 请求头 | 说明 |');
  out.push('| :--- | :--- |');
  out.push('| `Authorization: Bearer <JWT>` | 标准用户 / 管理员会话令牌（由 `/api/v1/auth/login` 或 OAuth 2.1 `/oauth2/token` 签发） |');
  out.push('| `Authorization: DPoP <JWT>` + `DPoP: <proof>` | RFC 9449 Sender-Constrained 令牌方案（受 `auth.dpop.mode` 控制：`OPTIONAL` / `REQUIRED`） |');
  out.push('| `X-API-Key: <key>` | 开放平台接口（`/api/open/v1/**`）调用凭证，由开发者中心签发 |');
  out.push('| `Idempotency-Key: <uuid>` | 可选幂等键，用于防重复提交写操作 |');
  out.push('| `X-Trace-Id: <id>` | 可选链路追踪 ID，服务端原样透传并返回 |');
  out.push('| `X-RateLimit-Limit` / `X-RateLimit-Remaining` | 开放平台 API Key 限流响应头 |');
  out.push('| `X-FuzzStar-Signature` / `X-FuzzStar-Signature-Alg` | 响应 / Webhook 签名相关暴露头 |');
  out.push('| `DPoP-Nonce` | 服务端暴露的 DPoP Nonce 响应头 |');
  out.push('');
  out.push('> **鉴权说明**：表格中的「公开 / JWT 登录 / ROLE_* / X-API-Key」综合了 `@PreAuthorize` 与 `SecurityConfig.java` 的过滤链规则。标为「公开」的接口仍可在携带有效 JWT 时识别当前用户上下文。');
  out.push('');
  out.push('## 2. 全局错误码（`ErrorCode`）');
  out.push('');
  out.push('| 错误码 | HTTP 状态 | 默认说明 |');
  out.push('| :--- | :--- | :--- |');
  for (const ec of errorCodes) {
    out.push(`| \`${ec.code}\` | \`${ec.status}\` | ${escapeMd(ec.message)} |`);
  }
  out.push('');
  out.push('## 3. 内置 OAuth 2.1 / OIDC / 文档 / 运维端点');
  out.push('');
  out.push('| 方法 | 路径 | 鉴权 | 说明 |');
  out.push('| :--- | :--- | :--- | :--- |');
  out.push('| `GET` | `/.well-known/openid-configuration` | 公开 | OIDC Discovery 元数据 |');
  out.push('| `GET` | `/.well-known/jwks.json` | 公开 | JWK 公钥集合（JWT 验签） |');
  out.push('| `GET/POST` | `/oauth2/authorize` | 已登录 | OAuth 2.1 授权端点（强制 PKCE） |');
  out.push('| `POST` | `/oauth2/token` | Client 认证 | OAuth 2.1 令牌签发 / 刷新端点 |');
  out.push('| `POST` | `/oauth2/revoke` | Client 认证 | OAuth 2.1 令牌吊销端点 |');
  out.push('| `POST` | `/oauth2/introspect` | Client 认证 | OAuth 2.1 令牌自省端点 |');
  out.push('| `GET/POST` | `/userinfo` | Bearer Token | OIDC UserInfo 端点 |');
  out.push('| `GET` | `/v3/api-docs` | 公开（仅 `dev` 默认开启） | SpringDoc OpenAPI 3 JSON 描述 |');
  out.push('| `GET` | `/swagger-ui.html` | 公开（仅 `dev` 默认开启） | Swagger UI 交互文档 |');
  out.push('| `GET` | `/actuator/health` | 公开 | 健康检查探针（Liveness / Readiness） |');
  out.push('');
  out.push('## 4. 模块目录');
  out.push('');
  out.push('| 模块（`@Tag`） | 控制器数 | 端点数 | 代表前缀 |');
  out.push('| :--- | :---: | :---: | :--- |');
  for (const tag of sortedTags) {
    const cs = byTag.get(tag);
    const epCount = cs.reduce((sum, c) => sum + c.endpoints.length, 0);
    out.push(`| [${escapeMd(tag)}](#${slugify(tag)}) | ${cs.length} | ${epCount} | ${getRepresentativePrefix(cs)} |`);
  }
  out.push('');
  out.push('## 5. 全量接口明细');
  out.push('');
  for (const tag of sortedTags) {
    const cs = byTag.get(tag);
    out.push(`### ${tag}`);
    out.push('');
    for (const c of cs) {
      out.push(`#### ${c.className}（${c.endpoints.length} 个端点）`);
      out.push('');
      out.push(`> 源码：[${path.basename(c.relPath)}](../${c.relPath})`);
      out.push('');
      out.push('| 方法 | 路径 | 鉴权 | 说明 / 配置 |');
      out.push('| :--- | :--- | :--- | :--- |');
      for (const ep of c.endpoints) {
        out.push(`| \`${ep.method}\` | \`${ep.path}\` | ${ep.auth} | ${escapeMd(ep.note)} |`);
      }
      out.push('');
    }
  }

  fs.writeFileSync(OUT_FILE, out.join('\n'), 'utf8');
  console.log(`Generated docs/API_REFERENCE.md: ${controllers.length} controllers, ${totalEndpoints} endpoints, ${sortedTags.length} tags, ${errorCodes.length} error codes.`);
}

main();
