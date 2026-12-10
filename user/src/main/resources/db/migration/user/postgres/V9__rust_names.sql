-- Table and column names of the Rust services (migrations/user in that repository).
ALTER TABLE users RENAME COLUMN user_id TO id;
ALTER TABLE users RENAME COLUMN name TO nickname;
ALTER TABLE users RENAME COLUMN password TO password_hash;
ALTER TABLE users ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE users ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE users ALTER COLUMN deleted_at TYPE TIMESTAMPTZ USING deleted_at AT TIME ZONE 'UTC';

ALTER TABLE provider RENAME TO user_identities;
ALTER TABLE user_identities RENAME COLUMN provider_id TO id;
ALTER TABLE user_identities RENAME COLUMN provider_key TO provider;
ALTER TABLE user_identities ALTER COLUMN provider TYPE VARCHAR(20);
UPDATE user_identities
   SET provider = CASE provider WHEN 'G' THEN 'google' WHEN 'A' THEN 'apple' ELSE 'local' END;
ALTER TABLE user_identities ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE user_identities ADD CONSTRAINT user_identities_provider_uid_key UNIQUE (provider, provider_uid);
ALTER INDEX idx_provider_user_id_provider_key RENAME TO idx_user_identities_user;

ALTER TABLE push_subscription RENAME TO push_subscriptions;
ALTER TABLE push_subscriptions RENAME COLUMN push_subscription_id TO id;
ALTER TABLE push_subscriptions ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE push_subscriptions ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER INDEX idx_push_sub_user_active RENAME TO idx_push_subscriptions_user_active;
