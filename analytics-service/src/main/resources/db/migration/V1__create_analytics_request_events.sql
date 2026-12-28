CREATE TABLE analytics_request_events (
    request_id VARCHAR(36) NOT NULL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    route_id VARCHAR(100) NOT NULL,
    http_method VARCHAR(10) NOT NULL,
    response_status INTEGER NOT NULL,
    duration_ms BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL
);
CREATE INDEX idx_analytics_tenant_time ON analytics_request_events (organization_id, occurred_at);
CREATE INDEX idx_analytics_tenant_route_time ON analytics_request_events (organization_id, route_id, occurred_at);
