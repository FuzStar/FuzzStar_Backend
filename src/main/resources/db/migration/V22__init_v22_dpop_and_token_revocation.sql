-- V22: Sender-constrained JWT (DPoP / RFC 9449) persistent session binding and high-risk step-up toggle

ALTER TABLE user_session_families
    ADD COLUMN IF NOT EXISTS dpop_jkt VARCHAR(128) NOT NULL DEFAULT '';

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('auth.dpop.mode', 'OPTIONAL', 'STRING', 'AUTH', 'DPoP sender-constrained token mode: DISABLED, OPTIONAL, REQUIRED', true),
('auth.dpop.max_clock_skew_seconds', '60', 'INTEGER', 'AUTH', 'Allowed DPoP proof iat clock skew in seconds', false),
('auth.dpop.jti_replay_ttl_seconds', '120', 'INTEGER', 'AUTH', 'Redis TTL for DPoP proof jti replay detection', false),
('security.stepup.enforce_high_risk', 'false', 'BOOLEAN', 'SECURITY', 'Require recent step-up auth on high-risk admin and account mutations', false)
ON CONFLICT (config_key) DO NOTHING;
