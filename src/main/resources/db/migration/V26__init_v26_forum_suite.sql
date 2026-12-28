-- V26: Complete Forum Suite (Discuz + Discourse hybrid + Furry native embeds)
-- Includes: Boards, Board Moderators, Topics, Floor Posts, Revisions/Wiki, Solved Q&A,
-- Likes & Reactions, Read States, Topic/Board Subscriptions, Bookmarks w/ Reminders,
-- Drafts, Polls, Slow Mode, Anonymous (admin-traceable), Merge/Split, Trust Levels (TL0-TL4), RSS.

CREATE TABLE IF NOT EXISTS forum_boards (
    id                        BIGINT PRIMARY KEY,
    parent_id                 BIGINT REFERENCES forum_boards(id),
    slug                      VARCHAR(64)  NOT NULL UNIQUE,
    name                      VARCHAR(100) NOT NULL,
    description               VARCHAR(500) NOT NULL DEFAULT '',
    icon_key                  VARCHAR(64)  NOT NULL DEFAULT 'message-square',
    sort_order                INT          NOT NULL DEFAULT 0,
    prefixes                  TEXT[]       NOT NULL DEFAULT '{}',
    min_trust_level           INT          NOT NULL DEFAULT 0,
    allow_anonymous           BOOLEAN      NOT NULL DEFAULT FALSE,
    allow_polls               BOOLEAN      NOT NULL DEFAULT TRUE,
    allow_wiki                BOOLEAN      NOT NULL DEFAULT TRUE,
    allow_solved              BOOLEAN      NOT NULL DEFAULT TRUE,
    default_slow_mode_seconds INT          NOT NULL DEFAULT 0,
    is_archived               BOOLEAN      NOT NULL DEFAULT FALSE,
    topic_count               INT          NOT NULL DEFAULT 0,
    post_count                INT          NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS forum_board_moderators (
    board_id   BIGINT      NOT NULL REFERENCES forum_boards(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    granted_by BIGINT      REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (board_id, user_id)
);

CREATE TABLE IF NOT EXISTS forum_board_subscriptions (
    board_id   BIGINT      NOT NULL REFERENCES forum_boards(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    level      VARCHAR(16) NOT NULL DEFAULT 'TRACKING', -- WATCHING, TRACKING, NORMAL, MUTED
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (board_id, user_id)
);

CREATE TABLE IF NOT EXISTS forum_topics (
    id                 BIGINT PRIMARY KEY,
    board_id           BIGINT       NOT NULL REFERENCES forum_boards(id),
    author_user_id     BIGINT       NOT NULL REFERENCES users(id),
    is_anonymous       BOOLEAN      NOT NULL DEFAULT FALSE,
    anonymous_alias    VARCHAR(64)  NOT NULL DEFAULT '',
    title              VARCHAR(200) NOT NULL,
    prefix             VARCHAR(32)  NOT NULL DEFAULT '',
    tags               TEXT[]       NOT NULL DEFAULT '{}',
    embedded_refs_json JSONB        NOT NULL DEFAULT '[]'::jsonb,
    poll_id            BIGINT,
    is_pinned          BOOLEAN      NOT NULL DEFAULT FALSE,
    pin_scope          VARCHAR(16)  NOT NULL DEFAULT 'NONE', -- NONE, BOARD, GLOBAL
    is_essence         BOOLEAN      NOT NULL DEFAULT FALSE,
    is_locked          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_sunk            BOOLEAN      NOT NULL DEFAULT FALSE,
    is_wiki            BOOLEAN      NOT NULL DEFAULT FALSE,
    slow_mode_seconds  INT          NOT NULL DEFAULT 0,
    solved_post_id     BIGINT,
    moderation_status  VARCHAR(24)  NOT NULL DEFAULT 'APPROVED', -- APPROVED, PENDING, HIDDEN
    view_count         BIGINT       NOT NULL DEFAULT 0,
    reply_count        INT          NOT NULL DEFAULT 0,
    like_count         INT          NOT NULL DEFAULT 0,
    last_post_number   INT          NOT NULL DEFAULT 1,
    last_replied_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_replied_by    BIGINT       REFERENCES users(id),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at         TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_forum_topics_board_bump ON forum_topics (board_id, is_pinned DESC, is_sunk ASC, last_replied_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_forum_topics_global_bump ON forum_topics (is_pinned DESC, last_replied_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_forum_topics_title_trgm ON forum_topics USING GIN (title gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_forum_topics_tags_gin ON forum_topics USING GIN (tags);

CREATE TABLE IF NOT EXISTS forum_posts (
    id                   BIGINT PRIMARY KEY,
    topic_id             BIGINT      NOT NULL REFERENCES forum_topics(id) ON DELETE CASCADE,
    post_number          INT         NOT NULL,
    author_user_id       BIGINT      NOT NULL REFERENCES users(id),
    is_anonymous         BOOLEAN     NOT NULL DEFAULT FALSE,
    anonymous_alias      VARCHAR(64) NOT NULL DEFAULT '',
    content_md           TEXT        NOT NULL,
    content_html         TEXT        NOT NULL DEFAULT '',
    reply_to_post_number INT,
    quote_excerpt        VARCHAR(300) NOT NULL DEFAULT '',
    like_count           INT         NOT NULL DEFAULT 0,
    is_wiki_editable     BOOLEAN     NOT NULL DEFAULT FALSE,
    moderation_status    VARCHAR(24) NOT NULL DEFAULT 'APPROVED',
    edit_count           INT         NOT NULL DEFAULT 0,
    last_edited_by       BIGINT      REFERENCES users(id),
    last_edited_at       TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at           TIMESTAMPTZ,
    UNIQUE (topic_id, post_number)
);
CREATE INDEX IF NOT EXISTS idx_forum_posts_topic_num ON forum_posts (topic_id, post_number ASC);
CREATE INDEX IF NOT EXISTS idx_forum_posts_author ON forum_posts (author_user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS forum_post_revisions (
    id                  BIGINT PRIMARY KEY,
    post_id             BIGINT       NOT NULL REFERENCES forum_posts(id) ON DELETE CASCADE,
    revision_number     INT          NOT NULL,
    editor_user_id      BIGINT       NOT NULL REFERENCES users(id),
    previous_content_md TEXT         NOT NULL,
    new_content_md      TEXT         NOT NULL,
    edit_reason         VARCHAR(200) NOT NULL DEFAULT '',
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_forum_post_revisions_post ON forum_post_revisions (post_id, revision_number DESC);

CREATE TABLE IF NOT EXISTS forum_post_likes (
    post_id    BIGINT      NOT NULL REFERENCES forum_posts(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_id)
);

CREATE TABLE IF NOT EXISTS forum_post_reactions (
    post_id       BIGINT      NOT NULL REFERENCES forum_posts(id) ON DELETE CASCADE,
    user_id       BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reaction_code VARCHAR(32) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_id, reaction_code)
);

CREATE TABLE IF NOT EXISTS forum_topic_read_states (
    topic_id              BIGINT      NOT NULL REFERENCES forum_topics(id) ON DELETE CASCADE,
    user_id               BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    last_read_post_number INT         NOT NULL DEFAULT 0,
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (topic_id, user_id)
);

CREATE TABLE IF NOT EXISTS forum_topic_subscriptions (
    topic_id   BIGINT      NOT NULL REFERENCES forum_topics(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    level      VARCHAR(16) NOT NULL DEFAULT 'NORMAL', -- WATCHING, TRACKING, NORMAL, MUTED
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (topic_id, user_id)
);

CREATE TABLE IF NOT EXISTS forum_bookmarks (
    id          BIGINT PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    topic_id    BIGINT       NOT NULL REFERENCES forum_topics(id) ON DELETE CASCADE,
    post_id     BIGINT       REFERENCES forum_posts(id) ON DELETE SET NULL,
    note        VARCHAR(300) NOT NULL DEFAULT '',
    remind_at   TIMESTAMPTZ,
    reminded_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_forum_bookmarks_user ON forum_bookmarks (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_forum_bookmarks_remind ON forum_bookmarks (remind_at) WHERE reminded_at IS NULL AND remind_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS forum_drafts (
    id         BIGINT PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    draft_key  VARCHAR(64)  NOT NULL,
    board_id   BIGINT       REFERENCES forum_boards(id) ON DELETE SET NULL,
    topic_id   BIGINT       REFERENCES forum_topics(id) ON DELETE CASCADE,
    title      VARCHAR(200) NOT NULL DEFAULT '',
    prefix     VARCHAR(32)  NOT NULL DEFAULT '',
    content_md TEXT         NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, draft_key)
);

CREATE TABLE IF NOT EXISTS forum_polls (
    id              BIGINT PRIMARY KEY,
    topic_id        BIGINT       NOT NULL REFERENCES forum_topics(id) ON DELETE CASCADE,
    question        VARCHAR(200) NOT NULL,
    options_json    JSONB        NOT NULL DEFAULT '[]'::jsonb,
    multiple_choice BOOLEAN      NOT NULL DEFAULT FALSE,
    closes_at       TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS forum_poll_votes (
    poll_id      BIGINT      NOT NULL REFERENCES forum_polls(id) ON DELETE CASCADE,
    user_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    option_index INT         NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (poll_id, user_id, option_index)
);

CREATE TABLE IF NOT EXISTS forum_user_trust_levels (
    user_id        BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    trust_level    INT         NOT NULL DEFAULT 0,
    topics_entered INT         NOT NULL DEFAULT 0,
    posts_read     INT         NOT NULL DEFAULT 0,
    likes_received INT         NOT NULL DEFAULT 0,
    posts_created  INT         NOT NULL DEFAULT 0,
    manual_locked  BOOLEAN     NOT NULL DEFAULT FALSE,
    computed_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Seed dynamic configs (zero hardcoding)
INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('feature.forum.enabled', 'true', 'BOOLEAN', 'FEATURE', 'Enable community forum module (boards, topics, posts)', true),
('forum.topic.title_max_length', '120', 'INTEGER', 'FORUM', 'Maximum forum topic title length', true),
('forum.post.content_max_length', '20000', 'INTEGER', 'FORUM', 'Maximum forum post markdown length', true),
('forum.post.edit_window_minutes', '1440', 'INTEGER', 'FORUM', 'Minutes allowed for authors to edit their own non-wiki posts', true),
('forum.reactions.allowed_codes', 'PAW,SPARKLE,HEART,CLAP,THINK,HUG', 'STRING', 'FORUM', 'Allowed reaction codes on forum posts', true),
('forum.slow_mode.max_seconds', '86400', 'INTEGER', 'FORUM', 'Maximum slow mode interval in seconds', false),
('forum.anonymous.alias_prefix', '匿名小兽#', 'STRING', 'FORUM', 'Prefix for anonymous post aliases', true),
('forum.drafts.max_per_user', '20', 'INTEGER', 'FORUM', 'Maximum saved forum drafts per user', false),
('forum.bookmarks.max_per_user', '200', 'INTEGER', 'FORUM', 'Maximum forum bookmarks per user', false),
('forum.hot.window_days', '7', 'INTEGER', 'FORUM', 'Sliding window in days for HOT forum topic sorting', true),
('forum.reward.topic_created_xp', '20', 'INTEGER', 'GROWTH', 'XP awarded when creating a forum topic', false),
('forum.reward.topic_created_points', '10', 'INTEGER', 'GROWTH', 'Points awarded when creating a forum topic', false),
('forum.reward.post_created_xp', '5', 'INTEGER', 'GROWTH', 'XP awarded when replying in a forum topic', false),
('forum.reward.post_created_points', '3', 'INTEGER', 'GROWTH', 'Points awarded when replying in a forum topic', false),
('forum.reward.solved_xp', '30', 'INTEGER', 'GROWTH', 'XP awarded when a post is accepted as the best answer', false),
('forum.reward.solved_points', '20', 'INTEGER', 'GROWTH', 'Points awarded when a post is accepted as the best answer', false),
('forum.trust.tl1_min_posts_read', '10', 'INTEGER', 'FORUM', 'Minimum posts read to reach Trust Level 1', true),
('forum.trust.tl1_min_posts_created', '2', 'INTEGER', 'FORUM', 'Minimum posts created to reach Trust Level 1', true),
('forum.trust.tl2_min_posts_read', '50', 'INTEGER', 'FORUM', 'Minimum posts read to reach Trust Level 2', true),
('forum.trust.tl2_min_likes_received', '5', 'INTEGER', 'FORUM', 'Minimum likes received to reach Trust Level 2', true),
('forum.trust.tl3_min_posts_read', '200', 'INTEGER', 'FORUM', 'Minimum posts read to reach Trust Level 3', true),
('forum.trust.tl3_min_likes_received', '20', 'INTEGER', 'FORUM', 'Minimum likes received to reach Trust Level 3', true),
('forum.trust.link_min_level', '1', 'INTEGER', 'FORUM', 'Minimum trust level required to post external HTTP/HTTPS links', true),
('forum.trust.wiki_edit_min_level', '1', 'INTEGER', 'FORUM', 'Minimum trust level required to edit wiki posts', true)
ON CONFLICT (config_key) DO NOTHING;

-- Seed default furry community boards
INSERT INTO forum_boards (id, slug, name, description, icon_key, sort_order, prefixes, min_trust_level, allow_anonymous, allow_polls, allow_wiki, allow_solved) VALUES
(2600001, 'general', '综合茶水间', '兽圈日常交流、扩列介绍与社区讨论', 'coffee', 10, ARRAY['闲聊','讨论','分享','公告'], 0, true, true, true, false),
(2600002, 'fursuit-craft', '兽装与手作', '毛坯制作、养护心得、打理技巧与装师交流', 'scissors', 20, ARRAY['教程','求助','养护','测评','WIP'], 0, false, true, true, true),
(2600003, 'conventions', '展会与Repo', '展会攻略、面基结伴、展后Repo与纯信息交流（严禁购票交易）', 'map-pin', 30, ARRAY['攻略','Repo','返图','面基'], 0, false, true, true, true),
(2600004, 'qa-help', '互助与百科', '社区使用问答、绘画技巧求助与协作Wiki百科', 'help-circle', 40, ARRAY['求助','百科','建议'], 0, false, true, true, true)
ON CONFLICT (slug) DO NOTHING;
