-- Add /api/auth/** route entry to match GatewayRoutesConfig
INSERT INTO api_route (route_id, policy_id, route_name, path_pattern, target_uri, require_api_key)
VALUES (
    '20000000-0000-0000-0000-000000000004',
    '10000000-0000-0000-0000-000000000002',
    'auth-route',
    '/api/auth/**',
    'http://upstream-mock:8081',
    TRUE
)
ON CONFLICT (route_name) DO NOTHING;
