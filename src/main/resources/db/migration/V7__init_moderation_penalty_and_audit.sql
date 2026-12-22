-- V7: Moderation, Sensitive Words, Reports, Full Penalty/Unban Engine & Audit Logs

CREATE TABLE sensitive_words (
    id          BIGINT PRIMARY KEY,
    word        VARCHAR(128) NOT NULL UNIQUE,
    category    VARCHAR(48)  NOT NULL, -- NSFW, TRADE_SPAM, TICKET_SPAM, DOXXING, ABUSE, AI_SPAM
    action      VARCHAR(24)  NOT NULL DEFAULT 'BLOCK', -- BLOCK, REVIEW
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  BIGINT       REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE reports (
    id              BIGINT PRIMARY KEY,
    reporter_id     BIGINT       NOT NULL REFERENCES users(id),
    target_type     VARCHAR(32)  NOT NULL, -- ARTWORK, COMMENT, FURSONA, FURSUIT, USER
    target_id       BIGINT       NOT NULL,
    reason          VARCHAR(48)  NOT NULL, -- NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM, HARASSMENT, OTHER
    description     TEXT         NOT NULL DEFAULT '',
    status          VARCHAR(32)  NOT NULL DEFAULT 'OPEN', -- OPEN, RESOLVED, DISMISSED
    handled_by      BIGINT       REFERENCES users(id),
    resolution_note TEXT         NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    handled_at      TIMESTAMPTZ
);

CREATE INDEX idx_reports_status ON reports (status, created_at DESC);

CREATE TABLE moderation_tasks (
    id              BIGINT PRIMARY KEY,
    target_type     VARCHAR(32) NOT NULL, -- ARTWORK, COMMENT, MEDIA
    target_id       BIGINT      NOT NULL,
    status          VARCHAR(32) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    reason          TEXT        NOT NULL DEFAULT '',
    reviewer_id     BIGINT      REFERENCES users(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at     TIMESTAMPTZ
);

CREATE INDEX idx_moderation_tasks_status ON moderation_tasks (status, created_at ASC);

-- Full Penalty & Unban Engine
CREATE TABLE user_penalties (
    id                      BIGINT PRIMARY KEY,
    user_id                 BIGINT      NOT NULL REFERENCES users(id),
    penalty_type            VARCHAR(32) NOT NULL, -- BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION
    restricted_features     TEXT[]      NOT NULL DEFAULT '{}', -- e.g. UPLOAD_MEDIA, CREATE_ARTWORK, COMMENT, CREATE_FURSONA
    unban_methods           TEXT[]      NOT NULL DEFAULT '{}', -- VERIFICATION, PASSWORD_RESET, WAIT_EXPIRY, APPEAL, IRREVOCABLE, PLEDGE
    status                  VARCHAR(24) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, LIFTED, EXPIRED
    reason                  TEXT        NOT NULL,
    evidence_ref            TEXT        NOT NULL DEFAULT '',
    operator_id             BIGINT      REFERENCES users(id),
    expires_at              TIMESTAMPTZ,
    lifted_at               TIMESTAMPTZ,
    lifted_by_method        VARCHAR(32),
    lifted_by_operator_id   BIGINT      REFERENCES users(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_penalties_active ON user_penalties (user_id, status, penalty_type);
CREATE INDEX idx_user_penalties_expiry ON user_penalties (status, expires_at) WHERE expires_at IS NOT NULL;

CREATE TABLE penalty_appeals (
    id              BIGINT PRIMARY KEY,
    penalty_id      BIGINT      NOT NULL REFERENCES user_penalties(id),
    user_id         BIGINT      NOT NULL REFERENCES users(id),
    appeal_content  TEXT        NOT NULL,
    status          VARCHAR(24) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    reviewer_id     BIGINT      REFERENCES users(id),
    review_note     TEXT        NOT NULL DEFAULT '',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at     TIMESTAMPTZ
);

CREATE INDEX idx_penalty_appeals_status ON penalty_appeals (status, created_at ASC);

CREATE TABLE penalty_pledges (
    id                      BIGINT PRIMARY KEY,
    penalty_id              BIGINT       NOT NULL REFERENCES user_penalties(id),
    user_id                 BIGINT       NOT NULL REFERENCES users(id),
    pledge_version          VARCHAR(64)  NOT NULL,
    pledge_content_snapshot TEXT         NOT NULL,
    signed_text             VARCHAR(256) NOT NULL,
    ip_hash                 VARCHAR(128),
    signed_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE audit_logs (
    id          BIGINT PRIMARY KEY,
    actor_id    BIGINT,
    action      VARCHAR(80) NOT NULL,
    target_type VARCHAR(48) NOT NULL DEFAULT '',
    target_id   VARCHAR(80) NOT NULL DEFAULT '',
    details     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    ip_hash     VARCHAR(128),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_created ON audit_logs (created_at DESC);
CREATE INDEX idx_audit_logs_action ON audit_logs (action, created_at DESC);
