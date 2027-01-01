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

const legacyControllerAllowlist = new Set([])
const controllerForbidden = [
  [/\b(?:private|protected|public)\s+(?:final\s+)?[\w<>]*(?:Mapper|JdbcTemplate|RedisTemplate)\b/, 'controller must not inject Mapper/JdbcTemplate/RedisTemplate; delegate to a Service'],
  [/@Transactional\b/, 'controller must not declare @Transactional; move transaction boundary to a Service'],
  [/\b(?:LambdaQueryWrapper|UpdateWrapper)\b|\.(?:insert|updateById|deleteById|selectList|selectById|selectOne|selectCount)\s*\(/, 'controller must not execute direct database queries; delegate to a Service']
]

// Frozen baselines: no NEW occurrences allowed; shrink as modules are refactored.
const legacyQueryForListAllowlist = new Set([
  'src/main/java/com/fuzstar/backend/community/logic/CommunityDeepLogicService.java',
  'src/main/java/com/fuzstar/backend/fursona/deep/FandomDeepLogicService.java',
  'src/main/java/com/fuzstar/backend/map/service/CityMapService.java',
  'src/main/java/com/fuzstar/backend/map/service/FriendPlazaService.java',
  'src/main/java/com/fuzstar/backend/moderation/collab/ModerationCollaborationService.java',
  'src/main/java/com/fuzstar/backend/risk/reputation/ReputationAndCredibilityService.java',
  'src/main/java/com/fuzstar/backend/social/preference/NotificationPreferenceService.java'
])

const legacyOptionalAutowiredAllowlist = new Set([
  'src/main/java/com/fuzstar/backend/chat/service/ChatRealtimeHub.java',
  'src/main/java/com/fuzstar/backend/chat/service/GroupChatService.java',
  'src/main/java/com/fuzstar/backend/common/cache/CounterBufferService.java',
  'src/main/java/com/fuzstar/backend/common/cluster/ClusterSyncBus.java',
  'src/main/java/com/fuzstar/backend/common/cluster/RedisClusterPubSubConfig.java',
  'src/main/java/com/fuzstar/backend/common/event/CommunityDomainEventListener.java',
  'src/main/java/com/fuzstar/backend/common/mq/RedisStreamMessageQueueGateway.java',
  'src/main/java/com/fuzstar/backend/common/outbox/OutboxService.java',
  'src/main/java/com/fuzstar/backend/common/web/GlobalMuteAndMinorInterceptor.java',
  'src/main/java/com/fuzstar/backend/common/web/IdempotencyFilter.java',
  'src/main/java/com/fuzstar/backend/common/web/SecurityHeadersFilter.java',
  'src/main/java/com/fuzstar/backend/community/service/CommunityEngagementService.java',
  'src/main/java/com/fuzstar/backend/compliance/copyright/service/CopyrightTakedownService.java',
  'src/main/java/com/fuzstar/backend/config/WebMvcConfig.java',
  'src/main/java/com/fuzstar/backend/configcenter/DynamicConfigController.java',
  'src/main/java/com/fuzstar/backend/creator/service/CommissionBoardService.java',
  'src/main/java/com/fuzstar/backend/creator/service/ConventionPhotoClaimService.java',
  'src/main/java/com/fuzstar/backend/creator/service/ExternalChallengeVerifier.java',
  'src/main/java/com/fuzstar/backend/culture/service/CultureFeatureService.java',
  'src/main/java/com/fuzstar/backend/developer/controller/DeveloperPortalController.java',
  'src/main/java/com/fuzstar/backend/developer/service/DeveloperPortalService.java',
  'src/main/java/com/fuzstar/backend/developer/service/OpenApiService.java',
  'src/main/java/com/fuzstar/backend/dm/enhanced/DmSseHub.java',
  'src/main/java/com/fuzstar/backend/ecosystem/service/ClubsAndExchangeService.java',
  'src/main/java/com/fuzstar/backend/ecosystem/service/ColorPaletteAndCareService.java',
  'src/main/java/com/fuzstar/backend/ecosystem/service/ProvenanceAndI18nService.java',
  'src/main/java/com/fuzstar/backend/engagement/service/CommunityCurationService.java',
  'src/main/java/com/fuzstar/backend/engagement/service/CommunityInteractionService.java',
  'src/main/java/com/fuzstar/backend/engagement/service/FursonaCultureService.java',
  'src/main/java/com/fuzstar/backend/forum/enhanced/service/ForumEnhancedService.java',
  'src/main/java/com/fuzstar/backend/forum/service/ForumEngagementService.java',
  'src/main/java/com/fuzstar/backend/forum/service/ForumPostService.java',
  'src/main/java/com/fuzstar/backend/forum/service/ForumTopicService.java',
  'src/main/java/com/fuzstar/backend/fursona/service/FursonaService.java',
  'src/main/java/com/fuzstar/backend/gallery/service/ArtworkService.java',
  'src/main/java/com/fuzstar/backend/growth/service/ConventionCommunityService.java',
  'src/main/java/com/fuzstar/backend/growth/service/CreatorVerificationService.java',
  'src/main/java/com/fuzstar/backend/growth/service/GrowthAndPointsService.java',
  'src/main/java/com/fuzstar/backend/identity/AccountDeletionController.java',
  'src/main/java/com/fuzstar/backend/identity/AccountDeletionService.java',
  'src/main/java/com/fuzstar/backend/identity/AsyncDataExportService.java',
  'src/main/java/com/fuzstar/backend/identity/memorial/service/MemorialAccountService.java',
  'src/main/java/com/fuzstar/backend/identity/service/DataExportService.java',
  'src/main/java/com/fuzstar/backend/identity/service/IdentityService.java',
  'src/main/java/com/fuzstar/backend/identity/sms/AdminSmsConfigController.java',
  'src/main/java/com/fuzstar/backend/mail/controller/AdminMailController.java',
  'src/main/java/com/fuzstar/backend/mail/service/DynamicMailService.java',
  'src/main/java/com/fuzstar/backend/map/service/CityMapService.java',
  'src/main/java/com/fuzstar/backend/media/service/MediaAccessGuard.java',
  'src/main/java/com/fuzstar/backend/media/service/MediaHashAdminService.java',
  'src/main/java/com/fuzstar/backend/media/service/MediaService.java',
  'src/main/java/com/fuzstar/backend/media/service/OrphanMediaCleanupJob.java',
  'src/main/java/com/fuzstar/backend/moderation/service/AuditLogService.java',
  'src/main/java/com/fuzstar/backend/moderation/service/ModerationService.java',
  'src/main/java/com/fuzstar/backend/penalty/PenaltyService.java',
  'src/main/java/com/fuzstar/backend/platform/service/AdminOpsToolkitService.java',
  'src/main/java/com/fuzstar/backend/platform/service/FacetedSearchService.java',
  'src/main/java/com/fuzstar/backend/platform/service/OEmbedShareService.java',
  'src/main/java/com/fuzstar/backend/platform/service/ProfileAndFormsService.java',
  'src/main/java/com/fuzstar/backend/search/ElasticsearchSearchGateway.java',
  'src/main/java/com/fuzstar/backend/search/SearchService.java',
  'src/main/java/com/fuzstar/backend/security/auth/AccountLockoutService.java',
  'src/main/java/com/fuzstar/backend/security/auth/AuthController.java',
  'src/main/java/com/fuzstar/backend/security/auth/AuthService.java',
  'src/main/java/com/fuzstar/backend/security/auth/EmailOtpService.java',
  'src/main/java/com/fuzstar/backend/security/auth/EmailTemplateService.java',
  'src/main/java/com/fuzstar/backend/security/auth/JwtAuthenticationFilter.java',
  'src/main/java/com/fuzstar/backend/security/auth/NewDeviceAlertService.java',
  'src/main/java/com/fuzstar/backend/security/auth/RefreshTokenService.java',
  'src/main/java/com/fuzstar/backend/security/dpop/DpopProofService.java',
  'src/main/java/com/fuzstar/backend/security/idp/OidcClientAdminController.java',
  'src/main/java/com/fuzstar/backend/security/mfa/MfaController.java',
  'src/main/java/com/fuzstar/backend/security/mfa/MfaService.java',
  'src/main/java/com/fuzstar/backend/security/mfa/RecoveryCodeService.java',
  'src/main/java/com/fuzstar/backend/security/qr/QrLoginService.java',
  'src/main/java/com/fuzstar/backend/security/qr/QrSseHub.java',
  'src/main/java/com/fuzstar/backend/security/rbac/service/RbacService.java',
  'src/main/java/com/fuzstar/backend/security/stepup/StepUpAuthService.java',
  'src/main/java/com/fuzstar/backend/security/webauthn/WebAuthnService.java',
  'src/main/java/com/fuzstar/backend/social/controller/NotificationController.java',
  'src/main/java/com/fuzstar/backend/social/service/NotificationService.java',
  'src/main/java/com/fuzstar/backend/social/service/NotificationSseHub.java',
  'src/main/java/com/fuzstar/backend/social/service/SocialService.java'
])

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
    if (/\bqueryForList\s*\(/.test(text) && !legacyQueryForListAllowlist.has(rel)) {
      add(file, 'new raw queryForList usage; prefer MyBatis-Plus Mapper/Entity')
    }
    if (/@Autowired\s*\(\s*required\s*=\s*false\s*\)/.test(text) && !legacyOptionalAutowiredAllowlist.has(rel)) {
      add(file, 'new @Autowired(required = false) field injection; prefer constructor injection')
    }
    if (/\bLocalDate\.now\(\s*\)/.test(text)) {
      add(file, 'LocalDate.now() without explicit Clock/ZoneOffset.UTC')
    }
  }
}

if (findings.length) {
  console.error('Static source audit failed:')
  for (const f of findings) console.error(' - ' + f)
  process.exit(1)
}
console.log(`Static source audit passed: ${files.length} files checked, 0 findings (controller allowlist: ${legacyControllerAllowlist.size}, optional @Autowired baseline: ${legacyOptionalAutowiredAllowlist.size}, queryForList baseline: ${legacyQueryForListAllowlist.size})`)
