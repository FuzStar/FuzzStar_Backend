-- V16: Advanced Furry Culture, Provenance, i18n & Dev Readiness Suite
-- Fursona color palettes, community clubs, free art exchange events,
-- fursuit care/maintenance logs, convention packing checklists,
-- artwork WIP provenance hash chain, and crowdsourced i18n translations.

CREATE TABLE fursona_color_palettes (
    id              BIGINT PRIMARY KEY,
    fursona_id      BIGINT       NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    name            VARCHAR(100) NOT NULL,
    hex_colors      TEXT[]       NOT NULL DEFAULT '{}',
    source_media_id BIGINT       REFERENCES media_assets(id),
    created_by      BIGINT       NOT NULL REFERENCES users(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursona_palettes_fursona ON fursona_color_palettes (fursona_id);

CREATE TABLE community_clubs (
    id           BIGINT PRIMARY KEY,
    slug         VARCHAR(64)  NOT NULL UNIQUE,
    name         VARCHAR(120) NOT NULL,
    description  TEXT         NOT NULL DEFAULT '',
    category     VARCHAR(40)  NOT NULL DEFAULT 'SPECIES', -- SPECIES, CITY, CONVENTION, CRAFT, PHOTO
    owner_id     BIGINT       NOT NULL REFERENCES users(id),
    member_count INT          NOT NULL DEFAULT 1,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE club_members (
    id        BIGINT PRIMARY KEY,
    club_id   BIGINT      NOT NULL REFERENCES community_clubs(id) ON DELETE CASCADE,
    user_id   BIGINT      NOT NULL REFERENCES users(id),
    role      VARCHAR(24) NOT NULL DEFAULT 'MEMBER', -- OWNER, MOD, MEMBER
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (club_id, user_id)
);

CREATE TABLE art_exchange_events (
    id         BIGINT PRIMARY KEY,
    title      VARCHAR(160) NOT NULL,
    theme      TEXT         NOT NULL DEFAULT '',
    status     VARCHAR(24)  NOT NULL DEFAULT 'OPEN', -- OPEN, ACTIVE, CLOSED
    starts_at  TIMESTAMPTZ  NOT NULL,
    ends_at    TIMESTAMPTZ  NOT NULL,
    created_by BIGINT       NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE art_exchange_entries (
    id                BIGINT PRIMARY KEY,
    event_id          BIGINT      NOT NULL REFERENCES art_exchange_events(id) ON DELETE CASCADE,
    artist_id         BIGINT      NOT NULL REFERENCES users(id),
    target_user_id    BIGINT      NOT NULL REFERENCES users(id),
    target_fursona_id BIGINT      REFERENCES fursonas(id),
    artwork_id        BIGINT      REFERENCES artworks(id),
    status            VARCHAR(24) NOT NULL DEFAULT 'ASSIGNED', -- ASSIGNED, COMPLETED, CANCELLED
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at      TIMESTAMPTZ
);

CREATE INDEX idx_art_exchange_entries_event ON art_exchange_entries (event_id, status);

CREATE TABLE fursuit_care_logs (
    id           BIGINT PRIMARY KEY,
    fursuit_id   BIGINT       NOT NULL REFERENCES fursuits(id) ON DELETE CASCADE,
    care_type    VARCHAR(32)  NOT NULL, -- WASH, BRUSH, FAN_CHECK, REPAIR, STORAGE
    notes        TEXT         NOT NULL DEFAULT '',
    storage_spec VARCHAR(200) NOT NULL DEFAULT '',
    performed_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    next_due_at  TIMESTAMPTZ,
    created_by   BIGINT       NOT NULL REFERENCES users(id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursuit_care_logs_fursuit ON fursuit_care_logs (fursuit_id, next_due_at);

CREATE TABLE convention_checklists (
    id            BIGINT PRIMARY KEY,
    convention_id BIGINT       REFERENCES conventions(id) ON DELETE SET NULL,
    user_id       BIGINT       NOT NULL REFERENCES users(id),
    title         VARCHAR(140) NOT NULL,
    is_template   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE convention_checklist_items (
    id           BIGINT PRIMARY KEY,
    checklist_id BIGINT       NOT NULL REFERENCES convention_checklists(id) ON DELETE CASCADE,
    label        VARCHAR(160) NOT NULL,
    category     VARCHAR(40)  NOT NULL DEFAULT 'GENERAL', -- GENERAL, FURSUIT, PHOTO, DOCS
    checked      BOOLEAN      NOT NULL DEFAULT FALSE,
    sort_order   INT          NOT NULL DEFAULT 0
);

CREATE INDEX idx_con_checklist_items_list ON convention_checklist_items (checklist_id, sort_order);

CREATE TABLE artwork_provenance_records (
    id            BIGINT PRIMARY KEY,
    artwork_id    BIGINT       NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    version_no    INT          NOT NULL,
    file_sha256   VARCHAR(64)  NOT NULL,
    wip_media_ids BIGINT[]     NOT NULL DEFAULT '{}',
    note          VARCHAR(300) NOT NULL DEFAULT '',
    prev_hash     VARCHAR(64)  NOT NULL DEFAULT '',
    entry_hash    VARCHAR(64)  NOT NULL,
    created_by    BIGINT       NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (artwork_id, version_no)
);

CREATE INDEX idx_artwork_provenance_artwork ON artwork_provenance_records (artwork_id, version_no);

CREATE TABLE content_translations (
    id             BIGINT PRIMARY KEY,
    target_type    VARCHAR(32)  NOT NULL, -- ARTWORK, FURSONA, CONVENTION, ANNOUNCEMENT
    target_id      BIGINT       NOT NULL,
    locale         VARCHAR(16)  NOT NULL,
    title          VARCHAR(200) NOT NULL DEFAULT '',
    description    TEXT         NOT NULL DEFAULT '',
    contributor_id BIGINT       NOT NULL REFERENCES users(id),
    approved       BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (target_type, target_id, locale)
);

CREATE INDEX idx_content_translations_target ON content_translations (target_type, target_id);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.clubs.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable community interest clubs and local groups', true),
('feature.art_exchange.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable non-commercial art exchange / art fight events', true),
('feature.provenance.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable artwork WIP provenance hash-chain records', true),
('feature.i18n_translations.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable crowdsourced multilingual content translations', true),
('i18n.supported_locales', 'zh-CN,en-US,ja-JP,ko-KR', 'STRING', 'SYSTEM', 'Comma-separated supported UI/content locales', true),
('palette.max_colors', '8', 'INTEGER', 'FEATURE', 'Maximum number of hex colors allowed per fursona palette', true)
ON CONFLICT (config_key) DO NOTHING;
