-- V41: Friend-Finding Plaza, Explainable Matching Engine & P0-P3 Hardening

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.friend_plaza.enabled', 'true', 'BOOLEAN', 'MAP', 'Enable friend-finding plaza endpoint', true, NOW()),
  ('feature.friend_match.enabled', 'true', 'BOOLEAN', 'MAP', 'Enable explainable friend-finding matching endpoint', true, NOW()),
  ('map.user.require_email_verified', 'true', 'BOOLEAN', 'MAP', 'Anti-scraper: require verified email to browse member lists/plaza/matches', false, NOW()),
  ('map.user.min_account_age_hours', '0', 'INTEGER', 'MAP', 'Anti-scraper: minimum account age in hours to browse member lists', false, NOW()),
  ('map.user.bump_cooldown_hours', '24', 'INTEGER', 'MAP', 'Cooldown hours between bumping own card to top of plaza/city list', true, NOW()),
  ('map.user.hide_minors_from_adults', 'false', 'BOOLEAN', 'MAP', 'When true, hide opted-in minor cards from adult viewers', false, NOW()),
  ('map.user.block_external_contacts', 'true', 'BOOLEAN', 'MAP', 'Block external links/QQ/WeChat contact spam on map/plaza cards', true, NOW()),
  ('map.match.weight.same_city', '40', 'INTEGER', 'MAP', 'Match score weight for same city_code', false, NOW()),
  ('map.match.weight.same_province', '20', 'INTEGER', 'MAP', 'Match score weight for same province_code (different city)', false, NOW()),
  ('map.match.weight.shared_map_tag', '12', 'INTEGER', 'MAP', 'Match score per shared map tag (capped at 3 tags)', false, NOW()),
  ('map.match.weight.shared_interest_tag', '8', 'INTEGER', 'MAP', 'Match score per shared interest tag (capped at 3 tags)', false, NOW()),
  ('map.match.weight.same_species', '15', 'INTEGER', 'MAP', 'Match score for same primary fursona species', false, NOW()),
  ('map.match.weight.common_convention', '20', 'INTEGER', 'MAP', 'Match score for attending any common convention', false, NOW()),
  ('map.match.weight.recent_active', '5', 'INTEGER', 'MAP', 'Match score bonus for active bump within 7 days', false, NOW()),
  ('map.match.candidate_pool_limit', '200', 'INTEGER', 'MAP', 'Max candidate cards evaluated per match request', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

-- P1 anti-bump & P2 admin suspension columns on user_privacy_settings
ALTER TABLE user_privacy_settings
  ADD COLUMN IF NOT EXISTS map_bumped_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS map_suspended_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS map_suspend_reason VARCHAR(300) NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_user_privacy_map_bumped
  ON user_privacy_settings (map_bumped_at DESC)
  WHERE show_on_user_map = TRUE;
