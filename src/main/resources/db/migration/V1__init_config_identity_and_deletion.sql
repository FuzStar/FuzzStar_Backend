-- V1: Dynamic Configuration Center, Identity, Privacy, Invite Codes, Account Deletion, Bilateral Blocks

CREATE TABLE system_configs (
    config_key      VARCHAR(128) PRIMARY KEY,
    config_value    TEXT         NOT NULL,
    value_type      VARCHAR(32)  NOT NULL, -- STRING, INTEGER, BOOLEAN, JSON, CSV
    category        VARCHAR(64)  NOT NULL, -- FEATURE, AUTH, DELETION, MEDIA, MODERATION, PENALTY, RATE_LIMIT, SOCIAL
    description     TEXT         NOT NULL,
    is_public       BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_by      BIGINT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Seed dynamic configurations (zero hardcoded business rules in code)
INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
-- Feature flags
('feature.registration.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for new user registration', true),
('feature.registration.invite_only', 'false', 'BOOLEAN', 'FEATURE', 'Require invite code during registration', true),
('feature.fursona.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for fursona archive module', true),
('feature.fursuit.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for fursuit archive module', true),
('feature.gallery.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for artwork/photo gallery module', true),
('feature.convention.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for pure-info convention wiki module', true),
('feature.comment.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for comments', true),
('feature.social.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for follows/likes/bookmarks', true),
('feature.media.upload_enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for media uploads', true),
('feature.oidc.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for OAuth 2.1 / OIDC endpoints', false),

-- Auth & JWT & Cross-TLD CORS
('auth.jwt.algorithm', 'ES256', 'STRING', 'AUTH', 'JWS signing algorithm (ES256 or RS256)', false),
('auth.jwt.access_ttl_seconds', '900', 'INTEGER', 'AUTH', 'Access token lifetime in seconds (15m default)', false),
('auth.jwt.refresh_ttl_seconds', '1209600', 'INTEGER', 'AUTH', 'Refresh token lifetime in seconds (14d default)', false),
('auth.jwt.audience', 'fuzzstar-api', 'STRING', 'AUTH', 'Expected JWT audience claim', false),
('auth.jwk.rotation_days', '30', 'INTEGER', 'AUTH', 'Automatic JWK rotation interval in days', false),
('auth.jwk.grace_days', '7', 'INTEGER', 'AUTH', 'Grace period for retired JWK verification', false),
('auth.refresh.transport_mode', 'BODY_ONLY', 'STRING', 'AUTH', 'BODY_ONLY (cross-TLD SPA safe) or COOKIE_AND_BODY', true),
('auth.refresh.cookie_name', 'fs_refresh_token', 'STRING', 'AUTH', 'Cookie name when cookie mode is enabled', false),
('auth.refresh.cookie_secure', 'true', 'BOOLEAN', 'AUTH', 'Set Secure attribute on refresh cookie', false),
('auth.refresh.cookie_same_site', 'None', 'STRING', 'AUTH', 'SameSite attribute for cross-TLD refresh cookie', false),
('auth.cors.allowed_origins', 'http://localhost:3000,http://localhost:5173', 'CSV', 'AUTH', 'Allowed React frontend origins (supports cross-TLD)', false),
('auth.otp.ttl_seconds', '300', 'INTEGER', 'AUTH', 'Email OTP expiration time in seconds', false),
('auth.otp.cooldown_seconds', '60', 'INTEGER', 'AUTH', 'Minimum seconds between OTP sends per email', false),
('auth.otp.max_attempts', '5', 'INTEGER', 'AUTH', 'Maximum failed OTP verification attempts', false),
('auth.password.min_length', '8', 'INTEGER', 'AUTH', 'Minimum password length', true),
('auth.password.max_length', '128', 'INTEGER', 'AUTH', 'Maximum password length', true),

-- Account deletion (cooling-off + disclaimer)
('deletion.cooling_off_days', '7', 'INTEGER', 'DELETION', 'Cooling-off period in days before irreversible anonymization', true),
('deletion.disclaimer_version', '2026-12-v1', 'STRING', 'DELETION', 'Current account deletion disclaimer version', true),
('deletion.disclaimer_text', '申请注销后账号将进入冷静期并立即下线所有登录会话。冷静期内可凭身份验证撤销注销；冷静期满后，您的个人身份信息将被永久脱敏且不可恢复，凭据与 OAuth 授权将被清除，私有媒体将进入清理队列。已公开发布且被他人正常引用的非隐私内容可能以“已注销用户”身份保留或按法规处理。', 'STRING', 'DELETION', 'Account deletion disclaimer content shown to user', true),

-- Media sanitizer & watermark
('media.max_file_size_bytes', '15728640', 'INTEGER', 'MEDIA', 'Maximum uploaded image size in bytes (15MB)', true),
('media.max_dimension_px', '8192', 'INTEGER', 'MEDIA', 'Maximum width or height allowed (anti pixel-bomb)', true),
('media.allowed_mimes', 'image/jpeg,image/png,image/webp', 'CSV', 'MEDIA', 'Allowed image MIME types', true),
('media.thumb_max_width', '480', 'INTEGER', 'MEDIA', 'Thumbnail max width in pixels', false),
('media.display_max_width', '1920', 'INTEGER', 'MEDIA', 'Display image max width in pixels', false),
('media.display_quality', '88', 'INTEGER', 'MEDIA', 'Re-encoded JPEG/WebP quality (1-100)', false),
('media.watermark.enabled', 'true', 'BOOLEAN', 'MEDIA', 'Enable tiled anti-theft watermark on display images', true),
('media.watermark.template', 'FuzzStar · {label}', 'STRING', 'MEDIA', 'Watermark text template', false),
('media.watermark.opacity', '22', 'INTEGER', 'MEDIA', 'Watermark opacity percentage (1-100)', false),
('media.presign_ttl_seconds', '600', 'INTEGER', 'MEDIA', 'Short-lived S3 presigned GET URL TTL in seconds', false),

-- Moderation & compliance
('moderation.mode', 'POST_THEN_REVIEW', 'STRING', 'MODERATION', 'POST_THEN_REVIEW or REVIEW_THEN_POST', false),
('moderation.require_human_created_declaration', 'true', 'BOOLEAN', 'MODERATION', 'Force explicit declaration that artwork is human-created (no AI)', true),
('moderation.sensitive_word.enabled', 'true', 'BOOLEAN', 'MODERATION', 'Enable DFA sensitive word filtering', false),
('moderation.sensitive_word.block_on_hit', 'true', 'BOOLEAN', 'MODERATION', 'Block submission on hit vs queue for manual review', false),
('moderation.external_link_allowed_domains', 'bilibili.com,weibo.com,xiaohongshu.com,lofter.com,x.com,twitter.com,bsky.app', 'CSV', 'SOCIAL', 'Allowed non-commercial social profile domains', true),
('moderation.max_tags_per_item', '12', 'INTEGER', 'MODERATION', 'Maximum tags per fursona or artwork', true),

-- Penalty & pledge template
('penalty.pledge.version', '2026-12-v1', 'STRING', 'PENALTY', 'Current compliance pledge version', true),
('penalty.pledge.template', '我已认真阅读并理解社区规范：本社区严格保持全年龄（SFW）、纯人工原创（禁止 AI 生成）、零交易零购票。我承诺今后遵守相关规定，如再次违规愿意接受更严厉的处罚。', 'STRING', 'PENALTY', 'Compliance pledge text required for PLEDGE unban', true),
('penalty.pledge.require_exact_phrase', '我承诺遵守社区规范', 'STRING', 'PENALTY', 'Confirmation phrase user must type when signing pledge', true),

-- Dynamic rate limits (requests per minute)
('ratelimit.default_per_minute', '120', 'INTEGER', 'RATE_LIMIT', 'Default authenticated API rate limit per minute', false),
('ratelimit.auth_per_minute', '20', 'INTEGER', 'RATE_LIMIT', 'Auth endpoint rate limit per minute per IP', false),
('ratelimit.upload_per_minute', '15', 'INTEGER', 'RATE_LIMIT', 'Media upload rate limit per minute per user', false),
('ratelimit.write_per_minute', '30', 'INTEGER', 'RATE_LIMIT', 'Content creation/comment rate limit per minute per user', false);

CREATE TABLE users (
    id                  BIGINT PRIMARY KEY,
    username            VARCHAR(40)  NOT NULL,
    nickname            VARCHAR(64)  NOT NULL,
    email               VARCHAR(160) NOT NULL,
    email_verified      BOOLEAN      NOT NULL DEFAULT FALSE,
    phone_hash          VARCHAR(128),
    password_hash       VARCHAR(255),
    avatar_media_id     BIGINT,
    bio                 VARCHAR(500) NOT NULL DEFAULT '',
    external_links      JSONB        NOT NULL DEFAULT '[]'::jsonb,
    status              VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, PENDING_DELETION, DELETED
    security_version    INT          NOT NULL DEFAULT 1,
    role                VARCHAR(32)  NOT NULL DEFAULT 'USER',   -- USER, MODERATOR, ADMIN
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at          TIMESTAMPTZ
);

CREATE UNIQUE INDEX uk_users_username_active ON users (LOWER(username)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uk_users_email_active ON users (LOWER(email)) WHERE deleted_at IS NULL;

CREATE TABLE user_privacy_settings (
    user_id                 BIGINT PRIMARY KEY REFERENCES users(id),
    profile_visibility      VARCHAR(32) NOT NULL DEFAULT 'PUBLIC', -- PUBLIC, FOLLOWERS_ONLY, PRIVATE
    comment_permission      VARCHAR(32) NOT NULL DEFAULT 'EVERYONE', -- EVERYONE, FOLLOWERS_ONLY, NOBODY
    fursona_tag_approval    VARCHAR(32) NOT NULL DEFAULT 'REQUIRE_APPROVAL', -- AUTO_APPROVE, REQUIRE_APPROVAL
    default_watermark_on    BOOLEAN     NOT NULL DEFAULT TRUE,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE invite_codes (
    id              BIGINT PRIMARY KEY,
    code            VARCHAR(32) NOT NULL UNIQUE,
    issuer_user_id  BIGINT REFERENCES users(id),
    max_uses        INT         NOT NULL DEFAULT 1,
    used_count      INT         NOT NULL DEFAULT 0,
    expires_at      TIMESTAMPTZ,
    enabled         BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE account_deletion_requests (
    id                      BIGINT PRIMARY KEY,
    user_id                 BIGINT      NOT NULL REFERENCES users(id),
    status                  VARCHAR(32) NOT NULL DEFAULT 'COOLING_OFF', -- COOLING_OFF, CANCELLED, COMPLETED
    disclaimer_version      VARCHAR(64) NOT NULL,
    disclaimer_accepted_at  TIMESTAMPTZ NOT NULL,
    verified_by             VARCHAR(32) NOT NULL, -- PASSWORD, EMAIL_OTP
    requested_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    execute_after           TIMESTAMPTZ NOT NULL,
    cancelled_at            TIMESTAMPTZ,
    completed_at            TIMESTAMPTZ,
    request_ip_hash         VARCHAR(128)
);

CREATE INDEX idx_deletion_requests_pending ON account_deletion_requests (status, execute_after);
CREATE UNIQUE INDEX uk_deletion_requests_active_user ON account_deletion_requests (user_id) WHERE status = 'COOLING_OFF';

CREATE TABLE user_blocks (
    blocker_id  BIGINT      NOT NULL REFERENCES users(id),
    blocked_id  BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (blocker_id, blocked_id),
    CONSTRAINT chk_user_blocks_self CHECK (blocker_id <> blocked_id)
);

CREATE INDEX idx_user_blocks_blocked ON user_blocks (blocked_id);
