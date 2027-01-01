-- V34: Creator / Fursuit Maker Schedule & Queue Board (pure showcase, zero payments/escrow)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.creator_schedule.enabled', 'true', 'BOOLEAN', 'CREATOR', 'Enable creator/maker commission status lights and queue board (display-only, no payments)', true, NOW()),
  ('creator_schedule.max_queue_slots', '50', 'INTEGER', 'CREATOR', 'Maximum queue slots per creator schedule board', false, NOW()),
  ('creator_schedule.allowed_external_domains', '["mihuashi.com","bilibili.com","x.com","twitter.com","weibo.com","pixiv.net","booth.pm"]', 'JSON', 'CREATOR', 'Allowed external platform domains for creator schedule outbound links', true, NOW()),
  ('creator_schedule.require_creator_verified', 'false', 'BOOLEAN', 'CREATOR', 'Require creator verification before publishing a schedule board', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS creator_commission_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    role_type VARCHAR(32) NOT NULL DEFAULT 'ARTIST',
    status_light VARCHAR(24) NOT NULL DEFAULT 'CLOSED',
    price_min_hint INTEGER,
    price_max_hint INTEGER,
    currency_hint VARCHAR(12) NOT NULL DEFAULT 'CNY',
    lead_time_weeks INTEGER,
    terms_url VARCHAR(500) NOT NULL DEFAULT '',
    external_links_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    note VARCHAR(500) NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS creator_schedule_slots (
    id BIGINT PRIMARY KEY,
    creator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    slot_label VARCHAR(120) NOT NULL,
    stage VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    progress_percent INTEGER NOT NULL DEFAULT 0,
    estimated_month VARCHAR(16) NOT NULL DEFAULT '',
    is_public BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_creator_schedule_slots_creator ON creator_schedule_slots (creator_id, sort_order ASC);

CREATE TABLE IF NOT EXISTS creator_status_subscriptions (
    id BIGINT PRIMARY KEY,
    creator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    subscriber_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (creator_id, subscriber_id)
);
CREATE INDEX IF NOT EXISTS idx_creator_status_subs_creator ON creator_status_subscriptions (creator_id);
