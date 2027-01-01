-- V37: Tencent Cloud eKYC (zero plaintext IDs), Risk Engine, and Unified 5-Provider Captcha SPI

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  -- eKYC (Tencent Cloud default; graceful fallback if credentials are unset)
  ('kyc.provider', 'TENCENT_CLOUD', 'STRING', 'KYC', 'eKYC provider: TENCENT_CLOUD | DISABLED | MOCK | PROVIDER_HTTP', true, NOW()),
  ('kyc.tencent.endpoint', 'https://faceid.tencentcloudapi.com', 'STRING', 'KYC', 'Tencent Cloud FaceID endpoint', false, NOW()),
  ('kyc.tencent.region', 'ap-guangzhou', 'STRING', 'KYC', 'Tencent Cloud FaceID region', false, NOW()),
  ('kyc.tencent.rule_id', '', 'STRING', 'KYC', 'Tencent Cloud FaceID RuleId', false, NOW()),
  ('kyc.required_scenes', '[]', 'JSON', 'KYC', 'Scenes requiring verified eKYC (e.g., CREATE_GROUP_CHAT, CONVENTION_ORGANIZER)', true, NOW()),
  ('kyc.max_accounts_per_identity', '1', 'INTEGER', 'KYC', 'Maximum accounts allowed per hashed identity subject', false, NOW()),
  ('kyc.session_ttl_minutes', '15', 'INTEGER', 'KYC', 'eKYC session expiry in minutes', false, NOW()),
  ('kyc.validity_days', '365', 'INTEGER', 'KYC', 'Days an eKYC verification remains valid', false, NOW()),

  -- Risk Engine
  ('risk.engine.mode', 'ENFORCE', 'STRING', 'RISK', 'Risk engine mode: DISABLED | SHADOW | ENFORCE', false, NOW()),
  ('risk.thresholds.challenge', '40', 'INTEGER', 'RISK', 'Risk score threshold for CHALLENGE decision', false, NOW()),
  ('risk.thresholds.shadow_limit', '60', 'INTEGER', 'RISK', 'Risk score threshold for SHADOW_LIMIT decision', false, NOW()),
  ('risk.thresholds.review', '75', 'INTEGER', 'RISK', 'Risk score threshold for REVIEW decision', false, NOW()),
  ('risk.thresholds.block', '90', 'INTEGER', 'RISK', 'Risk score threshold for BLOCK decision', false, NOW()),
  ('risk.whitelist.bypass_admin', 'true', 'BOOLEAN', 'RISK', 'Bypass risk enforcement for ADMIN role', false, NOW()),

  -- Unified 5-Provider Captcha SPI
  ('captcha.provider', 'TENCENT_CAPTCHA', 'STRING', 'CAPTCHA', 'Active captcha provider: TENCENT_CAPTCHA | CLOUDFLARE_TURNSTILE | GEETEST_V4 | RECAPTCHA | HCAPTCHA | MOCK | DISABLED', true, NOW()),
  ('captcha.fail_mode', 'FAIL_OPEN', 'STRING', 'CAPTCHA', 'Behavior on provider timeout/missing secret: FAIL_OPEN | FAIL_CLOSED', false, NOW()),
  ('captcha.timeout_ms', '2500', 'INTEGER', 'CAPTCHA', 'HTTP timeout in ms for captcha verification calls', false, NOW()),
  ('captcha.replay_ttl_seconds', '300', 'INTEGER', 'CAPTCHA', 'Redis TTL in seconds to prevent captcha token replay', false, NOW()),
  ('captcha.scene_modes_json', '{"REGISTER":"ALWAYS","SEND_SMS_OTP":"ALWAYS","SEND_EMAIL_OTP":"ALWAYS","PASSWORD_RESET":"ALWAYS","LOGIN":"ON_RISK","DM_ICEBREAKER":"ON_RISK","FORUM_POST":"ON_RISK","POLL_VOTE":"ON_RISK","CREATE_GROUP_CHAT":"ON_RISK"}', 'JSON', 'CAPTCHA', 'Per-scene trigger modes: ALWAYS | ON_RISK | DISABLED', true, NOW()),
  ('captcha.tencent.app_id', '', 'STRING', 'CAPTCHA', 'Tencent Cloud CaptchaAppId (public)', true, NOW()),
  ('captcha.turnstile.site_key', '', 'STRING', 'CAPTCHA', 'Cloudflare Turnstile SiteKey (public)', true, NOW()),
  ('captcha.geetest.captcha_id', '', 'STRING', 'CAPTCHA', 'GeeTest v4 captcha_id (public)', true, NOW()),
  ('captcha.recaptcha.site_key', '', 'STRING', 'CAPTCHA', 'Google reCAPTCHA SiteKey (public)', true, NOW()),
  ('captcha.recaptcha.min_score', '0.5', 'STRING', 'CAPTCHA', 'Minimum acceptable score for reCAPTCHA v3', false, NOW()),
  ('captcha.hcaptcha.site_key', '', 'STRING', 'CAPTCHA', 'hCaptcha SiteKey (public)', true, NOW())
