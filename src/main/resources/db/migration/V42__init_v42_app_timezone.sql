-- V42: Configurable business timezone separate from system UTC timestamps

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('app.timezone', 'Asia/Shanghai', 'STRING', 'PLATFORM', 'Business calendar timezone for daily quotas, convention dates, and default event dates (system instants remain UTC)', true, NOW())
ON CONFLICT (config_key) DO NOTHING;
