-- V32: Forum enhancements (drafts/revisions/subscriptions), Memorial Phase 2 (legacy contacts/tributes/featured), Search synonyms

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('forum.draft.autosave_max_per_user', '20', 'INTEGER', 'FORUM', 'Maximum autosaved forum drafts per user', false, NOW()),
  ('forum.edit_lock.ttl_seconds', '300', 'INTEGER', 'FORUM', 'TTL in seconds for forum post edit conflict lock', false, NOW()),
  ('forum.revision.max_kept', '30', 'INTEGER', 'FORUM', 'Maximum revisions kept per forum post', false, NOW()),
  ('forum.poll.min_account_age_hours', '24', 'INTEGER', 'FORUM', 'Minimum account age in hours required to vote in forum polls', false, NOW()),
  ('memorial.legacy_contact.enabled', 'true', 'BOOLEAN', 'MEMORIAL', 'Enable legacy contact designation for memorial accounts', true, NOW()),
  ('memorial.tributes.enabled', 'true', 'BOOLEAN', 'MEMORIAL', 'Enable flower/message tributes on memorialized profiles', true, NOW()),
  ('memorial.tributes.require_moderation', 'true', 'BOOLEAN', 'MEMORIAL', 'Require moderation before memorial tributes become visible', false, NOW()),
  ('memorial.tributes.daily_limit_per_user', '5', 'INTEGER', 'MEMORIAL', 'Maximum memorial tributes per user per day', false, NOW()),
  ('search.provider', 'PG_FTS_TRGM', 'STRING', 'SEARCH', 'Search backend provider: DB_LIKE | PG_FTS_TRGM | EXTERNAL_HTTP', false, NOW()),
  ('search.synonyms.enabled', 'true', 'BOOLEAN', 'SEARCH', 'Enable search synonym expansion for fandom terminology', true, NOW()),
  ('search.trgm.similarity_threshold', '0.25', 'STRING', 'SEARCH', 'PostgreSQL pg_trgm similarity threshold', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS forum_post_drafts (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    thread_id BIGINT,
    board_id BIGINT,
    title VARCHAR(200) NOT NULL DEFAULT '',
    content_html TEXT NOT NULL DEFAULT '',
    content_text TEXT NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_forum_post_drafts_user ON forum_post_drafts (user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS forum_post_edit_revisions (
    id BIGINT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    editor_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    version_no INTEGER NOT NULL,
    title VARCHAR(200) NOT NULL DEFAULT '',
    content_html TEXT NOT NULL DEFAULT '',
    diff_summary VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_forum_post_edit_revisions_post ON forum_post_edit_revisions (post_id, version_no DESC);

CREATE TABLE IF NOT EXISTS forum_thread_subscriptions (
    id BIGINT PRIMARY KEY,
    thread_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    notify_mode VARCHAR(24) NOT NULL DEFAULT 'ALL',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (thread_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_forum_thread_subs_user ON forum_thread_subscriptions (user_id);

CREATE TABLE IF NOT EXISTS user_legacy_contacts (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    contact_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    note VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, contact_user_id)
);
CREATE INDEX IF NOT EXISTS idx_legacy_contacts_user ON user_legacy_contacts (user_id);
CREATE INDEX IF NOT EXISTS idx_legacy_contacts_contact ON user_legacy_contacts (contact_user_id);

CREATE TABLE IF NOT EXISTS memorial_tributes (
    id BIGINT PRIMARY KEY,
    memorial_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    author_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    tribute_type VARCHAR(24) NOT NULL DEFAULT 'FLOWER',
    content VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_memorial_tributes_target ON memorial_tributes (memorial_user_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS memorial_featured_items (
    id BIGINT PRIMARY KEY,
    memorial_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    item_type VARCHAR(24) NOT NULL,
    item_id BIGINT NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (memorial_user_id, item_type, item_id)
);
CREATE INDEX IF NOT EXISTS idx_memorial_featured_target ON memorial_featured_items (memorial_user_id, sort_order ASC);

CREATE TABLE IF NOT EXISTS search_synonyms (
    id BIGINT PRIMARY KEY,
    canonical_term VARCHAR(100) NOT NULL UNIQUE,
    aliases TEXT[] NOT NULL DEFAULT '{}',
    category VARCHAR(64) NOT NULL DEFAULT 'GENERAL',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO search_synonyms (id, canonical_term, aliases, category, enabled) VALUES
  (1, '设子', ARRAY['OC','兽设','设定','角色设定','fursona'], 'FURSONA', TRUE),
  (2, '兽装', ARRAY['毛装','全装','半装','fursuit','毛毛'], 'FURSUIT', TRUE),
  (3, '返图', ARRAY['场照','正片','聚会返图','展子返图'], 'GALLERY', TRUE),
  (4, '兽展', ARRAY['兽聚','展子','同好聚会','con','convention'], 'CONVENTION', TRUE)
ON CONFLICT (canonical_term) DO NOTHING;
