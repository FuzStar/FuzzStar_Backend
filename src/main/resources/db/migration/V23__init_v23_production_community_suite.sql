-- V23: Production Community & Infrastructure Suite
-- 1. pg_trgm + GIN indexes for real full-text/fuzzy search and array tag filtering
-- 2. Commission boards (info-only, zero payments) & queue slots
-- 3. Convention photo claims
-- 4. External social bindings & automated challenge verification toggle
-- 5. Trending tag snapshots
-- 6. Async personal data export jobs
-- 7. S3 direct upload sessions

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_artworks_title_trgm ON artworks USING gin (title gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_artworks_tags_gin ON artworks USING gin (tags);
CREATE INDEX IF NOT EXISTS idx_fursonas_name_trgm ON fursonas USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_conventions_name_trgm ON conventions USING gin (name gin_trgm_ops);

CREATE TABLE IF NOT EXISTS creator_commission_boards (
    user_id            BIGINT PRIMARY KEY REFERENCES users(id),
    status             VARCHAR(24)  NOT NULL DEFAULT 'CLOSED', -- OPEN, WAITLIST, CLOSED
    headline           VARCHAR(160) NOT NULL DEFAULT '',
    turnaround_note    VARCHAR(200) NOT NULL DEFAULT '',
    external_queue_url VARCHAR(500) NOT NULL DEFAULT '',
    rules_markdown     TEXT         NOT NULL DEFAULT '',
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS creator_queue_slots (
    id              BIGINT PRIMARY KEY,
    creator_user_id BIGINT       NOT NULL REFERENCES users(id),
    slot_label      VARCHAR(120) NOT NULL,
    stage           VARCHAR(24)  NOT NULL DEFAULT 'QUEUED', -- QUEUED, SKETCH, LINEART, COLORING, COMPLETED
    sort_order      INT          NOT NULL DEFAULT 0,
    note            VARCHAR(300) NOT NULL DEFAULT '',
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_creator_queue_slots_creator ON creator_queue_slots (creator_user_id, sort_order, id);

CREATE TABLE IF NOT EXISTS convention_photo_claims (
    id                   BIGINT PRIMARY KEY,
    artwork_id           BIGINT       NOT NULL REFERENCES artworks(id),
    convention_id        BIGINT       REFERENCES conventions(id),
    photographer_user_id BIGINT       NOT NULL REFERENCES users(id),
    claimer_user_id      BIGINT       NOT NULL REFERENCES users(id),
    fursona_id           BIGINT       REFERENCES fursonas(id),
    fursuit_id           BIGINT       REFERENCES fursuits(id),
    spot_label           VARCHAR(120) NOT NULL DEFAULT '',
    status               VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at          TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_photo_claims_photographer ON convention_photo_claims (photographer_user_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_photo_claims_fursuit ON convention_photo_claims (fursuit_id, status);

CREATE TABLE IF NOT EXISTS user_social_bindings (
    id           BIGINT PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users(id),
    provider     VARCHAR(32)  NOT NULL,
    external_uid VARCHAR(128) NOT NULL,
    profile_url  VARCHAR(500) NOT NULL,
    display_name VARCHAR(120) NOT NULL DEFAULT '',
    verified     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, provider)
);

CREATE TABLE IF NOT EXISTS trending_tag_snapshots (
    tag           VARCHAR(64) PRIMARY KEY,
    artwork_count BIGINT      NOT NULL,
    computed_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS data_export_jobs (
    id            BIGINT PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users(id),
    status        VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, READY, FAILED
    object_key    VARCHAR(512) NOT NULL DEFAULT '',
    size_bytes    BIGINT       NOT NULL DEFAULT 0,
    error_message VARCHAR(500) NOT NULL DEFAULT '',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    completed_at  TIMESTAMPTZ,
    expires_at    TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_data_export_jobs_user ON data_export_jobs (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS media_direct_uploads (
    id                  BIGINT PRIMARY KEY,
    owner_user_id       BIGINT       NOT NULL REFERENCES users(id),
    object_key          VARCHAR(512) NOT NULL,
    mime_type           VARCHAR(64)  NOT NULL,
    expected_size_bytes BIGINT       NOT NULL,
    kind                VARCHAR(24)  NOT NULL DEFAULT 'IMAGE', -- IMAGE, CLIP
    status              VARCHAR(24)  NOT NULL DEFAULT 'ISSUED', -- ISSUED, COMPLETED, EXPIRED
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at          TIMESTAMPTZ  NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_media_direct_uploads_owner ON media_direct_uploads (owner_user_id, status);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.commission_board.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable creator info-only commission boards and queue slots', true),
('feature.photo_claims.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable convention photographer photo claims', true),
('feature.social_bindings.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable external social account bindings', true),
('verification.auto_verify.enabled', 'false', 'BOOLEAN', 'VERIFICATION', 'Enable automated SSRF-safe external profile challenge code verification', false),
('feature.global_mute_guard.enabled', 'true', 'BOOLEAN', 'SECURITY', 'Enforce global mute check on mutating API calls', false),
('compliance.minor.enforce_interceptor', 'false', 'BOOLEAN', 'COMPLIANCE', 'Enforce minor curfew check in global request interceptor', false),
('media.direct_upload.enabled', 'true', 'BOOLEAN', 'MEDIA', 'Enable S3 presigned PUT direct uploads', true),
('media.direct_upload.presign_ttl_seconds', '300', 'INTEGER', 'MEDIA', 'TTL in seconds for presigned direct upload URLs', false),
('media.direct_upload.max_bytes', '20971520', 'INTEGER', 'MEDIA', 'Maximum byte size allowed for direct uploads', true),
('export.async.ttl_hours', '24', 'INTEGER', 'COMPLIANCE', 'Expiration hours for async personal data export archives', false),
('cluster.pubsub.enabled', 'true', 'BOOLEAN', 'OPS', 'Enable Redis Pub/Sub cross-instance SSE and sensitive word sync', false)
ON CONFLICT (config_key) DO NOTHING;
