-- Transactional outbox: written in the same transaction as the change,
-- published to Redis Streams by a relay. Same table as the Rust services.
CREATE TABLE outbox_events (
    id           VARCHAR(36)  PRIMARY KEY,
    event_type   VARCHAR(100) NOT NULL,
    body         TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);
CREATE INDEX idx_outbox_pending ON outbox_events (published_at, created_at);
