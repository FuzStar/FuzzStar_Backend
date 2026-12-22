-- V9: Extended community features (Albums, Worlds, Fursuit Logs, Muted Filters, Prompts) + Reserved Search/Ranking/Compliance SPI configs

CREATE TABLE albums (
    id              BIGINT PRIMARY KEY,
    owner_user_id   BIGINT       NOT NULL REFERENCES users(id),
    title           VARCHAR(120) NOT NULL,
    description     TEXT         NOT NULL DEFAULT '',
    convention_id   BIGINT       REFERENCES conventions(id),
    cover_media_id  BIGINT       REFERENCES media_assets(id),
    visibility      VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC', -- PUBLIC, FOLLOWERS_ONLY, PRIVATE
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at      TIMESTAMPTZ
);

CREATE INDEX idx_albums_owner ON albums (owner_user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_albums_convention ON albums (convention_id) WHERE deleted_at IS NULL;

CREATE TABLE album_artworks (
    id          BIGINT PRIMARY KEY,
    album_id    BIGINT      NOT NULL REFERENCES albums(id),
    artwork_id  BIGINT      NOT NULL REFERENCES artworks(id),
    sort_order  INT         NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (album_id, artwork_id)
);

CREATE TABLE worlds (
    id              BIGINT PRIMARY KEY,
    owner_user_id   BIGINT       NOT NULL REFERENCES users(id),
    slug            VARCHAR(100) NOT NULL UNIQUE,
    name            VARCHAR(120) NOT NULL,
    summary         VARCHAR(500) NOT NULL DEFAULT '',
    lore_markdown   TEXT         NOT NULL DEFAULT '',
    rules_markdown  TEXT         NOT NULL DEFAULT '',
    cover_media_id  BIGINT       REFERENCES media_assets(id),
    visibility      VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at      TIMESTAMPTZ
);

CREATE INDEX idx_worlds_owner ON worlds (owner_user_id) WHERE deleted_at IS NULL;

CREATE TABLE world_fursonas (
    id          BIGINT PRIMARY KEY,
    world_id    BIGINT      NOT NULL REFERENCES worlds(id),
    fursona_id  BIGINT      NOT NULL REFERENCES fursonas(id),
    role_title  VARCHAR(80) NOT NULL DEFAULT '',
    status      VARCHAR(32) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    added_by    BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (world_id, fursona_id)
);

CREATE TABLE fursuit_logs (
    id              BIGINT PRIMARY KEY,
    fursuit_id      BIGINT       NOT NULL REFERENCES fursuits(id),
    owner_user_id   BIGINT       NOT NULL REFERENCES users(id),
    log_type        VARCHAR(32)  NOT NULL DEFAULT 'CARE_PRIVATE', -- CARE_PRIVATE, OUTING_PUBLIC
    title           VARCHAR(120) NOT NULL,
    content         TEXT         NOT NULL DEFAULT '',
    convention_id   BIGINT       REFERENCES conventions(id),
    event_date      DATE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursuit_logs_suit ON fursuit_logs (fursuit_id, event_date DESC);

CREATE TABLE user_muted_filters (
    id              BIGINT PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(id),
    filter_type     VARCHAR(24)  NOT NULL DEFAULT 'TAG', -- TAG, KEYWORD
    filter_value    VARCHAR(80)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, filter_type, filter_value)
);

CREATE INDEX idx_user_muted_filters_user ON user_muted_filters (user_id);

CREATE TABLE community_prompts (
    id                      BIGINT PRIMARY KEY,
    slug                    VARCHAR(100) NOT NULL UNIQUE,
    title                   VARCHAR(160) NOT NULL,
    description_markdown    TEXT         NOT NULL DEFAULT '',
    tag                     VARCHAR(64)  NOT NULL,
    cover_media_id          BIGINT       REFERENCES media_assets(id),
    start_at                TIMESTAMPTZ,
    end_at                  TIMESTAMPTZ,
    status                  VARCHAR(32)  NOT NULL DEFAULT 'PUBLISHED', -- DRAFT, PUBLISHED, ARCHIVED
    created_by              BIGINT       REFERENCES users(id),
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_community_prompts_tag ON community_prompts (tag);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.albums.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for photographer albums/collections', true),
('feature.worlds.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for lore worlds', true),
('feature.prompts.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for non-commercial community prompts', true),
('feature.search.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Global switch for global search', true),
('search.provider', 'POSTGRES', 'STRING', 'FEATURE', 'Search engine provider: POSTGRES or ELASTICSEARCH (reserved SPI)', false),
('feed.ranking.strategy', 'CHRONOLOGICAL', 'STRING', 'FEATURE', 'Feed ranking strategy: CHRONOLOGICAL (default) or custom reserved SPI', false),
('media.quota.daily_upload_limit', '50', 'INTEGER', 'MEDIA', 'Max images uploaded per user per 24 hours', true),
('media.quota.total_bytes_limit', '1073741824', 'INTEGER', 'MEDIA', 'Max total stored image bytes per user (1GB default)', true),
('media.cleanup.orphan_retention_days', '3', 'INTEGER', 'MEDIA', 'Days before soft-deleted media objects are removed from RustFS', false),
('moderation.image_safety.provider', 'LOCAL_ONLY', 'STRING', 'MODERATION', 'Image safety SPI provider: LOCAL_ONLY, ALIYUN, or TENCENT', false),
('identity.sms.provider', 'DISABLED', 'STRING', 'AUTH', 'SMS real-name verification SPI provider: DISABLED, ALIYUN, or TENCENT', false),
('identity.muted_filters.max_count', '100', 'INTEGER', 'SOCIAL', 'Max muted tags/keywords per user', true)
ON CONFLICT (config_key) DO NOTHING;
