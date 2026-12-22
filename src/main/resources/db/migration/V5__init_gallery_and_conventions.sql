-- V5: Pure-Info Convention Wiki Pages (NO Ticketing) & Artwork/Photo Gallery with @Fursona Claim Loop

CREATE TABLE conventions (
    id                  BIGINT PRIMARY KEY,
    slug                VARCHAR(100) NOT NULL UNIQUE,
    name                VARCHAR(160) NOT NULL,
    city                VARCHAR(80)  NOT NULL,
    venue_name          VARCHAR(200) NOT NULL DEFAULT '',
    start_date          DATE         NOT NULL,
    end_date            DATE         NOT NULL,
    summary             VARCHAR(500) NOT NULL DEFAULT '',
    detail_markdown     TEXT         NOT NULL DEFAULT '', -- Detailed pure info: schedule, transit, heatstroke/safety tips
    cover_media_id      BIGINT       REFERENCES media_assets(id),
    official_info_url   VARCHAR(512) NOT NULL DEFAULT '',
    status              VARCHAR(32)  NOT NULL DEFAULT 'PUBLISHED', -- DRAFT, PUBLISHED, ARCHIVED
    created_by          BIGINT       REFERENCES users(id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_conventions_date ON conventions (start_date DESC);
CREATE INDEX idx_conventions_city ON conventions (city);

CREATE TABLE convention_checkins (
    id              BIGINT PRIMARY KEY,
    convention_id   BIGINT      NOT NULL REFERENCES conventions(id),
    user_id         BIGINT      NOT NULL REFERENCES users(id),
    fursona_id      BIGINT      REFERENCES fursonas(id),
    checkin_type    VARCHAR(32) NOT NULL DEFAULT 'ATTENDED', -- INTERESTED, ATTENDED, FURSUITING
    note            VARCHAR(300) NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (convention_id, user_id)
);

CREATE TABLE artworks (
    id                          BIGINT PRIMARY KEY,
    author_user_id              BIGINT       NOT NULL REFERENCES users(id),
    kind                        VARCHAR(32)  NOT NULL DEFAULT 'ARTWORK', -- ARTWORK, FURSUIT_PHOTO, CON_PHOTO, REFERENCE_UPDATE
    title                       VARCHAR(160) NOT NULL,
    description                 TEXT         NOT NULL DEFAULT '',
    creator_credits             JSONB        NOT NULL DEFAULT '[]'::jsonb, -- [{role, userId?, displayName}]
    is_human_created_declared   BOOLEAN      NOT NULL,                     -- Strictly no AI
    convention_id               BIGINT       REFERENCES conventions(id),
    tags                        TEXT[]       NOT NULL DEFAULT '{}',
    visibility                  VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',    -- PUBLIC, FOLLOWERS_ONLY, PRIVATE
    moderation_status           VARCHAR(32)  NOT NULL DEFAULT 'APPROVED',  -- PENDING, APPROVED, REJECTED
    like_count                  INT          NOT NULL DEFAULT 0,
    bookmark_count              INT          NOT NULL DEFAULT 0,
    comment_count               INT          NOT NULL DEFAULT 0,
    published_at                TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_at                  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at                  TIMESTAMPTZ
);

CREATE INDEX idx_artworks_feed ON artworks (published_at DESC, id DESC)
    WHERE deleted_at IS NULL AND moderation_status = 'APPROVED';
CREATE INDEX idx_artworks_author ON artworks (author_user_id, published_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_artworks_convention ON artworks (convention_id, published_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_artworks_tags_gin ON artworks USING GIN (tags) WHERE deleted_at IS NULL;

CREATE TABLE artwork_media (
    id          BIGINT PRIMARY KEY,
    artwork_id  BIGINT      NOT NULL REFERENCES artworks(id),
    media_id    BIGINT      NOT NULL REFERENCES media_assets(id),
    sort_order  INT         NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (artwork_id, media_id)
);

CREATE TABLE artwork_fursona_tags (
    id                  BIGINT PRIMARY KEY,
    artwork_id          BIGINT      NOT NULL REFERENCES artworks(id),
    fursona_id          BIGINT      NOT NULL REFERENCES fursonas(id),
    fursuit_id          BIGINT      REFERENCES fursuits(id),
    tagged_by_user_id   BIGINT      NOT NULL REFERENCES users(id),
    claim_status        VARCHAR(32) NOT NULL DEFAULT 'PENDING', -- APPROVED, PENDING, REJECTED
    reviewed_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (artwork_id, fursona_id)
);

CREATE INDEX idx_artwork_fursona_gallery ON artwork_fursona_tags (fursona_id, claim_status);
