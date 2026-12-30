-- V29: Memorial Accounts (Phase 1 MVP)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feature.memorial_account.enabled', 'false', 'BOOLEAN', 'FEATURE', 'Enable memorial account requests and memorialization workflow', true, NOW()),
  ('memorial.allow_tribute_notes', 'true', 'BOOLEAN', 'MEMORIAL', 'Allow tribute notes configuration flag for memorialized profiles', true, NOW()),
  ('memorial.evidence_retention_days', '30', 'INTEGER', 'MEMORIAL', 'Retention days for private memorial evidence media metadata', false, NOW()),
  ('memorial.noindex_enabled', 'true', 'BOOLEAN', 'MEMORIAL', 'Mark memorialized profiles as noindex by default', true, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS user_memorial_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    memorialized_at TIMESTAMPTZ NOT NULL,
    memorial_date DATE,
    epitaph VARCHAR(500) NOT NULL DEFAULT '',
    legacy_contact_user_id BIGINT,
    noindex BOOLEAN NOT NULL DEFAULT TRUE,
    approved_by_requester_id BIGINT NOT NULL,
    approved_by_reviewer_id BIGINT NOT NULL,
    approval_request_id BIGINT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS memorial_requests (
    id BIGINT PRIMARY KEY,
    target_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    requester_user_id BIGINT,
    requester_email VARCHAR(255) NOT NULL DEFAULT '',
    relationship VARCHAR(64) NOT NULL DEFAULT 'FAMILY',
    request_type VARCHAR(32) NOT NULL DEFAULT 'MEMORIALIZE',
    reason VARCHAR(1000) NOT NULL DEFAULT '',
    evidence_media_id BIGINT,
    memorial_date DATE,
    epitaph VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_APPROVAL',
    approval_request_id BIGINT,
    reviewed_by BIGINT,
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    evidence_expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_memorial_requests_target_status
    ON memorial_requests (target_user_id, status);
CREATE INDEX IF NOT EXISTS idx_memorial_requests_status_created
    ON memorial_requests (status, created_at DESC);
