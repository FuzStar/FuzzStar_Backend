-- V36: Pluggable Recommendation Engine SPI (Chronological, Explainable Trend, Personalized Score, External Service)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('feed.recommendation.strategy', 'PERSONALIZED_SCORE', 'STRING', 'FEED', 'Feed ranking strategy: CHRONOLOGICAL | EXPLAINABLE_TREND | PERSONALIZED_SCORE | EXTERNAL_SERVICE', true, NOW()),
  ('feed.recommendation.allow_user_opt_out', 'true', 'BOOLEAN', 'FEED', 'Allow users to opt out and lock pure chronological feed', true, NOW()),
  ('feed.recommendation.ab_personalized_percent', '100', 'INTEGER', 'FEED', 'A/B rollout percentage (0-100) for personalized feed strategy', false, NOW()),
  ('feed.recommendation.weights_json', '{"like":2.0,"comment":3.0,"bookmark":2.5,"tagMatch":5.0,"followBoost":4.0,"decayGravity":1.5}', 'JSON', 'FEED', 'Configurable scoring weights and decay gravity for trend/personalized ranking', false, NOW()),
  ('feed.recommendation.diversity.max_per_author_in_page', '2', 'INTEGER', 'FEED', 'Maximum items from the same author in a single ranked page', false, NOW()),
  ('feed.recommendation.cold_start.boost_hours', '12', 'INTEGER', 'FEED', 'Hours during which newly published items receive a cold-start boost', false, NOW()),
  ('feed.recommendation.external_url', '', 'STRING', 'FEED', 'Optional HTTPS external recommendation service URL', false, NOW()),
  ('feed.recommendation.timeout_ms', '300', 'INTEGER', 'FEED', 'Timeout in ms before falling back to CHRONOLOGICAL', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS user_interest_signals (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    signal_type VARCHAR(24) NOT NULL,
    target_key VARCHAR(120) NOT NULL,
    weight DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, signal_type, target_key)
);
CREATE INDEX IF NOT EXISTS idx_user_interest_signals_user ON user_interest_signals (user_id, weight DESC);

CREATE TABLE IF NOT EXISTS recommendation_exposures (
    id BIGINT PRIMARY KEY,
    user_id BIGINT REFERENCES users(id) ON DELETE CASCADE,
    item_type VARCHAR(32) NOT NULL,
    item_id BIGINT NOT NULL,
    strategy VARCHAR(32) NOT NULL,
    score DOUBLE PRECISION NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_rec_exposures_user ON recommendation_exposures (user_id, created_at DESC);
