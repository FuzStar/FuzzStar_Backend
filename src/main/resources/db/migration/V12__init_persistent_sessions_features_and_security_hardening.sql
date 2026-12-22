-- V12: Persistent sessions (PostgreSQL backing for Redis restart resilience),
-- deep security hardening (lockout, MFA challenge/encryption, idempotency, security headers),
-- and new community/governance features (drafts/scheduled publish, licenses/no-AI, comment pin/toggle,
-- RSS feeds, admin analytics, ops alert webhooks, community guidelines versioning).

CREATE TABLE user_session_families (
    family_id    VARCHAR(64)  PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users(id),
    device_hash  VARCHAR(128) NOT NULL DEFAULT '',
    device_label VARCHAR(120) NOT NULL DEFAULT '',
    revoked      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_used_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_user_session_families_user ON user_session_families (user_id, revoked, expires_at);

CREATE TABLE user_refresh_tokens (
    token_hash  VARCHAR(128) PRIMARY KEY,
    family_id   VARCHAR(64)  NOT NULL REFERENCES user_session_families(family_id) ON DELETE CASCADE,
    user_id     BIGINT       NOT NULL REFERENCES users(id),
    status      VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, ROTATED, REVOKED
    device_hash VARCHAR(128) NOT NULL DEFAULT '',
    issued_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_user_refresh_tokens_family ON user_refresh_tokens (family_id);

ALTER TABLE artworks
    ADD COLUMN IF NOT EXISTS publish_status       VARCHAR(24) NOT NULL DEFAULT 'PUBLISHED',
    ADD COLUMN IF NOT EXISTS scheduled_publish_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS license_code         VARCHAR(48) NOT NULL DEFAULT 'ALL_RIGHTS_RESERVED',
    ADD COLUMN IF NOT EXISTS no_ai_training       BOOLEAN     NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS comments_disabled    BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS pinned_comment_id    BIGINT;

CREATE INDEX IF NOT EXISTS idx_artworks_scheduled_publish ON artworks (publish_status, scheduled_publish_at) WHERE deleted_at IS NULL;

CREATE TABLE ops_webhooks (
    id          BIGINT PRIMARY KEY,
    name        VARCHAR(80)  NOT NULL,
    target_url  VARCHAR(500) NOT NULL,
    secret_key  VARCHAR(128) NOT NULL DEFAULT '',
    event_types TEXT[]       NOT NULL DEFAULT '{}',
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  BIGINT       REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE community_guidelines (
    id               BIGINT PRIMARY KEY,
    version          VARCHAR(32)  NOT NULL UNIQUE,
    title            VARCHAR(160) NOT NULL,
    content_markdown TEXT         NOT NULL DEFAULT '',
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       BIGINT       REFERENCES users(id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE guideline_acks (
    id                BIGINT PRIMARY KEY,
    guideline_version VARCHAR(32) NOT NULL,
    user_id           BIGINT      NOT NULL REFERENCES users(id),
    acked_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (guideline_version, user_id)
);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('auth.lockout.enabled', 'true', 'BOOLEAN', 'AUTH', 'Enable account-level progressive lockout after repeated login failures', false),
('auth.lockout.max_failures', '5', 'INTEGER', 'AUTH', 'Consecutive failed login attempts before account lockout', false),
('auth.lockout.window_seconds', '900', 'INTEGER', 'AUTH', 'Failure counting window in seconds', false),
('auth.lockout.base_lock_seconds', '300', 'INTEGER', 'AUTH', 'Base lockout duration in seconds', false),
('auth.mfa.challenge_ttl_seconds', '300', 'INTEGER', 'AUTH', 'TTL for short-lived MFA login challenge token', false),
('auth.step_up.enabled', 'true', 'BOOLEAN', 'AUTH', 'Require step-up verification for sensitive actions', false),
('security.idempotency.enabled', 'true', 'BOOLEAN', 'SECURITY', 'Enable Idempotency-Key deduplication for mutating API requests', false),
('security.idempotency.ttl_seconds', '300', 'INTEGER', 'SECURITY', 'TTL for Idempotency-Key locks in Redis', false),
('security.headers.no_ai_robots', 'true', 'BOOLEAN', 'SECURITY', 'Emit X-Robots-Tag: noai, noimageai on API responses', true),
('feature.rss.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable read-only RSS feeds for artworks and public profiles', true),
('feature.drafts.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable drafts and scheduled publishing for artworks', true),
('gallery.allowed_licenses', 'ALL_RIGHTS_RESERVED,CC_BY_NC_ND,CC_BY_NC_SA,AVATAR_WITH_CREDIT,NO_REPOST', 'STRING', 'FEATURE', 'Allowed non-commercial artwork license codes', true),
('ops.webhooks.enabled', 'true', 'BOOLEAN', 'SECURITY', 'Enable outgoing HMAC-signed ops/security alert webhooks', false)
ON CONFLICT (config_key) DO NOTHING;
