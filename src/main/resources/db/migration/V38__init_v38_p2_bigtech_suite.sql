-- V38: P2 BigTech-grade depth suite
-- 1) Tencent Cloud TMS/IMS content moderation configs
-- 2) IM client_msg_id idempotency for chat_messages & dm_messages
-- 3) Fursona OC ownership transfer provenance chain
-- 4) Artwork co-authors (multi-creator credits)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('moderation.provider', 'LOCAL_ONLY', 'STRING', 'MODERATION', 'Content moderation provider: LOCAL_ONLY | TENCENT_TMS_IMS', false, NOW()),
  ('moderation.tencent.tms_endpoint', 'https://tms.tencentcloudapi.com', 'STRING', 'MODERATION', 'Tencent Cloud Text Moderation (TMS) endpoint', false, NOW()),
  ('moderation.tencent.ims_endpoint', 'https://ims.tencentcloudapi.com', 'STRING', 'MODERATION', 'Tencent Cloud Image Moderation (IMS) endpoint', false, NOW()),
  ('moderation.tencent.region', 'ap-guangzhou', 'STRING', 'MODERATION', 'Tencent Cloud TMS/IMS region', false, NOW()),
  ('moderation.tencent.biz_type', '', 'STRING', 'MODERATION', 'Optional Tencent Cloud TMS/IMS BizType policy ID', false, NOW()),
  ('moderation.tencent.timeout_ms', '3000', 'INTEGER', 'MODERATION', 'Timeout in ms for Tencent Cloud TMS/IMS calls', false, NOW()),
  ('feature.fursona_transfer.enabled', 'true', 'BOOLEAN', 'FURSONA', 'Enable OC/fursona ownership transfer provenance chain', true, NOW()),
  ('feature.artwork_coauthors.enabled', 'true', 'BOOLEAN', 'GALLERY', 'Enable multi-creator co-author credits on artworks', true, NOW()),
  ('ops.bulk_purge.max_hours', '168', 'INTEGER', 'OPS', 'Maximum lookback window in hours for admin bulk purge', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

ALTER TABLE chat_messages
  ADD COLUMN IF NOT EXISTS client_msg_id VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_chat_messages_room_sender_client_msg
  ON chat_messages (room_id, sender_id, client_msg_id)
  WHERE client_msg_id IS NOT NULL AND client_msg_id <> '';

ALTER TABLE dm_messages
  ADD COLUMN IF NOT EXISTS client_msg_id VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dm_messages_conv_sender_client_msg
  ON dm_messages (conversation_id, sender_id, client_msg_id)
  WHERE client_msg_id IS NOT NULL AND client_msg_id <> '';

CREATE TABLE IF NOT EXISTS fursona_ownership_transfers (
    id BIGINT PRIMARY KEY,
    fursona_id BIGINT NOT NULL REFERENCES fursonas(id) ON DELETE CASCADE,
    from_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    to_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    transfer_reason VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    responded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_fursona_transfers_fursona ON fursona_ownership_transfers (fursona_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_fursona_transfers_to_user ON fursona_ownership_transfers (to_user_id, status);

CREATE TABLE IF NOT EXISTS artwork_collab_credits (
    id BIGINT PRIMARY KEY,
    artwork_id BIGINT NOT NULL REFERENCES artworks(id) ON DELETE CASCADE,
    author_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    coauthor_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_label VARCHAR(64) NOT NULL DEFAULT 'CO_AUTHOR',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    responded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (artwork_id, coauthor_user_id)
);
CREATE INDEX IF NOT EXISTS idx_artwork_collab_credits_artwork ON artwork_collab_credits (artwork_id, status);
CREATE INDEX IF NOT EXISTS idx_artwork_collab_credits_user ON artwork_collab_credits (coauthor_user_id, status);
