-- V40: City-level Convention Map & Restricted Opt-in Friend-Finding Map (Anti-Scraping & Minor Default-Off)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.convention_map.enabled', 'true', 'BOOLEAN', 'MAP', 'Enable city-level convention map endpoint', true, NOW()),
  ('feature.user_map.enabled', 'true', 'BOOLEAN', 'MAP', 'Enable opt-in city-level friend-finding map endpoint', true, NOW()),
  ('map.user.minor_allow_self_opt_in', 'true', 'BOOLEAN', 'MAP', 'Allow minor accounts to manually opt in (default is always off)', true, NOW()),
  ('map.user.max_cities_per_day', '10', 'INTEGER', 'MAP', 'Anti-scraping: max unique cities a user may browse per day', false, NOW()),
  ('map.user.max_page_size', '20', 'INTEGER', 'MAP', 'Anti-scraping: hard max page size for city member list', false, NOW()),
  ('map.user.max_page_depth', '10', 'INTEGER', 'MAP', 'Anti-scraping: hard max page number to prevent full enumeration', false, NOW()),
  ('map.user.max_tags', '5', 'INTEGER', 'MAP', 'Max friend-finding tags allowed on user map card', true, NOW()),
  ('map.user.tagline_max_length', '80', 'INTEGER', 'MAP', 'Max length of optional friend-finding tagline on map card', true, NOW())
ON CONFLICT (config_key) DO NOTHING;

-- Convention city-level administrative codes (no exact venue lat/lng)
ALTER TABLE conventions
  ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NOT NULL DEFAULT 'CN',
  ADD COLUMN IF NOT EXISTS province_code VARCHAR(16) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS city_code VARCHAR(16) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS map_visible BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX IF NOT EXISTS idx_conventions_map_city
  ON conventions (status, map_visible, country_code, province_code, city_code);

-- Standardized city-level codes on users (keeps legacy free-text region intact)
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NOT NULL DEFAULT 'CN',
  ADD COLUMN IF NOT EXISTS province_code VARCHAR(16) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS city_code VARCHAR(16) NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_users_map_city
  ON users (country_code, province_code, city_code);

-- User opt-in flag (always default FALSE for everyone, including minors)
ALTER TABLE user_privacy_settings
  ADD COLUMN IF NOT EXISTS show_on_user_map BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS map_tagline VARCHAR(120) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS map_tags TEXT[] NOT NULL DEFAULT '{}',
  ADD COLUMN IF NOT EXISTS map_updated_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_user_privacy_map_optin
  ON user_privacy_settings (show_on_user_map) WHERE show_on_user_map = TRUE;
