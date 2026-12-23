-- V14: Security & Compliance Suite (P0 + P1 + P2)
-- Legal consent ledger, Four-Eyes admin dual approval, Minor protection & teen mode,
-- Copyright takedowns & counter-notices, password history, and dynamic security/compliance configs.

CREATE TABLE legal_documents (
    id                BIGINT PRIMARY KEY,
    doc_type          VARCHAR(48)  NOT NULL, -- TOS, PRIVACY_POLICY, NO_AI_PLEDGE
    version           VARCHAR(32)  NOT NULL,
    title             VARCHAR(160) NOT NULL,
    content_markdown  TEXT         NOT NULL DEFAULT '',
    content_sha256    VARCHAR(64)  NOT NULL,
    require_reconsent BOOLEAN      NOT NULL DEFAULT FALSE,
    active            BOOLEAN      NOT NULL DEFAULT TRUE,
    published_by      BIGINT       REFERENCES users(id),
    published_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (doc_type, version)
);

CREATE INDEX idx_legal_documents_active ON legal_documents (doc_type, active, published_at DESC);

INSERT INTO legal_documents (id, doc_type, version, title, content_markdown, content_sha256, require_reconsent, active)
VALUES
(1400001, 'TOS', '1.0', 'FuzzStar Terms of Service', 'All content must remain SFW and follow community guidelines. No payments, ticketing, or commercial trading are hosted on this platform.', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', false, true),
(1400002, 'PRIVACY_POLICY', '1.0', 'FuzzStar Privacy Policy', 'We minimize personal data collection, strip image EXIF/GPS metadata, and support account export and deletion.', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', false, true),
(1400003, 'NO_AI_PLEDGE', '1.0', 'Human-Created No-AI Pledge', 'All uploaded artworks and photographs must be human-created originals. AI-generated content is prohibited.', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', false, true)
ON CONFLICT (doc_type, version) DO NOTHING;

CREATE TABLE user_legal_consents (
    id             BIGINT PRIMARY KEY,
    user_id        BIGINT       NOT NULL REFERENCES users(id),
    doc_type       VARCHAR(48)  NOT NULL,
    doc_version    VARCHAR(32)  NOT NULL,
    content_sha256 VARCHAR(64)  NOT NULL,
    ip_masked      VARCHAR(64)  NOT NULL DEFAULT '',
    user_agent     VARCHAR(255) NOT NULL DEFAULT '',
    consented_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    withdrawn_at   TIMESTAMPTZ
);

CREATE INDEX idx_user_legal_consents_user_doc ON user_legal_consents (user_id, doc_type, doc_version);

CREATE TABLE admin_approval_requests (
    id           BIGINT PRIMARY KEY,
    action_type  VARCHAR(64)  NOT NULL,
    target_type  VARCHAR(48)  NOT NULL,
    target_id    VARCHAR(128) NOT NULL,
    payload_json JSONB        NOT NULL DEFAULT '{}'::jsonb,
    reason       TEXT         NOT NULL DEFAULT '',
    status       VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED, EXPIRED
    requested_by BIGINT       NOT NULL REFERENCES users(id),
    reviewed_by  BIGINT       REFERENCES users(id),
    review_note  TEXT         NOT NULL DEFAULT '',
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at  TIMESTAMPTZ,
    expires_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_admin_approval_requests_status ON admin_approval_requests (status, created_at);

CREATE TABLE user_age_profiles (
    user_id                 BIGINT PRIMARY KEY REFERENCES users(id),
    birth_year              INT,
    birth_month             INT,
    age_tier                VARCHAR(24)  NOT NULL DEFAULT 'UNKNOWN', -- UNKNOWN, MINOR, MINOR_VERIFIED, ADULT
    verification_source     VARCHAR(32)  NOT NULL DEFAULT 'SELF_DECLARED',
    verification_proof_hash VARCHAR(128) NOT NULL DEFAULT '',
    teen_mode_enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    guardian_pin_hash       VARCHAR(255),
    locked_at               TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE copyright_takedowns (
    id                       BIGINT PRIMARY KEY,
    claimant_user_id         BIGINT       REFERENCES users(id),
    claimant_name            VARCHAR(120) NOT NULL,
    claimant_contact         VARCHAR(200) NOT NULL,
    target_type              VARCHAR(24)  NOT NULL, -- ARTWORK, MEDIA, FURSONA
    target_id                BIGINT       NOT NULL,
    original_work_url        VARCHAR(500) NOT NULL DEFAULT '',
    proof_media_ids          BIGINT[]     NOT NULL DEFAULT '{}',
    statement                TEXT         NOT NULL,
    status                   VARCHAR(32)  NOT NULL DEFAULT 'PENDING', -- PENDING, TAKEDOWN_APPLIED, REJECTED, COUNTER_NOTICE_FILED, RESTORED
    reviewer_id              BIGINT       REFERENCES users(id),
    review_note              TEXT         NOT NULL DEFAULT '',
    counter_notice_user_id   BIGINT       REFERENCES users(id),
    counter_notice_statement TEXT         NOT NULL DEFAULT '',
    counter_notice_at        TIMESTAMPTZ,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at              TIMESTAMPTZ
);

CREATE INDEX idx_copyright_takedowns_status ON copyright_takedowns (status, created_at);

CREATE TABLE user_password_history (
    id            BIGINT PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users(id),
    password_hash VARCHAR(255) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_password_history_user ON user_password_history (user_id, created_at DESC);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('security.readonly_mode.enabled', 'false', 'BOOLEAN', 'SYSTEM', 'Emergency kill-switch: reject non-admin write requests when enabled', true),
('security.readonly_mode.message', 'System is currently in read-only maintenance mode', 'STRING', 'SYSTEM', 'Notice returned during read-only mode', true),
('security.step_up.enabled', 'true', 'BOOLEAN', 'SECURITY', 'Require recent step-up re-authentication for sensitive operations', true),
('security.step_up.ttl_seconds', '600', 'INTEGER', 'SECURITY', 'TTL in seconds for step-up authentication grant', false),
('security.four_eyes.enabled', 'false', 'BOOLEAN', 'SECURITY', 'Require dual-admin approval for high-risk administrative actions', false),
('security.four_eyes.expiry_hours', '24', 'INTEGER', 'SECURITY', 'Expiration window in hours for pending four-eyes approvals', false),
('security.password.history_count', '5', 'INTEGER', 'AUTH', 'Number of previous passwords blocked from reuse', false),
('security.password.reject_weak_list', 'true', 'BOOLEAN', 'AUTH', 'Reject common weak passwords and username/email substrings', false),
('compliance.minor.min_age_years', '14', 'INTEGER', 'COMPLIANCE', 'Minimum registration age threshold', true),
('compliance.minor.adult_age_years', '18', 'INTEGER', 'COMPLIANCE', 'Age threshold for adult tier', true),
('compliance.minor.curfew_enabled', 'true', 'BOOLEAN', 'COMPLIANCE', 'Enable curfew restriction for minor/teen-mode accounts', true),
('compliance.minor.curfew_start_hour', '22', 'INTEGER', 'COMPLIANCE', 'Curfew start hour (0-23)', true),
('compliance.minor.curfew_end_hour', '6', 'INTEGER', 'COMPLIANCE', 'Curfew end hour (0-23)', true),
('compliance.age_verification.provider', 'SELF_DECLARED', 'STRING', 'COMPLIANCE', 'Age verification gateway provider SPI', false),
('compliance.copyright.enabled', 'true', 'BOOLEAN', 'COMPLIANCE', 'Enable copyright takedown and counter-notice workflow', true),
('compliance.robots.disallow_ai_bots', 'true', 'BOOLEAN', 'COMPLIANCE', 'Disallow known AI crawler user agents in /robots.txt', false),
('compliance.robots.ai_bot_agents', 'GPTBot,ChatGPT-User,CCBot,ClaudeBot,anthropic-ai,Google-Extended,Bytespider,Amazonbot,Applebot-Extended', 'STRING', 'COMPLIANCE', 'Comma-separated AI crawler user agents to disallow in /robots.txt', false),
('auth.jwk.auto_rotate_days', '90', 'INTEGER', 'AUTH', 'Automatic JWK rotation interval in days (0 disables auto-rotation)', false)
ON CONFLICT (config_key) DO NOTHING;
