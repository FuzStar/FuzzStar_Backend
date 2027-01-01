-- V33: DM SSE & internal icebreaker cards, device security metadata, MQ retry/DLQ configs

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('dm.sse.enabled', 'true', 'BOOLEAN', 'DM', 'Enable SSE real-time push stream for direct messages', true, NOW()),
  ('dm.recall.window_seconds', '120', 'INTEGER', 'DM', 'Window in seconds allowed to recall a sent DM message', false, NOW()),
  ('dm.read_receipt.enabled', 'true', 'BOOLEAN', 'DM', 'Enable DM read receipts', true, NOW()),
  ('dm.icebreaker.allow_internal_card', 'true', 'BOOLEAN', 'DM', 'Allow whitelisted internal structured cards in DM icebreakers (still forbids external URLs and arbitrary images)', true, NOW()),
  ('dm.icebreaker.allowed_card_types', '["ARTWORK_CLAIM","MEETUP_INVITE","FURSONA_REF"]', 'JSON', 'DM', 'Whitelisted internal card types allowed in DM icebreakers', true, NOW()),
  ('security.device.alert_new_login_email', 'true', 'BOOLEAN', 'SECURITY', 'Send email alert when logging in from a new device or region', false, NOW()),
  ('security.device.trusted_days', '30', 'INTEGER', 'SECURITY', 'Days a user-marked trusted device stays trusted', false, NOW()),
  ('mq.retry.max_attempts', '5', 'INTEGER', 'MQ', 'Maximum retry attempts before moving outbox message to DLQ', false, NOW()),
  ('mq.retry.backoff_seconds', '30', 'INTEGER', 'MQ', 'Base retry backoff seconds for failed outbox messages', false, NOW()),
  ('mq.dlq.alert_threshold', '50', 'INTEGER', 'MQ', 'DLQ backlog threshold triggering operational alert metric', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

ALTER TABLE dm_messages
  ADD COLUMN IF NOT EXISTS read_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS recalled_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS card_type VARCHAR(48),
  ADD COLUMN IF NOT EXISTS card_ref_id BIGINT;

ALTER TABLE user_session_families
  ADD COLUMN IF NOT EXISTS device_label VARCHAR(120) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS trusted_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS last_geo_hint VARCHAR(120) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS last_login_ua VARCHAR(300) NOT NULL DEFAULT '';
