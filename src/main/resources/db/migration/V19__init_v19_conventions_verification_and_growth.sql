-- V19: Convention community submissions/organizer claims, Creator Verification Center,
-- and fully configurable User Growth / Level / Points System.

CREATE TABLE convention_submissions (
    id                   BIGINT PRIMARY KEY,
    submission_type      VARCHAR(24)  NOT NULL, -- NEW_CONVENTION, CORRECTION
    target_convention_id BIGINT       REFERENCES conventions(id) ON DELETE SET NULL,
    slug                 VARCHAR(80)  NOT NULL DEFAULT '',
    name                 VARCHAR(160) NOT NULL,
    city                 VARCHAR(80)  NOT NULL DEFAULT '',
    venue                VARCHAR(200) NOT NULL DEFAULT '',
    start_date           DATE,
    end_date             DATE,
    website_url          VARCHAR(300) NOT NULL DEFAULT '',
    source_proof_url     VARCHAR(500) NOT NULL,
    description          TEXT         NOT NULL DEFAULT '',
    submitted_by         BIGINT       NOT NULL REFERENCES users(id),
    status               VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED
    reviewer_id          BIGINT       REFERENCES users(id),
    review_note          TEXT         NOT NULL DEFAULT '',
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at          TIMESTAMPTZ
);

CREATE INDEX idx_con_submissions_status ON convention_submissions (status, created_at DESC);

CREATE TABLE convention_organizer_claims (
    id                   BIGINT PRIMARY KEY,
    convention_id        BIGINT       NOT NULL REFERENCES conventions(id) ON DELETE CASCADE,
    applicant_user_id    BIGINT       NOT NULL REFERENCES users(id),
    official_platform    VARCHAR(40)  NOT NULL,
    official_profile_url VARCHAR(500) NOT NULL,
    challenge_code       VARCHAR(48)  NOT NULL,
    challenge_expires_at TIMESTAMPTZ  NOT NULL,
    status               VARCHAR(24)  NOT NULL DEFAULT 'CHALLENGE_ISSUED', -- CHALLENGE_ISSUED, PENDING_REVIEW, APPROVED, REJECTED, REVOKED
    reviewer_id          BIGINT       REFERENCES users(id),
    review_note          TEXT         NOT NULL DEFAULT '',
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at          TIMESTAMPTZ
);

CREATE INDEX idx_con_claims_status ON convention_organizer_claims (status, created_at DESC);

CREATE TABLE creator_verifications (
    id                   BIGINT PRIMARY KEY,
    user_id              BIGINT       NOT NULL REFERENCES users(id),
    creator_type         VARCHAR(32)  NOT NULL, -- ARTIST, FURSUIT_MAKER, VIDEO_CREATOR, PHOTOGRAPHER
    external_platform    VARCHAR(40)  NOT NULL,
    external_profile_url VARCHAR(500) NOT NULL,
    challenge_code       VARCHAR(48)  NOT NULL,
    challenge_expires_at TIMESTAMPTZ  NOT NULL,
    proof_media_ids      BIGINT[]     NOT NULL DEFAULT '{}',
    portfolio_urls       TEXT[]       NOT NULL DEFAULT '{}',
    note                 TEXT         NOT NULL DEFAULT '',
    status               VARCHAR(24)  NOT NULL DEFAULT 'CHALLENGE_ISSUED', -- CHALLENGE_ISSUED, PENDING_REVIEW, APPROVED, REJECTED, REVOKED
    reviewer_id          BIGINT       REFERENCES users(id),
    review_note          TEXT         NOT NULL DEFAULT '',
    revoke_reason        TEXT         NOT NULL DEFAULT '',
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    reviewed_at          TIMESTAMPTZ,
    revoked_at           TIMESTAMPTZ
);

CREATE INDEX idx_creator_verif_user_status ON creator_verifications (user_id, creator_type, status);