ON CONFLICT (config_key) DO NOTHING;

INSERT INTO rbac_permissions (perm_key, module, description) VALUES
  ('kyc:review', 'KYC', 'Inspect anonymized eKYC statuses and compliance ledger'),
  ('risk:manage', 'RISK', 'Manage risk engine rules, entity lists, and inspect risk events')
ON CONFLICT (perm_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS user_kyc_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    provider VARCHAR(32) NOT NULL DEFAULT 'TENCENT_CLOUD',
    kyc_level VARCHAR(24) NOT NULL DEFAULT 'NONE',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    subject_hash VARCHAR(128),
    masked_name VARCHAR(64) NOT NULL DEFAULT '',
    id_tail4 VARCHAR(8) NOT NULL DEFAULT '',
    encrypted_provider_token TEXT,
    verified_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_user_kyc_subject_hash ON user_kyc_profiles (subject_hash);

CREATE TABLE IF NOT EXISTS kyc_verification_sessions (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider VARCHAR(32) NOT NULL,
    biz_token VARCHAR(160) NOT NULL UNIQUE,
    rule_id VARCHAR(64) NOT NULL DEFAULT '',
    scene VARCHAR(64) NOT NULL DEFAULT 'GENERAL',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_kyc_sessions_user ON kyc_verification_sessions (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS risk_rules (
    id BIGINT PRIMARY KEY,
    rule_code VARCHAR(80) NOT NULL UNIQUE,
    scene VARCHAR(48) NOT NULL DEFAULT 'ALL',
    condition_expr_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    score_delta INTEGER NOT NULL DEFAULT 0,
    action_hint VARCHAR(24) NOT NULL DEFAULT 'ALLOW',
    priority INTEGER NOT NULL DEFAULT 100,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    description VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS risk_events (
    id BIGINT PRIMARY KEY,
    user_id BIGINT,
    scene VARCHAR(48) NOT NULL,
    target_type VARCHAR(48) NOT NULL DEFAULT '',
    target_id VARCHAR(80) NOT NULL DEFAULT '',
    ip_hash VARCHAR(128) NOT NULL DEFAULT '',
    device_fp VARCHAR(160) NOT NULL DEFAULT '',
    total_score INTEGER NOT NULL DEFAULT 0,
    hit_rules_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    decision VARCHAR(24) NOT NULL DEFAULT 'ALLOW',
    mode VARCHAR(16) NOT NULL DEFAULT 'ENFORCE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_risk_events_user ON risk_events (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_risk_events_decision ON risk_events (decision, created_at DESC);

CREATE TABLE IF NOT EXISTS risk_entity_lists (
    id BIGINT PRIMARY KEY,
    list_type VARCHAR(16) NOT NULL,
    entity_type VARCHAR(24) NOT NULL,
    entity_value VARCHAR(255) NOT NULL,
    reason VARCHAR(500) NOT NULL DEFAULT '',
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (list_type, entity_type, entity_value)
);

INSERT INTO risk_rules (id, rule_code, scene, condition_expr_json, score_delta, action_hint, priority, enabled, description) VALUES
  (1, 'NEW_ACCOUNT_BURST_DM', 'DM_ICEBREAKER', '{"maxFrequencyPerMin":5}', 45, 'CHALLENGE', 10, TRUE, 'High-frequency DM icebreakers trigger captcha challenge'),
  (2, 'RAPID_FORUM_POSTING', 'FORUM_POST', '{"maxFrequencyPerMin":6}', 50, 'CHALLENGE', 20, TRUE, 'Rapid forum posting triggers challenge'),
  (3, 'LOGIN_BRUTE_FORCE', 'LOGIN', '{"maxFrequencyPerMin":10}', 60, 'CHALLENGE', 5, TRUE, 'Rapid login attempts trigger challenge'),
  (4, 'CHAT_FLOOD_GUARD', 'CHAT_MSG', '{"maxFrequencyPerMin":20}', 45, 'SHADOW_LIMIT', 30, TRUE, 'Burst chat messages trigger temporary shadow limit')
ON CONFLICT (rule_code) DO NOTHING;
