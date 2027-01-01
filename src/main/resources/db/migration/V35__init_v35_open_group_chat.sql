-- V35: Open Group Chat Engine (SSE + WebSocket dual transport, roles, slow mode, minor isolation)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.group_chat.enabled', 'true', 'BOOLEAN', 'CHAT', 'Enable open group chat rooms and channels', true, NOW()),
  ('chat.transport.mode', 'BOTH', 'STRING', 'CHAT', 'Real-time transport mode: BOTH | SSE | WS', true, NOW()),
  ('chat.ws.heartbeat_seconds', '25', 'INTEGER', 'CHAT', 'WebSocket heartbeat interval in seconds', false, NOW()),
  ('chat.ws.max_sessions_per_user', '5', 'INTEGER', 'CHAT', 'Maximum concurrent WebSocket chat sessions per user', false, NOW()),
  ('chat.minor_isolation_mode', 'STRICT_BLOCK', 'STRING', 'CHAT', 'Minor isolation policy: STRICT_BLOCK | SEPARATED_ROOMS | ALLOW_WITH_GUARD', false, NOW()),
  ('chat.room.default_max_members', '200', 'INTEGER', 'CHAT', 'Default max members per group chat room', false, NOW()),
  ('chat.room.default_slow_mode_seconds', '3', 'INTEGER', 'CHAT', 'Default slow-mode cooldown between messages in seconds', false, NOW()),
  ('chat.message.max_length', '1000', 'INTEGER', 'CHAT', 'Maximum character length of a chat message', true, NOW()),
  ('chat.message.recall_window_seconds', '180', 'INTEGER', 'CHAT', 'Window in seconds allowed to recall a chat message', false, NOW()),
  ('chat.room.require_kyc_for_create', 'false', 'BOOLEAN', 'CHAT', 'Require eKYC verification to create a new group chat room', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS chat_rooms (
    id BIGINT PRIMARY KEY,
    room_key VARCHAR(80) NOT NULL UNIQUE,
    room_type VARCHAR(32) NOT NULL DEFAULT 'PUBLIC_TOPIC',
    title VARCHAR(120) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    owner_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    min_age_policy VARCHAR(32) NOT NULL DEFAULT 'STRICT_SEPARATED',
    slow_mode_seconds INTEGER NOT NULL DEFAULT 3,
    max_members INTEGER NOT NULL DEFAULT 200,
    allow_images BOOLEAN NOT NULL DEFAULT TRUE,
    allow_links BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_chat_rooms_status ON chat_rooms (status, room_type);

CREATE TABLE IF NOT EXISTS chat_room_members (
    id BIGINT PRIMARY KEY,
    room_id BIGINT NOT NULL REFERENCES chat_rooms(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role VARCHAR(24) NOT NULL DEFAULT 'MEMBER',
    muted_until TIMESTAMPTZ,
    last_read_msg_id BIGINT,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (room_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_chat_room_members_user ON chat_room_members (user_id);

CREATE TABLE IF NOT EXISTS chat_messages (
    id BIGINT PRIMARY KEY,
    room_id BIGINT NOT NULL REFERENCES chat_rooms(id) ON DELETE CASCADE,
    sender_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reply_to_msg_id BIGINT,
    msg_type VARCHAR(24) NOT NULL DEFAULT 'TEXT',
    content TEXT NOT NULL,
    attachments_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    recalled_at TIMESTAMPTZ,
    risk_score INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL DEFAULT 'VISIBLE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_chat_messages_room ON chat_messages (room_id, id DESC);
