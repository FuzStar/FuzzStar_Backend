-- V11: Community culture (fursuit tagging, ref hotspots, taxonomy, creator directory),
-- community engagement (following feed, co-authors, badges, announcements),
-- and security suite (TOTP 2FA, 25-char emergency recovery codes, customizable notification prefs, dHash anti-theft).

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS creator_status_badge VARCHAR(32) NOT NULL DEFAULT 'NONE',
    ADD COLUMN IF NOT EXISTS creator_directory_listed BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE media_assets
    ADD COLUMN IF NOT EXISTS dhash VARCHAR(16) NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_media_assets_dhash ON media_assets (dhash);

-- Module 1: Culture
CREATE TABLE artwork_fursuit_tags (
    id                BIGINT PRIMARY KEY,
    artwork_id        BIGINT      NOT NULL REFERENCES artworks(id),
    fursuit_id        BIGINT      NOT NULL REFERENCES fursuits(id),
    tagged_by_user_id BIGINT      NOT NULL REFERENCES users(id),
    claim_status      VARCHAR(24) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at       TIMESTAMPTZ,
    UNIQUE (artwork_id, fursuit_id)
);

CREATE INDEX idx_artwork_fursuit_tags_suit ON artwork_fursuit_tags (fursuit_id, claim_status);

CREATE TABLE fursona_ref_hotspots (
    id          BIGINT PRIMARY KEY,
    fursona_id  BIGINT           NOT NULL REFERENCES fursonas(id),
    media_id    BIGINT           REFERENCES media_assets(id),
    label       VARCHAR(80)      NOT NULL,
    note        VARCHAR(500)     NOT NULL DEFAULT '',
    color_hex   VARCHAR(16)      NOT NULL DEFAULT '',
    pos_x       DOUBLE PRECISION NOT NULL,
    pos_y       DOUBLE PRECISION NOT NULL,
    sort_order  INT              NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ      NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursona_ref_hotspots_fursona ON fursona_ref_hotspots (fursona_id, sort_order);

CREATE TABLE species_taxonomy (
    id          BIGINT PRIMARY KEY,
    slug        VARCHAR(80)  NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    parent_id   BIGINT       REFERENCES species_taxonomy(id),
    aliases     TEXT[]       NOT NULL DEFAULT '{}',
    description VARCHAR(500) NOT NULL DEFAULT '',
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE tag_aliases (
    id            BIGINT PRIMARY KEY,
    alias         VARCHAR(80) NOT NULL UNIQUE,
    canonical_tag VARCHAR(80) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Module 2: Community & Retention
CREATE TABLE artwork_coauthors (
    id          BIGINT PRIMARY KEY,
    artwork_id  BIGINT      NOT NULL REFERENCES artworks(id),
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    role_label  VARCHAR(64) NOT NULL DEFAULT 'CO_AUTHOR',
    status      VARCHAR(24) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    invited_by  BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ,
    UNIQUE (artwork_id, user_id)
);

CREATE INDEX idx_artwork_coauthors_user ON artwork_coauthors (user_id, status);

CREATE TABLE community_badges (
    id          BIGINT PRIMARY KEY,
    code        VARCHAR(64)  NOT NULL UNIQUE,
    name        VARCHAR(80)  NOT NULL,
    description VARCHAR(300) NOT NULL DEFAULT '',
    icon_key    VARCHAR(80)  NOT NULL DEFAULT '',
    category    VARCHAR(32)  NOT NULL DEFAULT 'COMMUNITY',
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE user_badges (
    id           BIGINT PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users(id),
    badge_id     BIGINT       NOT NULL REFERENCES community_badges(id),
    granted_by   BIGINT       REFERENCES users(id),
    grant_reason VARCHAR(200) NOT NULL DEFAULT '',
    pinned       BOOLEAN      NOT NULL DEFAULT FALSE,
    granted_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, badge_id)
);

CREATE INDEX idx_user_badges_user ON user_badges (user_id);

CREATE TABLE announcements (
    id               BIGINT PRIMARY KEY,
    title            VARCHAR(160) NOT NULL,
    content_markdown TEXT         NOT NULL DEFAULT '',
    category         VARCHAR(32)  NOT NULL DEFAULT 'NOTICE', -- NOTICE, MAINTENANCE, RULE_UPDATE
    pinned           BOOLEAN      NOT NULL DEFAULT FALSE,
    require_ack      BOOLEAN      NOT NULL DEFAULT FALSE,
    published        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       BIGINT       REFERENCES users(id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE announcement_acks (
    id              BIGINT PRIMARY KEY,
    announcement_id BIGINT      NOT NULL REFERENCES announcements(id),
    user_id         BIGINT      NOT NULL REFERENCES users(id),
    acked_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (announcement_id, user_id)
);

-- Module 3: Security (TOTP 2FA, 25-char Recovery Codes, Notification Preferences, Image dHash Blocklist)
CREATE TABLE user_mfa_totp (
    user_id       BIGINT PRIMARY KEY REFERENCES users(id),
    secret_base32 VARCHAR(128) NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    verified_at   TIMESTAMPTZ,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE user_recovery_codes (
    id         BIGINT PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users(id),
    code_hash  VARCHAR(128) NOT NULL,
    code_hint  VARCHAR(16)  NOT NULL DEFAULT '',
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_recovery_codes_user ON user_recovery_codes (user_id, used_at);

CREATE TABLE user_notification_preferences (
    user_id                    BIGINT PRIMARY KEY REFERENCES users(id),
    in_app_enabled             BOOLEAN     NOT NULL DEFAULT TRUE,
    email_enabled              BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_new_device_login    BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_security_alerts     BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_social_interactions BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_tag_claims          BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_coauthor_invites    BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_announcements       BOOLEAN     NOT NULL DEFAULT TRUE,
    updated_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE blocked_media_hashes (
    id         BIGINT PRIMARY KEY,
    dhash      VARCHAR(16)  NOT NULL UNIQUE,
    reason     VARCHAR(255) NOT NULL DEFAULT '',
    created_by BIGINT       REFERENCES users(id),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Dynamic configs (zero hardcoding)
INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.creator_directory.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for non-commercial creator directory', true),
('feature.badges.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for community纪念 badges', true),
('feature.announcements.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for announcements and rule updates', true),
('feature.mfa_totp.enabled', 'true', 'BOOLEAN', 'AUTH', 'Global switch for TOTP 2FA', true),
('auth.recovery_code.length', '25', 'INTEGER', 'AUTH', 'Emergency recovery code raw length (without dashes)', true),
('auth.recovery_code.batch_count', '8', 'INTEGER', 'AUTH', 'Number of emergency recovery codes generated per batch', true),
('auth.totp.issuer', 'FuzzStar', 'STRING', 'AUTH', 'TOTP issuer label shown in authenticator apps', true),
('auth.new_device_alert.enabled', 'true', 'BOOLEAN', 'AUTH', 'Send alerts on new device login when user opted in', true),
('media.dhash.block_threshold', '6', 'INTEGER', 'MEDIA', 'Max Hamming distance for blocking similar banned images', false),
('identity.allowed_creator_status_badges', 'NONE,OPEN_ART_TRADE,SHOWCASE_ONLY,HIATUS,OPEN_COLLAB', 'STRING', 'IDENTITY', 'Allowed non-commercial creator status badges', true)
ON CONFLICT (config_key) DO NOTHING;
