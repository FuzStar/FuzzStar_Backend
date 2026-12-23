-- V18: Developer Webhook delivery logs & closeout configs

CREATE TABLE developer_webhook_deliveries (
    id            BIGINT PRIMARY KEY,
    app_id        BIGINT       NOT NULL REFERENCES developer_apps(id) ON DELETE CASCADE,
    event_type    VARCHAR(64)  NOT NULL,
    target_url    VARCHAR(500) NOT NULL,
    payload_json  JSONB        NOT NULL DEFAULT '{}'::jsonb,
    http_status   INT,
    success       BOOLEAN      NOT NULL DEFAULT FALSE,
    attempt_count INT          NOT NULL DEFAULT 1,
    error_message VARCHAR(500) NOT NULL DEFAULT '',
    delivered_at  TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_dev_webhook_deliveries_app ON developer_webhook_deliveries (app_id, created_at DESC);

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('developer.webhook.enabled', 'true', 'BOOLEAN', 'DEVELOPER', 'Enable outbound HMAC-signed developer app webhooks', false),
('developer.webhook.max_retries', '3', 'INTEGER', 'DEVELOPER', 'Maximum delivery attempts for failed developer webhooks', false)
ON CONFLICT (config_key) DO NOTHING;
