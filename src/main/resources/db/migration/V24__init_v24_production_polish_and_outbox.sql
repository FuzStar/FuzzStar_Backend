-- V24: Production Polish (P0/P1/P2) & Pluggable MQ / Transactional Outbox Suite

-- 1. Notification aggregation
ALTER TABLE notifications
    ADD COLUMN IF NOT EXISTS group_key VARCHAR(128) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS aggregate_count INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();
CREATE INDEX IF NOT EXISTS idx_notifications_group_key ON notifications (user_id, group_key, updated_at DESC);

-- 2. Comment likes & hot comment sorting
ALTER TABLE comments ADD COLUMN IF NOT EXISTS like_count INT NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS comment_likes (
    comment_id BIGINT NOT NULL REFERENCES comments(id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (comment_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_comments_artwork_hot ON comments (artwork_id, like_count DESC, id DESC) WHERE deleted_at IS NULL;

-- 3. Moderation task claim lock (prevent concurrent double-review)
ALTER TABLE moderation_tasks
    ADD COLUMN IF NOT EXISTS claimed_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS claimed_expires_at TIMESTAMPTZ;

-- 4. Transactional Outbox for reliable async MQ/Webhook delivery
CREATE TABLE IF NOT EXISTS domain_event_outbox (
    id            BIGINT PRIMARY KEY,
    topic         VARCHAR(128) NOT NULL,
    event_type    VARCHAR(64)  NOT NULL,
    routing_key   VARCHAR(128) NOT NULL DEFAULT '',
    payload_json  TEXT         NOT NULL,
    status        VARCHAR(24)  NOT NULL DEFAULT 'PENDING', -- PENDING, SENT, DEAD
    retry_count   INT          NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_error    VARCHAR(500) NOT NULL DEFAULT '',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    sent_at       TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_outbox_pending ON domain_event_outbox (status, next_retry_at, id);

-- 5. Dynamic configs (zero hardcoding)
INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('notification.aggregate.enabled', 'true', 'BOOLEAN', 'NOTIFICATION', 'Aggregate burst LIKE/BOOKMARK/REACTION notifications within window', false),
('notification.aggregate.window_minutes', '60', 'INTEGER', 'NOTIFICATION', 'Notification aggregation sliding window in minutes', false),
('moderation.task.claim_ttl_minutes', '10', 'INTEGER', 'MODERATION', 'Exclusive claim lock TTL in minutes for moderation queue tasks', false),
('penalty.ban.auto_hide_recent_days', '30', 'INTEGER', 'PENALTY', 'Days of recent public artworks to hide on ban when hideRecentContent=true', false),
('outbox.dispatcher.enabled', 'true', 'BOOLEAN', 'OPS', 'Enable scheduled transactional outbox dispatcher', false),
('outbox.dispatcher.max_retries', '5', 'INTEGER', 'OPS', 'Maximum outbox delivery retries before moving to DEAD letter', false),
('mq.provider', 'LOCAL_OUTBOX', 'STRING', 'OPS', 'Active MQ provider: LOCAL_OUTBOX, REDIS_STREAM, KAFKA, RABBITMQ, ROCKETMQ', false),
('mq.topic.prefix', 'fuzzstar.', 'STRING', 'OPS', 'Prefix applied to outbound MQ topics/streams', false),
('mq.redis_stream.maxlen', '10000', 'INTEGER', 'OPS', 'Approximate MAXLEN trim limit for Redis Stream MQ', false),
('mq.kafka.bootstrap_servers', '', 'STRING', 'OPS', 'Reserved Kafka bootstrap servers', false),
('mq.rabbitmq.uri', '', 'STRING', 'OPS', 'Reserved RabbitMQ AMQP URI', false),
('mq.rocketmq.namesrv_addr', '', 'STRING', 'OPS', 'Reserved RocketMQ NameServer address', false),
('performance.counter_buffer.enabled', 'false', 'BOOLEAN', 'OPS', 'Buffer artwork like counters in Redis before flushing to PostgreSQL', false)
ON CONFLICT (config_key) DO NOTHING;
