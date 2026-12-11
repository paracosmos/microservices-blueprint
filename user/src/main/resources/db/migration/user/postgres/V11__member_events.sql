-- Nicknames as in the Rust services (migrations/user V1): required, 1 to 50
-- characters. Members without one get the default; longer ones are cut.
UPDATE users SET nickname = 'member' WHERE nickname IS NULL OR btrim(nickname) = '';
UPDATE users SET nickname = left(btrim(nickname), 50) WHERE char_length(nickname) > 50;
ALTER TABLE users ALTER COLUMN nickname TYPE VARCHAR(50);
ALTER TABLE users ALTER COLUMN nickname SET NOT NULL;

-- Version of the member snapshot sent to other services (user.member.changed).
-- Grows by one with every published change; consumers keep the highest.
ALTER TABLE users ADD COLUMN profile_version BIGINT NOT NULL DEFAULT 0;

-- Transactional outbox: written in the same transaction as the change,
-- published to the broker by a relay.
CREATE TABLE outbox_events (
    id           VARCHAR(36)  PRIMARY KEY,
    event_type   VARCHAR(100) NOT NULL,
    body         TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);
CREATE INDEX idx_outbox_pending ON outbox_events (published_at, created_at);
