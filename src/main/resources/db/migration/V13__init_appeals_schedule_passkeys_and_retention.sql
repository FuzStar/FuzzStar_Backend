-- V13: Content moderation appeals, convention schedules & bookmarks, yearly recap,
-- WebAuthn/Passkey FIDO2 passwordless credentials, retention & maintenance configs,
-- and configurable refresh-token device-change policy.

CREATE TABLE content_appeals (
    id              BIGINT PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(id),
    target_type     VARCHAR(24)  NOT NULL, -- ARTWORK, COMMENT
    target_id       BIGINT       NOT NULL,
    reason          TEXT         NOT NULL,
    proof_media_ids BIGINT[]     NOT NULL DEFAULT '{}',
    status          VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    reviewer_id     BIGINT       REFERENCES users(id),
    review_note     TEXT         NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at     TIMESTAMPTZ
);

CREATE INDEX idx_content_appeals_status ON content_appeals (status, created_at);

CREATE TABLE convention_schedules (
    id             BIGINT PRIMARY KEY,
    convention_id  BIGINT       NOT NULL REFERENCES conventions(id),
    title          VARCHAR(160) NOT NULL,
    stage_location VARCHAR(120) NOT NULL DEFAULT '',
    description    TEXT         NOT NULL DEFAULT '',
    start_at       TIMESTAMPTZ  NOT NULL,
    end_at         TIMESTAMPTZ,
    created_by     BIGINT       REFERENCES users(id),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_convention_schedules_con ON convention_schedules (convention_id, start_at);

CREATE TABLE convention_schedule_bookmarks (
    id          BIGINT PRIMARY KEY,
    schedule_id BIGINT      NOT NULL REFERENCES convention_schedules(id) ON DELETE CASCADE,
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (schedule_id, user_id)
);

CREATE TABLE user_webauthn_credentials (
    id                  BIGINT PRIMARY KEY,
    user_id             BIGINT       NOT NULL REFERENCES users(id),
    credential_id       VARCHAR(512) NOT NULL UNIQUE,
    label               VARCHAR(80)  NOT NULL DEFAULT 'Passkey',
    public_key_spki_b64 TEXT         NOT NULL,
    algorithm           VARCHAR(24)  NOT NULL DEFAULT 'ES256',
    sign_count          BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_used_at        TIMESTAMPTZ
);

CREATE INDEX idx_webauthn_user ON user_webauthn_credentials (user_id);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.passkey.enabled', 'true', 'BOOLEAN', 'AUTH', 'Enable WebAuthn/Passkey FIDO2 passwordless sign-in', true),
('feature.content_appeal.enabled', 'true', 'BOOLEAN', 'MODERATION', 'Enable content moderation appeals with original-work proof', true),
('feature.batch_import.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable batch artwork import into albums', true),
('auth.refresh.on_device_change', 'LOG_ONLY', 'STRING', 'AUTH', 'Action when refresh token device hash changes: LOG_ONLY, ALERT, or REVOKE', false),
('auth.webauthn.rp_id', 'localhost', 'STRING', 'AUTH', 'WebAuthn relying party ID (domain)', true),
('auth.webauthn.rp_name', 'FuzzStar', 'STRING', 'AUTH', 'WebAuthn relying party display name', true),
('auth.webauthn.challenge_ttl_seconds', '300', 'INTEGER', 'AUTH', 'TTL in seconds for WebAuthn challenges', false),
('retention.read_notifications_days', '90', 'INTEGER', 'SYSTEM', 'Days to keep read notifications before cleanup', false),
('site.maintenance.enabled', 'false', 'BOOLEAN', 'SYSTEM', 'Global maintenance mode banner flag', true),
('site.maintenance.message', '', 'STRING', 'SYSTEM', 'Optional maintenance mode notice message', true)
ON CONFLICT (config_key) DO NOTHING;
