-- V39: Deep Business Logic Suite (Pillars 1-6)
-- 1) Content Warnings (CW) & Series/Collections
-- 2) Relationship Tiers (Special Care / Close Friend)
-- 3) Fursona Transfer Cooldown/Rules, Relations Graph & Photo Tag Disputes
-- 4) Dynamic User Reputation Ladder & Reporter Credibility (Anti-Abuse)
-- 5) Notification Channel Preferences & Quiet Hours (DND)
-- 6) Moderation Ticket Internal Notes & Standardized Action Templates

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.cw_mask.enabled', 'true', 'BOOLEAN', 'CONTENT', 'Enable Content Warning (CW) collapsible masks on artworks/posts', true, NOW()),
  ('feature.content_series.enabled', 'true', 'BOOLEAN', 'CONTENT', 'Enable ordered content series/collections', true, NOW()),
  ('fursona.transfer.cooldown_hours', '72', 'INTEGER', 'FURSONA', 'Mandatory cooldown period in hours before completing/re-transferring a fursona', false, NOW()),
  ('reputation.probation_threshold', '40', 'INTEGER', 'RISK', 'Scores below this enter PROBATION (pre-publish review)', false, NOW()),
  ('reputation.trusted_threshold', '80', 'INTEGER', 'RISK', 'Scores at or above this enter TRUSTED tier', false, NOW()),
  ('moderation.reporter.max_false_reports_before_mute', '5', 'INTEGER', 'MODERATION', 'False reports threshold before suspending user report privilege', false, NOW()),
  ('moderation.reporter.mute_days', '7', 'INTEGER', 'MODERATION', 'Days a user report privilege is suspended on abuse', false, NOW()),
  ('notification.dnd.default_start_hour', '23', 'INTEGER', 'NOTIFICATION', 'Default DND quiet hours start (0-23)', true, NOW()),
  ('notification.dnd.default_end_hour', '7', 'INTEGER', 'NOTIFICATION', 'Default DND quiet hours end (0-23)', true, NOW())
ON CONFLICT (config_key) DO NOTHING;

-- 1. Content Warnings & Series
CREATE TABLE IF NOT EXISTS content_warnings (
    id BIGINT PRIMARY KEY,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    cw_tags TEXT[] NOT NULL DEFAULT '{}',
    summary_note VARCHAR(300) NOT NULL DEFAULT '',
    created_by BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (target_type, target_id)
);

CREATE TABLE IF NOT EXISTS content_series (
    id BIGINT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(160) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    visibility VARCHAR(24) NOT NULL DEFAULT 'PUBLIC',
    status VARCHAR(24) NOT NULL DEFAULT 'ONGOING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_content_series_owner ON content_series (owner_user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS content_series_items (
    id BIGINT PRIMARY KEY,
    series_id BIGINT NOT NULL REFERENCES content_series(id) ON DELETE CASCADE,
    item_type VARCHAR(24) NOT NULL DEFAULT 'ARTWORK',
    item_id BIGINT NOT NULL,
    chapter_label VARCHAR(80) NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (series_id, item_type, item_id)
);
CREATE INDEX IF NOT EXISTS idx_content_series_items_series ON content_series_items (series_id, sort_order ASC);

-- 2. Relationship Tiers
CREATE TABLE IF NOT EXISTS user_relationship_tiers (
    id BIGINT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    tier VARCHAR(24) NOT NULL DEFAULT 'FOLLOW',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (owner_user_id, target_user_id)
);
CREATE INDEX IF NOT EXISTS idx_user_rel_tiers_owner ON user_relationship_tiers (owner_user_id, tier);

-- 3. Fursona Rules/Cooldown, Relations & Photo Tag Disputes
ALTER TABLE fursonas
  ADD COLUMN IF NOT EXISTS allow_retransfer BOOLEAN NOT NULL DEFAULT TRUE,
  ADD COLUMN IF NOT EXISTS non_commercial_only BOOLEAN NOT NULL DEFAULT TRUE,
  ADD COLUMN IF NOT EXISTS derivative_policy VARCHAR(48) NOT NULL DEFAULT 'ALLOW_WITH_CREDIT';

ALTER TABLE fursona_ownership_transfers
  ADD COLUMN IF NOT EXISTS cooldown_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS frozen BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS frozen_reason VARCHAR(500) NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS fursona_graph_relations (
    id BIGINT PRIMARY KEY,
    fursona_id BIGINT NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    related_fursona_id BIGINT NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    relation_type VARCHAR(32) NOT NULL,
    note VARCHAR(300) NOT NULL DEFAULT '',
    created_by BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (fursona_id, related_fursona_id, relation_type)
);
CREATE INDEX IF NOT EXISTS idx_fursona_graph_relations_src ON fursona_graph_relations (fursona_id);

CREATE TABLE IF NOT EXISTS photo_tag_disputes (
    id BIGINT PRIMARY KEY,
    artwork_id BIGINT NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    fursona_id BIGINT,
    reporter_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    dispute_type VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    handled_by BIGINT,
    resolution_note VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_photo_tag_disputes_status ON photo_tag_disputes (status, created_at DESC);

-- 4. Dynamic Reputation Ladder & Reporter Credibility
CREATE TABLE IF NOT EXISTS user_reputation_scores (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    score INTEGER NOT NULL DEFAULT 50,
    tier VARCHAR(24) NOT NULL DEFAULT 'STANDARD',
    last_reason VARCHAR(200) NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS reporter_credibility (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    valid_reports INTEGER NOT NULL DEFAULT 0,
    false_reports INTEGER NOT NULL DEFAULT 0,
    weight DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    muted_until TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Notification Channel Preferences & DND
CREATE TABLE IF NOT EXISTS notification_preferences (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    interaction_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    moderation_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    dm_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    system_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    campaign_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    dnd_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    dnd_start_hour INTEGER NOT NULL DEFAULT 23,
    dnd_end_hour INTEGER NOT NULL DEFAULT 7,
    digest_mode VARCHAR(16) NOT NULL DEFAULT 'INSTANT',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 6. Moderation Ticket Collaboration & Action Templates
CREATE TABLE IF NOT EXISTS moderation_ticket_notes (
    id BIGINT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    note TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_mod_ticket_notes_task ON moderation_ticket_notes (task_id, created_at ASC);

CREATE TABLE IF NOT EXISTS moderation_action_templates (
    id BIGINT PRIMARY KEY,
    template_code VARCHAR(64) NOT NULL UNIQUE,
    title VARCHAR(120) NOT NULL,
    decision VARCHAR(24) NOT NULL,
    user_message TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO moderation_action_templates (id, template_code, title, decision, user_message, enabled) VALUES
  (1, 'SFW_ONLY_REMINDER', '非全年龄内容提醒', 'REJECT', '本社区仅支持纯 SFW（全年龄）内容，该条目暂不予展示，如有疑问可提交申诉。', TRUE),
  (2, 'HUMAN_CREATED_PROOF', '原创人工声明补充', 'REVIEW', '请补充创作过程图层/草图证明人工原创属性后重新提交审核。', TRUE),
  (3, 'PRIVACY_BLUR_APPROVED', '肖像隐私处理通过', 'APPROVE', '已根据当事毛友/监护人隐私诉求完成处理。', TRUE)
ON CONFLICT (template_code) DO NOTHING;
