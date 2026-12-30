-- V28: QR code login dynamic configs (short-lived state lives in Redis, zero new business tables required)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
  ('feature.qr_login.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable QR code login endpoints', true),
  ('auth.qr.ttl_seconds', '120', 'INTEGER', 'AUTH', 'QR code initial expiration TTL in seconds', true),
  ('auth.qr.scanned_ttl_seconds', '60', 'INTEGER', 'AUTH', 'QR code TTL after mobile scan in seconds', false),
  ('auth.qr.poll_interval_ms', '2000', 'INTEGER', 'AUTH', 'Recommended PC polling interval in milliseconds', true),
  ('auth.qr.require_confirm_code', 'true', 'BOOLEAN', 'AUTH', 'Require mobile confirm to enter the numeric confirm code shown on PC', true),
  ('auth.qr.confirm_code_length', '4', 'INTEGER', 'AUTH', 'Length of numeric confirm code shown on PC (2-8 digits)', true),
  ('auth.qr.require_step_up', 'false', 'BOOLEAN', 'AUTH', 'Require step-up verification (password or TOTP) before mobile confirms QR login', true),
  ('auth.qr.max_active_per_ip', '10', 'INTEGER', 'AUTH', 'Max concurrent QR login creations per IP per TTL window', false),
  ('auth.qr.deep_link_prefix', 'fuzzstar://qr-login', 'STRING', 'AUTH', 'Deep-link prefix embedded in QR code payload', true),
  ('auth.qr.sse_timeout_ms', '130000', 'INTEGER', 'AUTH', 'SSE timeout in milliseconds for QR login status stream', false)
ON CONFLICT (config_key) DO NOTHING;
