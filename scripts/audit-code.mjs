#!/usr/bin/env node
// 静态代码安全审计（AOI）：不执行任何外部命令，仅扫描源码与配置。
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative, resolve } from 'node:path'

const root = resolve(import.meta.dirname, '..')
const roots = ['src/main/java', 'src/main/resources']
const files = []
for (const dir of roots) walk(join(root, dir))
function walk(dir) {
  let entries = []
  try { entries = readdirSync(dir) } catch { return }
  for (const name of entries) {
    const full = join(dir, name)
    const st = statSync(full)
    if (st.isDirectory()) walk(full)
    else if (/\.(java|yml|yaml|properties|xml|sql)$/.test(name)) files.push(full)
  }
}

const findings = []
const add = (file, message) => findings.push(`${relative(root, file)}: ${message}`)
const secretPatterns = [
  [/AKIA[0-9A-Z]{16}/, 'hardcoded AWS access key'],
  [/-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----/, 'hardcoded private key'],
  [/(?<![?&])(?:password|passwd|secret|api[_-]?key)\s*=\s*"[^"\n]{8,}"/i, 'possible hardcoded credential']
]
const forbidden = [
  [/Runtime\.getRuntime\(\)\.exec\s*\(/, 'Runtime.exec must not be used with dynamic input'],
  [/\bnew\s+ProcessBuilder\s*\(/, 'ProcessBuilder usage needs explicit security review'],
  [/\$\{\s*(?:[^}]*request\.|param|q|query|sort|order)[^}]*\}/i, 'possible SQL string interpolation with request data'],
  [/anyRequest\(\)\.permitAll\(\)/, 'global permitAll security rule'],
  [/@CrossOrigin\s*\(\s*origins\s*=\s*["']\*["']/, 'wildcard CORS origin']
]

const legacyControllerAllowlist = new Set([
  'src/main/java/com/fuzstar/backend/admin/controller/AdminAnalyticsController.java',
  'src/main/java/com/fuzstar/backend/audit/controller/AuditController.java',
  'src/main/java/com/fuzstar/backend/card/ShareCardController.java',
  'src/main/java/com/fuzstar/backend/community/controller/CommunityEngagementController.java',
  'src/main/java/com/fuzstar/backend/community/controller/GuidelinesController.java',
  'src/main/java/com/fuzstar/backend/community/controller/RssFeedController.java',
  'src/main/java/com/fuzstar/backend/compliance/report/TransparencyReportController.java',
  'src/main/java/com/fuzstar/backend/configcenter/BootstrapCapabilitiesController.java',
  'src/main/java/com/fuzstar/backend/convention/controller/ConventionController.java',
  'src/main/java/com/fuzstar/backend/convention/controller/ConventionScheduleController.java',
  'src/main/java/com/fuzstar/backend/creator/controller/CreatorToolsController.java',
  'src/main/java/com/fuzstar/backend/culture/controller/CultureFeatureController.java',
  'src/main/java/com/fuzstar/backend/developer/controller/OpenApiController.java',
  'src/main/java/com/fuzstar/backend/fursona/controller/FursonaController.java',
  'src/main/java/com/fuzstar/backend/fursona/controller/FursuitLogController.java',
  'src/main/java/com/fuzstar/backend/gallery/controller/AlbumController.java',
  'src/main/java/com/fuzstar/backend/identity/DataExportController.java',
  'src/main/java/com/fuzstar/backend/identity/IdentityController.java',
  'src/main/java/com/fuzstar/backend/identity/sms/PhoneVerificationController.java',
  'src/main/java/com/fuzstar/backend/media/controller/MediaHashAdminController.java',
  'src/main/java/com/fuzstar/backend/ops/controller/OpsWebhookController.java',
  'src/main/java/com/fuzstar/backend/platform/controller/AdminOpsToolkitController.java',
  'src/main/java/com/fuzstar/backend/platform/controller/FacetedSearchController.java',
  'src/main/java/com/fuzstar/backend/platform/controller/OEmbedShareController.java',
  'src/main/java/com/fuzstar/backend/platform/controller/ProfileAndFormsController.java',
  'src/main/java/com/fuzstar/backend/prompt/controller/CommunityPromptController.java',
  'src/main/java/com/fuzstar/backend/security/mfa/MfaController.java',
  'src/main/java/com/fuzstar/backend/social/controller/MutedFilterController.java',
  'src/main/java/com/fuzstar/backend/world/controller/WorldController.java'
])
const controllerForbidden = [
  [/\b(?:private|protected|public)\s+(?:final\s+)?[\w<>]*(?:Mapper|JdbcTemplate|RedisTemplate)\b/, 'controller must not inject Mapper/JdbcTemplate/RedisTemplate; delegate to a Service'],
  [/@Transactional\b/, 'controller must not declare @Transactional; move transaction boundary to a Service'],
  [/\b(?:LambdaQueryWrapper|UpdateWrapper)\b|\.(?:insert|updateById|deleteById|selectList|selectById|selectOne|selectCount)\s*\(/, 'controller must not execute direct database queries; delegate to a Service']
]

for (const file of files) {
  const rel = relative(root, file).replace(/\\/g, '/')
  const text = readFileSync(file, 'utf8')
  for (const [re, label] of secretPatterns) if (re.test(text)) add(file, label)
  if (file.endsWith('.java')) {
    for (const [re, label] of forbidden) if (re.test(text)) add(file, label)
    if (/@(?:Request|Get|Post|Put|Patch|Delete)Mapping\s*\(\s*(?:value\s*=\s*|path\s*=\s*)?["']\/api\/v1\/admin/.test(text) && !/@PreAuthorize/.test(text)) {
      add(file, 'admin controller missing @PreAuthorize')
    }
    if (rel.endsWith('Controller.java') && !legacyControllerAllowlist.has(rel)) {
      for (const [re, label] of controllerForbidden) if (re.test(text)) add(file, label)
    }
  }
}

if (findings.length) {
  console.error('Static source audit failed:')
  for (const f of findings) console.error(' - ' + f)
  process.exit(1)
}
console.log(`Static source audit passed: ${files.length} files checked, 0 findings (legacy controller allowlist: ${legacyControllerAllowlist.size})`)
