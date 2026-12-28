-- V27: Forum rich text (HTML + Markdown) dual-mode support

ALTER TABLE forum_posts
    ADD COLUMN IF NOT EXISTS content_format VARCHAR(16) NOT NULL DEFAULT 'MARKDOWN';

ALTER TABLE forum_drafts
    ADD COLUMN IF NOT EXISTS content_format VARCHAR(16) NOT NULL DEFAULT 'MARKDOWN';

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('forum.rich_text.enabled', 'true', 'BOOLEAN', 'FORUM', 'Allow HTML rich-text format in forum topics, replies, and drafts', true),
('forum.rich_text.allowed_image_hosts', '', 'STRING', 'FORUM', 'Optional CSV allowlist of image hosts in forum rich-text img tags (empty allows any http/https host)', false)
ON CONFLICT (config_key) DO NOTHING;
