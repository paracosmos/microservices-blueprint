-- New ids are UUIDv7 strings (36 characters, RFC 9562), as in the Rust services.
-- Existing ULIDs (26 characters) stay valid; widening a VARCHAR keeps the rows as they are.
ALTER TABLE users ALTER COLUMN user_id TYPE VARCHAR(36);
ALTER TABLE provider ALTER COLUMN provider_id TYPE VARCHAR(36);
ALTER TABLE provider ALTER COLUMN user_id TYPE VARCHAR(36);
ALTER TABLE push_subscription ALTER COLUMN push_subscription_id TYPE VARCHAR(36);
ALTER TABLE push_subscription ALTER COLUMN user_id TYPE VARCHAR(36);
