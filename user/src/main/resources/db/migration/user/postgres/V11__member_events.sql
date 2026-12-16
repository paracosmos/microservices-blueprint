-- Nicknames as in the Rust services (migrations/user V1) and the sign-up rules:
-- 1 to 50 characters, without control or invisible characters, trimmed.
-- Such characters are removed, longer names cut; a name left empty becomes
-- the default.
UPDATE users
   SET nickname = regexp_replace(
           regexp_replace(nickname,
               '[[:cntrl:]\u00AD\u034F\u061C\u115F\u1160\u180E\u200B-\u200F\u202A-\u202E\u2060-\u206F\u2800\u3164\uFE00-\uFE0F\uFEFF\uFFA0\uFFF9-\uFFFB\U0001D173-\U0001D17A\U000E0000-\U000E007F\U000E0100-\U000E01EF]',
               '', 'g'),
           '^\s+|\s+$', '', 'g')
 WHERE nickname IS NOT NULL;
UPDATE users SET nickname = regexp_replace(left(nickname, 50), '\s+$', '') WHERE char_length(nickname) > 50;
UPDATE users SET nickname = 'member' WHERE nickname IS NULL OR nickname = '';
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
