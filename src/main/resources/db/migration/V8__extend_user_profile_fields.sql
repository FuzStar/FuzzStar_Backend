-- V8: Extend common furry community user profile fields & dynamic validation configs

ALTER TABLE users
    ADD COLUMN banner_media_id    BIGINT REFERENCES media_assets(id),
    ADD COLUMN pronouns           VARCHAR(32) NOT NULL DEFAULT '',
    ADD COLUMN region             VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN creator_roles      TEXT[]      NOT NULL DEFAULT '{}',
    ADD COLUMN interest_tags      TEXT[]      NOT NULL DEFAULT '{}',
    ADD COLUMN primary_fursona_id BIGINT,
    ADD COLUMN birthday           DATE,
    ADD COLUMN show_birthday      BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN last_login_at      TIMESTAMPTZ;

CREATE INDEX idx_users_creator_roles_gin ON users USING GIN (creator_roles) WHERE deleted_at IS NULL;
CREATE INDEX idx_users_interest_tags_gin ON users USING GIN (interest_tags) WHERE deleted_at IS NULL;

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('identity.allowed_creator_roles', 'FURRY,FURSUITER,ARTIST,PHOTOGRAPHER,FURSUIT_MAKER,WRITER', 'CSV', 'SOCIAL', 'Allowed community identity/creator role badges for user profiles', true),
('identity.max_interest_tags', '10', 'INTEGER', 'SOCIAL', 'Maximum interest tags allowed on a user profile', true)
ON CONFLICT (config_key) DO NOTHING;