CREATE TABLE growth_level_configs (
    level_no   INT PRIMARY KEY,
    title      VARCHAR(64) NOT NULL,
    min_xp     BIGINT      NOT NULL,
    badge_code VARCHAR(48) NOT NULL DEFAULT '',
    perks_json JSONB       NOT NULL DEFAULT '{}'::jsonb,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO growth_level_configs (level_no, title, min_xp, badge_code, perks_json) VALUES
(1, 'New Paw', 0, '', '{}'::jsonb),
(2, 'Curious Kit', 100, '', '{}'::jsonb),
(3, 'Friendly Tail', 300, '', '{}'::jsonb),
(4, 'Convention Scout', 700, '', '{}'::jsonb),
(5, 'Starry Artist', 1500, 'LV5_STAR', '{}'::jsonb),
(6, 'Fluff Artisan', 3000, '', '{}'::jsonb),
(7, 'Pack Guardian', 6000, '', '{}'::jsonb),
(8, 'Community Pillar', 10000, 'LV8_PILLAR', '{}'::jsonb),
(9, 'Silvermane', 18000, '', '{}'::jsonb),
(10, 'FuzzStar Legend', 30000, 'LV10_LEGEND', '{}'::jsonb)
ON CONFLICT (level_no) DO NOTHING;

CREATE TABLE user_growth_accounts (
    user_id           BIGINT PRIMARY KEY REFERENCES users(id),
    total_xp          BIGINT      NOT NULL DEFAULT 0,
    points_balance    BIGINT      NOT NULL DEFAULT 0,
    current_level     INT         NOT NULL DEFAULT 1,
    level_title       VARCHAR(64) NOT NULL DEFAULT 'New Paw',
    daily_streak      INT         NOT NULL DEFAULT 0,
    last_checkin_date DATE,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE user_point_ledger (
    id           BIGINT PRIMARY KEY,
    user_id      BIGINT      NOT NULL REFERENCES users(id),
    action_code  VARCHAR(48) NOT NULL,
    xp_delta     BIGINT      NOT NULL DEFAULT 0,
    points_delta BIGINT      NOT NULL DEFAULT 0,
    ref_type     VARCHAR(32) NOT NULL DEFAULT '',
    ref_id       VARCHAR(64) NOT NULL DEFAULT '',
    note         VARCHAR(200) NOT NULL DEFAULT '',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_point_ledger_user ON user_point_ledger (user_id, created_at DESC);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('convention.submission.enabled', 'true', 'BOOLEAN', 'CONVENTION', 'Enable community convention wiki submissions and corrections', true),
('convention.claim.enabled', 'true', 'BOOLEAN', 'CONVENTION', 'Enable official convention organizer claim workflow', true),
('convention.claim.challenge_ttl_hours', '24', 'INTEGER', 'CONVENTION', 'TTL hours for convention organizer verification code', false),
('verification.creator.enabled', 'true', 'BOOLEAN', 'VERIFICATION', 'Enable creator verification center', true),
('verification.creator.allowed_types', 'ARTIST,FURSUIT_MAKER,VIDEO_CREATOR,PHOTOGRAPHER', 'STRING', 'VERIFICATION', 'Allowed creator verification types', true),
('verification.creator.allowed_platforms', 'BILIBILI,WEIBO,XIAOHONGSHU,PIXIV,LOFTER,X,BLUESKY,YOUTUBE,WEBSITE', 'STRING', 'VERIFICATION', 'Allowed external verification platforms', true),
('verification.creator.challenge_ttl_hours', '24', 'INTEGER', 'VERIFICATION', 'TTL hours for creator verification challenge code', false),
('verification.creator.reject_cooldown_days', '7', 'INTEGER', 'VERIFICATION', 'Cooldown days after rejection before re-applying', true),
('verification.creator.min_proof_media', '1', 'INTEGER', 'VERIFICATION', 'Minimum proof media IDs required on submission', true),
('growth.enabled', 'true', 'BOOLEAN', 'GROWTH', 'Enable user growth XP, levels, and points system', true),
('growth.points.daily_cap', '200', 'INTEGER', 'GROWTH', 'Maximum points a user can earn per day', true),
('growth.xp.daily_cap', '300', 'INTEGER', 'GROWTH', 'Maximum XP a user can earn per day', true),
('growth.reward.daily_checkin_xp', '15', 'INTEGER', 'GROWTH', 'XP awarded for daily check-in', true),
('growth.reward.daily_checkin_points', '10', 'INTEGER', 'GROWTH', 'Points awarded for daily check-in', true),
('growth.reward.streak_bonus_points', '5', 'INTEGER', 'GROWTH', 'Extra points awarded on streak milestones', true),
('growth.reward.streak_bonus_interval_days', '7', 'INTEGER', 'GROWTH', 'Days interval for streak bonus points', true),
('growth.reward.artwork_published_xp', '30', 'INTEGER', 'GROWTH', 'XP awarded when publishing an artwork', true),
('growth.reward.artwork_published_points', '20', 'INTEGER', 'GROWTH', 'Points awarded when publishing an artwork', true),
('growth.reward.convention_approved_xp', '40', 'INTEGER', 'GROWTH', 'XP awarded when a convention submission is approved', true),
('growth.reward.convention_approved_points', '25', 'INTEGER', 'GROWTH', 'Points awarded when a convention submission is approved', true),
('growth.reward.translation_xp', '20', 'INTEGER', 'GROWTH', 'XP awarded for contributing a translation', true),
('growth.reward.translation_points', '15', 'INTEGER', 'GROWTH', 'Points awarded for contributing a translation', true),
('growth.leaderboard.enabled', 'true', 'BOOLEAN', 'GROWTH', 'Enable public growth XP leaderboard', true)
ON CONFLICT (config_key) DO NOTHING;
