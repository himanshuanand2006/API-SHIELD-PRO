-- API Shield Pro PostgreSQL Schema (Matches Figure 8.4 ER Diagram)

CREATE TABLE IF NOT EXISTS admin_user (
    user_id       UUID PRIMARY KEY,
    username      VARCHAR(64) NOT NULL UNIQUE,
    email         VARCHAR(120) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(32) NOT NULL DEFAULT 'ADMIN',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS rate_limit_policy (
    policy_id      UUID PRIMARY KEY,
    created_by     UUID REFERENCES admin_user(user_id) ON DELETE SET NULL,
    policy_name    VARCHAR(80) NOT NULL UNIQUE,
    algorithm      VARCHAR(32) NOT NULL CHECK (algorithm IN ('TOKEN_BUCKET', 'SLIDING_WINDOW')),
    max_requests   INTEGER NOT NULL CHECK (max_requests > 0),
    window_seconds INTEGER NOT NULL CHECK (window_seconds > 0),
    burst_capacity INTEGER NOT NULL CHECK (burst_capacity > 0),
    refill_rate    DOUBLE PRECISION NOT NULL CHECK (refill_rate > 0),
    is_active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS api_route (
    route_id        UUID PRIMARY KEY,
    policy_id       UUID NOT NULL REFERENCES rate_limit_policy(policy_id),
    route_name      VARCHAR(80) NOT NULL UNIQUE,
    path_pattern    VARCHAR(200) NOT NULL,
    target_uri      VARCHAR(255) NOT NULL,
    require_api_key BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS api_key (
    key_id      UUID PRIMARY KEY,
    policy_id   UUID NOT NULL REFERENCES rate_limit_policy(policy_id),
    key_prefix  VARCHAR(16) NOT NULL,
    key_hash    VARCHAR(128) NOT NULL UNIQUE,
    client_name VARCHAR(100) NOT NULL,
    status      VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    expires_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ip_rule (
    rule_id    UUID PRIMARY KEY,
    created_by UUID REFERENCES admin_user(user_id) ON DELETE SET NULL,
    cidr_or_ip VARCHAR(64) NOT NULL,
    rule_type  VARCHAR(16) NOT NULL CHECK (rule_type IN ('ALLOW', 'BLOCK')),
    reason     VARCHAR(255),
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS security_event (
    event_id    BIGSERIAL PRIMARY KEY,
    key_id      UUID REFERENCES api_key(key_id) ON DELETE SET NULL,
    route_id    UUID REFERENCES api_route(route_id) ON DELETE SET NULL,
    client_ip   VARCHAR(45) NOT NULL,
    http_method VARCHAR(16) NOT NULL,
    request_path VARCHAR(255) NOT NULL,
    event_type  VARCHAR(48) NOT NULL,
    status_code SMALLINT NOT NULL,
    rule_triggered VARCHAR(120),
    detected_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS request_log (
    log_id        BIGSERIAL PRIMARY KEY,
    key_id        UUID REFERENCES api_key(key_id) ON DELETE SET NULL,
    route_id      UUID REFERENCES api_route(route_id) ON DELETE SET NULL,
    client_ip     VARCHAR(45) NOT NULL,
    http_method   VARCHAR(16) NOT NULL,
    status_code   INTEGER NOT NULL,
    latency_ms    INTEGER NOT NULL,
    rate_decision VARCHAR(24) NOT NULL,
    logged_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_security_event_detected ON security_event (detected_at DESC);
CREATE INDEX IF NOT EXISTS idx_security_event_ip ON security_event (client_ip);
CREATE INDEX IF NOT EXISTS idx_request_log_logged ON request_log (logged_at DESC);

-- Default seed policies & e-commerce routes
INSERT INTO admin_user (user_id, username, email, password_hash, role)
VALUES ('00000000-0000-0000-0000-000000000001', 'admin', 'admin@apishield.local',
        'seed-placeholder-replace-on-prod', 'ADMIN')
ON CONFLICT (username) DO NOTHING;

INSERT INTO rate_limit_policy (policy_id, created_by, policy_name, algorithm, max_requests, window_seconds, burst_capacity, refill_rate, is_active)
VALUES
  ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001',
   'standard-catalog', 'TOKEN_BUCKET', 60, 60, 20, 5.0, TRUE),
  ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001',
   'checkout-strict', 'SLIDING_WINDOW', 10, 60, 10, 1.0, TRUE)
ON CONFLICT (policy_name) DO NOTHING;

INSERT INTO api_route (route_id, policy_id, route_name, path_pattern, target_uri, require_api_key)
VALUES
  ('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001',
   'products-route', '/api/products/**', 'http://upstream-mock:8081', TRUE),
  ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002',
   'orders-route', '/api/orders/**', 'http://upstream-mock:8081', TRUE),
  ('20000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000002',
   'payments-route', '/api/payments/**', 'http://upstream-mock:8081', TRUE)
ON CONFLICT (route_name) DO NOTHING;
