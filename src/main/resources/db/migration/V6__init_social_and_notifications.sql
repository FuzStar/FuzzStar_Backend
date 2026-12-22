-- V6: Light Public Social Interactions (NO DMs / NO Group Chats in V1) & Notifications

CREATE TABLE user_follows (
    follower_id BIGINT      NOT NULL REFERENCES users(id),
    followee_id BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (follower_id, followee_id),
    CONSTRAINT chk_user_follows_self CHECK (follower_id <> followee_id)
);

CREATE INDEX idx_user_follows_followee ON user_follows (followee_id);

CREATE TABLE artwork_likes (
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    artwork_id  BIGINT      NOT NULL REFERENCES artworks(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, artwork_id)
);

CREATE TABLE artwork_bookmarks (
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    artwork_id  BIGINT      NOT NULL REFERENCES artworks(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, artwork_id)
);

CREATE TABLE comments (
    id                  BIGINT PRIMARY KEY,
    artwork_id          BIGINT      NOT NULL REFERENCES artworks(id),
    author_user_id      BIGINT      NOT NULL REFERENCES users(id),
    parent_comment_id   BIGINT      REFERENCES comments(id),
    content             TEXT        NOT NULL,
    moderation_status   VARCHAR(32) NOT NULL DEFAULT 'APPROVED', -- PENDING, APPROVED, REJECTED
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at          TIMESTAMPTZ
);

CREATE INDEX idx_comments_artwork ON comments (artwork_id, created_at ASC) WHERE deleted_at IS NULL;

CREATE TABLE notifications (
    id          BIGINT PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    actor_id    BIGINT      REFERENCES users(id),
    type        VARCHAR(48) NOT NULL, -- FOLLOW, LIKE, COMMENT, FURSONA_TAG_REQUEST, FURSONA_TAG_APPROVED, PENALTY, SECURITY_ALERT, MODERATION
    target_type VARCHAR(48) NOT NULL DEFAULT '',
    target_id   BIGINT,
    payload     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    is_read     BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_notifications_user ON notifications (user_id, is_read, created_at DESC);
