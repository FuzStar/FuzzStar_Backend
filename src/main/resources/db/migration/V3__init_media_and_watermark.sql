-- V3: Media Assets (Anti-Doxxing EXIF Stripped + Anti-Theft Watermark + Private RustFS S3 Bucket)

CREATE TABLE media_assets (
    id                  BIGINT PRIMARY KEY,
    owner_user_id       BIGINT       NOT NULL REFERENCES users(id),
    bucket              VARCHAR(128) NOT NULL,
    original_key        VARCHAR(512) NOT NULL,
    display_key         VARCHAR(512) NOT NULL,
    thumb_key           VARCHAR(512) NOT NULL,
    mime_type           VARCHAR(64)  NOT NULL,
    width               INT          NOT NULL,
    height              INT          NOT NULL,
    size_bytes          BIGINT       NOT NULL,
    sha256              VARCHAR(64)  NOT NULL,
    exif_stripped       BOOLEAN      NOT NULL DEFAULT TRUE,
    watermark_applied   BOOLEAN      NOT NULL DEFAULT FALSE,
    watermark_text      VARCHAR(128),
    moderation_status   VARCHAR(32)  NOT NULL DEFAULT 'APPROVED', -- PENDING, APPROVED, REJECTED
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at          TIMESTAMPTZ
);

CREATE INDEX idx_media_assets_owner ON media_assets (owner_user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_media_assets_sha256 ON media_assets (sha256);
