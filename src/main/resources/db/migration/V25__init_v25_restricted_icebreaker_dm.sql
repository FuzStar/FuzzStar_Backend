-- V25: Restricted Icebreaker 1v1 DMs (public interactions remain default)

CREATE TABLE IF NOT EXISTS dm_conversations (
    id                BIGINT PRIMARY KEY,
    user_a_id         BIGINT      NOT NULL REFERENCES users(id),
    user_b_id         BIGINT      NOT NULL REFERENCES users(id),
    state             VARCHAR(16) NOT NULL DEFAULT 'PENDING', -- PENDING, UNLOCKED
    intro_sender_id   BIGINT      NOT NULL REFERENCES users(id),
    intro_message_id  BIGINT,
    unlocked_reason   VARCHAR(16),                            -- REPLY, FOLLOW_BACK
    unlocked_at       TIMESTAMPTZ,
    last_message_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version           INT         NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_dm_pair UNIQUE (user_a_id, user_b_id),
    CONSTRAINT chk_dm_pair_order CHECK (user_a_id < user_b_id),
    CONSTRAINT chk_dm_state CHECK (state IN ('PENDING', 'UNLOCKED'))
);
CREATE INDEX IF NOT EXISTS idx_dm_conversations_a_last ON dm_conversations (user_a_id, last_message_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_dm_conversations_b_last ON dm_conversations (user_b_id, last_message_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_dm_conversations_intro_sender_created ON dm_conversations (intro_sender_id, created_at);

CREATE TABLE IF NOT EXISTS dm_messages (
    id              BIGINT PRIMARY KEY,
    conversation_id BIGINT      NOT NULL REFERENCES dm_conversations(id) ON DELETE CASCADE,
    sender_id       BIGINT      NOT NULL REFERENCES users(id),
    kind            VARCHAR(16) NOT NULL DEFAULT 'TEXT', -- INTRO, TEXT
    body_encrypted  TEXT        NOT NULL,
    status          VARCHAR(24) NOT NULL DEFAULT 'NORMAL', -- NORMAL, RECALLED, DELETED_BY_SENDER, DELETED_BY_RECEIVER
    read_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_dm_message_kind CHECK (kind IN ('INTRO', 'TEXT'))
);
CREATE INDEX IF NOT EXISTS idx_dm_messages_conv_id ON dm_messages (conversation_id, id DESC);

CREATE TABLE IF NOT EXISTS dm_conversation_hides (
    user_id              BIGINT      NOT NULL REFERENCES users(id),
    conversation_id      BIGINT      NOT NULL REFERENCES dm_conversations(id) ON DELETE CASCADE,
    hidden_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_read_message_id BIGINT,
    PRIMARY KEY (user_id, conversation_id)
);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.dm.enabled', 'false', 'BOOLEAN', 'FEATURE', 'Global switch for restricted icebreaker 1v1 DMs (off by default)', true),
('dm.lead.daily_limit_per_user', '20', 'INTEGER', 'DM', 'Maximum distinct strangers a user may send an icebreaker to per day', false),
('dm.lead.max_length', '200', 'INTEGER', 'DM', 'Maximum characters in a plain-text icebreaker', true),
('dm.message.max_length', '2000', 'INTEGER', 'DM', 'Maximum characters in an unlocked DM message', true),
('dm.minor.allow_adult_minor', 'false', 'BOOLEAN', 'DM', 'Allow DM conversation between an adult and a minor (hard-blocked by default)', false),
('dm.minor.allow_minor_minor', 'false', 'BOOLEAN', 'DM', 'Allow DM conversation between two minors (disabled by default)', false),
('dm.minor.unlock_on_follow_back', 'false', 'BOOLEAN', 'DM', 'Allow follow-back to unlock a DM when a minor participates', false),
('dm.notification.fold_pending_lead', 'true', 'BOOLEAN', 'DM', 'Fold PENDING icebreaker leads into a separate strangers bucket without realtime push', false),
('dm.recall.window_seconds', '120', 'INTEGER', 'DM', 'Seconds after sending within which a message may be recalled', false),
('dm.retention_days', '365', 'INTEGER', 'DM', 'Retention days for DM messages before cleanup job purge', false),
('dm.intro.forbid_urls', 'true', 'BOOLEAN', 'DM', 'Reject URLs/links in plain-text icebreakers', false),
('ratelimit.dm_per_minute', '10', 'INTEGER', 'RATE_LIMIT', 'Per-user per-minute rate limit for DM write endpoints', false)
ON CONFLICT (config_key) DO NOTHING;
