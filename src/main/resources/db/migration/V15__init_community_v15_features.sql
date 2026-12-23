-- V15: Community Culture & Engagement Suite (12 features)
-- Fursona relationships, gift art gallery, multi-image artwork slides + alt-text,
-- fursuit makers & WIP timeline, public guestbook, curated collections, social cards,
-- content warnings + user CW preferences, polls, convention photo spots & free meetups,
-- content reactions, and SSE notification stream configs.

CREATE TABLE fursona_relationships (
    id                BIGINT PRIMARY KEY,
    source_fursona_id BIGINT      NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    target_fursona_id BIGINT      NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    relation_type     VARCHAR(40) NOT NULL, -- SIBLING, BEST_FRIEND, PARTNER, MENTOR, SAME_MAKER, LORE_ALLY
    note              VARCHAR(200) NOT NULL DEFAULT '',
    status            VARCHAR(20) NOT NULL DEFAULT 'PENDING', -- PENDING, ACCEPTED, REJECTED
    requested_by      BIGINT      NOT NULL REFERENCES users(id),
    responded_by      BIGINT      REFERENCES users(id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (source_fursona_id, target_fursona_id, relation_type)
);

CREATE INDEX idx_fursona_rel_source ON fursona_relationships (source_fursona_id, status);
CREATE INDEX idx_fursona_rel_target ON fursona_relationships (target_fursona_id, status);

CREATE TABLE fursona_gift_arts (
    id          BIGINT PRIMARY KEY,
    artwork_id  BIGINT       NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    fursona_id  BIGINT       NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    artist_id   BIGINT       NOT NULL REFERENCES users(id),
    note        VARCHAR(200) NOT NULL DEFAULT '',
    status      VARCHAR(20)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    reviewed_by BIGINT       REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ,
    UNIQUE (artwork_id, fursona_id)
);

CREATE INDEX idx_gift_art_fursona ON fursona_gift_arts (fursona_id, status);

CREATE TABLE artwork_slides (
    id         BIGINT PRIMARY KEY,
    artwork_id BIGINT       NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    media_id   BIGINT       NOT NULL REFERENCES media_assets(id),
    sort_order INT          NOT NULL DEFAULT 0,
    caption    VARCHAR(200) NOT NULL DEFAULT '',
    alt_text   VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_artwork_slides_artwork ON artwork_slides (artwork_id, sort_order);

CREATE TABLE fursuit_makers (
    id              BIGINT PRIMARY KEY,
    user_id         BIGINT       REFERENCES users(id),
    studio_name     VARCHAR(120) NOT NULL,
    style_tags      TEXT[]       NOT NULL DEFAULT '{}',
    status_light    VARCHAR(24)  NOT NULL DEFAULT 'SHOWCASE_ONLY', -- SHOWCASE_ONLY, CLOSED, OPEN_INFO
    external_url    VARCHAR(300) NOT NULL DEFAULT '',
    bio             TEXT         NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursuit_makers_studio ON fursuit_makers (studio_name);

CREATE TABLE fursuit_wip_steps (
    id         BIGINT PRIMARY KEY,
    fursuit_id BIGINT       NOT NULL REFERENCES fursuits(id) ON DELETE CASCADE,
    maker_id   BIGINT       REFERENCES fursuit_makers(id),
    stage      VARCHAR(32)  NOT NULL, -- BASE, FURRING, SHAVING, DETAILS, FINISHED
    note       TEXT         NOT NULL DEFAULT '',
    media_id   BIGINT       REFERENCES media_assets(id),
    created_by BIGINT       NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fursuit_wip_fursuit ON fursuit_wip_steps (fursuit_id, created_at);

CREATE TABLE guestbook_entries (
    id          BIGINT PRIMARY KEY,
    target_type VARCHAR(24)  NOT NULL, -- USER, FURSONA
    target_id   BIGINT       NOT NULL,
    author_id   BIGINT       NOT NULL REFERENCES users(id),
    content     VARCHAR(500) NOT NULL,
    pinned      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at  TIMESTAMPTZ
);

CREATE INDEX idx_guestbook_target ON guestbook_entries (target_type, target_id, pinned DESC, created_at DESC) WHERE deleted_at IS NULL;

CREATE TABLE curated_collections (
    id          BIGINT PRIMARY KEY,
    owner_id    BIGINT       NOT NULL REFERENCES users(id),
    title       VARCHAR(120) NOT NULL,
    description TEXT         NOT NULL DEFAULT '',
    visibility  VARCHAR(20)  NOT NULL DEFAULT 'PUBLIC', -- PUBLIC, PRIVATE
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_curated_collections_vis ON curated_collections (visibility, created_at DESC);

CREATE TABLE curated_collection_items (
    id            BIGINT PRIMARY KEY,
    collection_id BIGINT       NOT NULL REFERENCES curated_collections(id) ON DELETE CASCADE,
    artwork_id    BIGINT       NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    curator_note  VARCHAR(300) NOT NULL DEFAULT '',
    sort_order    INT          NOT NULL DEFAULT 0,
    added_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (collection_id, artwork_id)
);

CREATE INDEX idx_curated_items_col ON curated_collection_items (collection_id, sort_order);

CREATE TABLE social_cards (
    id                    BIGINT PRIMARY KEY,
    user_id               BIGINT       NOT NULL REFERENCES users(id),
    headline              VARCHAR(120) NOT NULL,
    region                VARCHAR(80)  NOT NULL DEFAULT '',
    species_tags          TEXT[]       NOT NULL DEFAULT '{}',
    interest_tags         TEXT[]       NOT NULL DEFAULT '{}',
    frequent_conventions  TEXT[]       NOT NULL DEFAULT '{}',
    external_contact_hint VARCHAR(200) NOT NULL DEFAULT '',
    mutual_only_contact   BOOLEAN      NOT NULL DEFAULT TRUE,
    expires_at            TIMESTAMPTZ  NOT NULL,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_social_cards_active ON social_cards (expires_at DESC);

CREATE TABLE artwork_content_warnings (
    id         BIGINT PRIMARY KEY,
    artwork_id BIGINT      NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    cw_tag     VARCHAR(48) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (artwork_id, cw_tag)
);

CREATE TABLE user_cw_preferences (
    id         BIGINT PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    cw_tag     VARCHAR(48) NOT NULL,
    action     VARCHAR(16) NOT NULL DEFAULT 'BLUR', -- SHOW, BLUR, HIDE
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, cw_tag)
);

CREATE TABLE community_polls (
    id         BIGINT PRIMARY KEY,
    creator_id BIGINT       NOT NULL REFERENCES users(id),
    title      VARCHAR(160) NOT NULL,
    scope_type VARCHAR(24)  NOT NULL DEFAULT 'GLOBAL', -- GLOBAL, ARTWORK, ANNOUNCEMENT
    scope_id   BIGINT,
    expires_at TIMESTAMPTZ  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE community_poll_options (
    id         BIGINT PRIMARY KEY,
    poll_id    BIGINT       NOT NULL REFERENCES community_polls(id) ON DELETE CASCADE,
    label      VARCHAR(120) NOT NULL,
    vote_count INT          NOT NULL DEFAULT 0,
    sort_order INT          NOT NULL DEFAULT 0
);

CREATE INDEX idx_poll_options_poll ON community_poll_options (poll_id, sort_order);

CREATE TABLE community_poll_votes (
    id         BIGINT PRIMARY KEY,
    poll_id    BIGINT      NOT NULL REFERENCES community_polls(id) ON DELETE CASCADE,
    option_id  BIGINT      NOT NULL REFERENCES community_poll_options(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (poll_id, user_id)
);

CREATE TABLE convention_photo_spots (
    id            BIGINT PRIMARY KEY,
    convention_id BIGINT       NOT NULL REFERENCES conventions(id) ON DELETE CASCADE,
    title         VARCHAR(120) NOT NULL,
    location_hint VARCHAR(200) NOT NULL DEFAULT '',
    lighting_note VARCHAR(200) NOT NULL DEFAULT '',
    created_by    BIGINT       NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_con_photo_spots_con ON convention_photo_spots (convention_id);

CREATE TABLE convention_meetups (
    id            BIGINT PRIMARY KEY,
    convention_id BIGINT       NOT NULL REFERENCES conventions(id) ON DELETE CASCADE,
    title         VARCHAR(160) NOT NULL,
    location      VARCHAR(160) NOT NULL,
    theme_note    VARCHAR(300) NOT NULL DEFAULT '',
    meet_at       TIMESTAMPTZ  NOT NULL,
    organizer_id  BIGINT       NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_con_meetups_con ON convention_meetups (convention_id, meet_at);

CREATE TABLE content_reactions (
    id            BIGINT PRIMARY KEY,
    target_type   VARCHAR(24) NOT NULL, -- ARTWORK, COMMENT
    target_id     BIGINT      NOT NULL,
    user_id       BIGINT      NOT NULL REFERENCES users(id),
    reaction_code VARCHAR(24) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (target_type, target_id, user_id, reaction_code)
);

CREATE INDEX idx_content_reactions_target ON content_reactions (target_type, target_id);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.fursona_relationships.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable bidirectional fursona relationship graphs', true),
('feature.gift_art.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable gift art tagging and character gallery approval', true),
('feature.guestbook.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable public guestbook/shoutbox on user and fursona pages', true),
('feature.curated_collections.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable cross-author curated collections', true),
('feature.social_cards.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable expiring social card exchange plaza', true),
('feature.polls.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable non-commercial community interest polls', true),
('feature.sse_notifications.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable SSE real-time notification stream', true),
('engagement.artwork.max_slides', '20', 'INTEGER', 'FEATURE', 'Maximum number of slides per multi-image artwork', true),
('engagement.social_card.max_ttl_days', '30', 'INTEGER', 'FEATURE', 'Maximum TTL days for a social exchange card', true),
('engagement.poll.max_options', '10', 'INTEGER', 'FEATURE', 'Maximum options allowed per community poll', true),
('engagement.reactions.allowed_codes', 'PAW,SPARKLE,CAMERA,HUG,HEART,FIRE', 'STRING', 'FEATURE', 'Comma-separated allowed community reaction codes', true),
('engagement.cw.allowed_tags', 'FLASHING_LIGHTS,SPOILER,MILD_SCARS,EYESTRAIN,UNREALITY', 'STRING', 'FEATURE', 'Comma-separated allowed content warning tags', true),
('engagement.sse.timeout_ms', '300000', 'INTEGER', 'SYSTEM', 'Timeout in milliseconds for SSE notification emitters', false)
ON CONFLICT (config_key) DO NOTHING;
