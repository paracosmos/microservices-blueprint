-- Sends reach a member's latest subscriptions: every row gets an update time,
-- and the index serves that query (same columns as the Rust services).
UPDATE push_subscriptions SET created_at = COALESCE(created_at, updated_at, now()) WHERE created_at IS NULL;
UPDATE push_subscriptions SET updated_at = created_at WHERE updated_at IS NULL;
ALTER TABLE push_subscriptions ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE push_subscriptions ALTER COLUMN updated_at SET NOT NULL;
DROP INDEX idx_push_subscriptions_user_active;
CREATE INDEX idx_push_subscriptions_user_active ON push_subscriptions (user_id, active, updated_at, id);
