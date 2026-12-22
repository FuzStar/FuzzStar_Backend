-- V4: Fursona Archive (Character Hub), Revisions, Relations & Fursuits

CREATE TABLE fursonas (
    id                BIGINT PRIMARY KEY,
    owner_user_id     BIGINT       NOT NULL REFERENCES users(id),
    name              VARCHAR(80)  NOT NULL,
    species           VARCHAR(64)  NOT NULL,
    sub_species       VARCHAR(64)  NOT NULL DEFAULT '',
    gender_label      VARCHAR(32)  NOT NULL DEFAULT '',
    tagline           VARCHAR(200) NOT NULL DEFAULT '',
    lore_markdown     TEXT         NOT NULL DEFAULT '',
    color_palette     JSONB        NOT NULL DEFAULT '[]'::jsonb, -- [{name, hex, part}]
    tags              TEXT[]       NOT NULL DEFAULT '{}',
    visibility        VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',    -- PUBLIC, FOLLOWERS_ONLY, PRIVATE
    watermark_policy  VARCHAR(32)  NOT NULL DEFAULT 'DEFAULT_ON', -- FORCE_ON, DEFAULT_ON, OFF
    designer_credit   JSONB,                                      -- {userId?, displayName, role}
    current_version   INT          NOT NULL DEFAULT 1,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at        TIMESTAMPTZ
);

CREATE INDEX idx_fursonas_owner ON fursonas (owner_user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_fursonas_species ON fursonas (LOWER(species)) WHERE deleted_at IS NULL;
CREATE INDEX idx_fursonas_tags_gin ON fursonas USING GIN (tags) WHERE deleted_at IS NULL;

CREATE TABLE fursona_revisions (
    id              BIGINT PRIMARY KEY,
    fursona_id      BIGINT      NOT NULL REFERENCES fursonas(id),
    version_number  INT         NOT NULL,
    snapshot        JSONB       NOT NULL,
    change_summary  VARCHAR(300) NOT NULL DEFAULT '',
    created_by      BIGINT      NOT NULL REFERENCES users(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (fursona_id, version_number)
);

CREATE TABLE fursona_images (
    id          BIGINT PRIMARY KEY,
    fursona_id  BIGINT      NOT NULL REFERENCES fursonas(id),
    media_id    BIGINT      NOT NULL REFERENCES media_assets(id),
    image_role  VARCHAR(32) NOT NULL DEFAULT 'REFERENCE_SHEET', -- REFERENCE_SHEET, ALT_VIEW, DETAIL, OUTFIT
    caption     VARCHAR(300) NOT NULL DEFAULT '',
    sort_order  INT         NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursona_images_fursona ON fursona_images (fursona_id, sort_order);

CREATE TABLE fursona_relations (
    id                  BIGINT PRIMARY KEY,
    source_fursona_id   BIGINT      NOT NULL REFERENCES fursonas(id),
    target_fursona_id   BIGINT      NOT NULL REFERENCES fursonas(id),
    relation_type       VARCHAR(40) NOT NULL, -- PARTNER, BEST_FRIEND, SIBLING, RIVAL, SAME_WORLD
    description         VARCHAR(300) NOT NULL DEFAULT '',
    status              VARCHAR(32) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    created_by          BIGINT      NOT NULL REFERENCES users(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_fursona_rel_self CHECK (source_fursona_id <> target_fursona_id),
    UNIQUE (source_fursona_id, target_fursona_id)
);

CREATE TABLE fursuits (
    id              BIGINT PRIMARY KEY,
    owner_user_id   BIGINT       NOT NULL REFERENCES users(id),
    fursona_id      BIGINT       REFERENCES fursonas(id),
    name            VARCHAR(80)  NOT NULL,
    suit_type       VARCHAR(32)  NOT NULL DEFAULT 'PARTIAL', -- HEAD_ONLY, PARTIAL, FULLSUIT, KIGURUMI
    maker_credit    JSONB,                                    -- {userId?, displayName} (no pricing/trade)
    debut_date      DATE,
    care_notes      TEXT         NOT NULL DEFAULT '',
    visibility      VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at      TIMESTAMPTZ
);

CREATE INDEX idx_fursuits_owner ON fursuits (owner_user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_fursuits_fursona ON fursuits (fursona_id) WHERE deleted_at IS NULL;
