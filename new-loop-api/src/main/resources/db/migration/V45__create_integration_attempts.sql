-- One row per send attempt to Café (spec 012), so the retry schedule can be verified.
CREATE TABLE integration_attempts (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    integration_log_id UUID NOT NULL REFERENCES integration_logs(id) ON DELETE CASCADE,
    attempted_at       TIMESTAMP NOT NULL,
    http_status        INTEGER,          -- null = no answer (timeout, connection refused)
    message            TEXT
);
CREATE INDEX idx_integration_attempts_log ON integration_attempts (integration_log_id, attempted_at);
