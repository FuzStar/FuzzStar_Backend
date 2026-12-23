-- V17: Production Ops, Profile Showcase, Fursona Alt Forms, Open API & Developer Center
-- Developer OAuth2 apps, scoped API keys, fursona alternate forms/outfits, user profile showcases.

CREATE TABLE developer_apps (
    id              BIGINT PRIMARY KEY,
    owner_user_id   BIGINT       NOT NULL REFERENCES users(id),
    app_name        VARCHAR(120) NOT NULL,
    description     TEXT         NOT NULL DEFAULT '',
    homepage_url    VARCHAR(300) NOT NULL DEFAULT '',
    oauth_client_id VARCHAR(100) NOT NULL UNIQUE,
    redirect_uris   TEXT[]       NOT NULL DEFAULT '{}',
    scopes          TEXT[]       NOT NULL DEFAULT '{}',
    app_type        VARCHAR(24)  NOT NULL DEFAULT 'PUBLIC_SPA', -- PUBLIC_SPA, CONFIDENTIAL_SERVER
    status          VARCHAR(24)  NOT NULL DEFAULT 'ACTIVE',     -- ACTIVE, SUSPENDED, REVOKED
    webhook_url     VARCHAR(300) NOT NULL DEFAULT '',
    webhook_secret  VARCHAR(128) NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_developer_apps_owner ON developer_apps (owner_user_id, status);

CREATE TABLE developer_api_keys (
    id                 BIGINT PRIMARY KEY,
    app_id             BIGINT       NOT NULL REFERENCES developer_apps(id) ON DELETE CASCADE,
    owner_user_id      BIGINT       NOT NULL REFERENCES users(id),
    key_prefix         VARCHAR(24)  NOT NULL,
    key_hash           VARCHAR(128) NOT NULL UNIQUE,
    name               VARCHAR(80)  NOT NULL,
    scopes             TEXT[]       NOT NULL DEFAULT '{}',
    rate_limit_per_min INT          NOT NULL DEFAULT 60,
    expires_at         TIMESTAMPTZ,
    last_used_at       TIMESTAMPTZ,
    revoked            BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_developer_api_keys_app ON developer_api_keys (app_id, revoked);

CREATE TABLE fursona_alt_forms (
    id           BIGINT PRIMARY KEY,
    fursona_id   BIGINT       NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    form_name    VARCHAR(100) NOT NULL,
    description  TEXT         NOT NULL DEFAULT '',
    ref_media_id BIGINT       REFERENCES media_assets(id),
    sort_order   INT          NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursona_alt_forms_fursona ON fursona_alt_forms (fursona_id, sort_order);

CREATE TABLE user_profile_showcases (
    user_id            BIGINT PRIMARY KEY REFERENCES users(id),
    featured_fursona_id BIGINT      REFERENCES fursonas(id) ON DELETE SET NULL,
    pinned_artwork_ids BIGINT[]     NOT NULL DEFAULT '{}',
    pinned_badge_codes TEXT[]       NOT NULL DEFAULT '{}',
    banner_media_id    BIGINT       REFERENCES media_assets(id),
    theme_accent_hex   VARCHAR(7)   NOT NULL DEFAULT '#5B8DEF',
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('developer.portal.enabled', 'true', 'BOOLEAN', 'DEVELOPER', 'Enable self-service Developer Center and OAuth2 app registration', true),
('developer.max_apps_per_user', '5', 'INTEGER', 'DEVELOPER', 'Maximum active developer apps per user', true),
('developer.max_keys_per_app', '5', 'INTEGER', 'DEVELOPER', 'Maximum active API keys per developer app', true),
('developer.allowed_oauth_scopes', 'openid,profile,email,read:artworks,read:fursonas,read:conventions', 'STRING', 'DEVELOPER', 'Allowed OAuth 2.1 scopes for self-service apps', true),
('developer.allowed_api_scopes', 'read:profile,read:artworks,read:fursonas,read:conventions', 'STRING', 'DEVELOPER', 'Allowed API key scopes for Open API access', true),
('media.orphan_gc.enabled', 'true', 'BOOLEAN', 'MEDIA', 'Enable scheduled orphan media garbage collection', false),
('media.orphan_gc.grace_hours', '24', 'INTEGER', 'MEDIA', 'Hours before unreferenced media assets are eligible for GC', false),
('media.clip.enabled', 'true', 'BOOLEAN', 'MEDIA', 'Enable short fursuit clip and animated GIF validation', true),
('media.clip.max_size_bytes', '15728640', 'INTEGER', 'MEDIA', 'Maximum file size in bytes for short clips/GIFs (15MB default)', true),
('media.clip.max_duration_seconds', '30', 'INTEGER', 'MEDIA', 'Maximum duration in seconds for short fursuit clips', true),
('share.oembed.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable oEmbed and OpenGraph share card endpoints', true)
ON CONFLICT (config_key) DO NOTHING;
