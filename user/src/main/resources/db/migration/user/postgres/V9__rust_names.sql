-- Table and column names of the Rust services (migrations/user in that repository).
ALTER TABLE users RENAME COLUMN user_id TO id;
ALTER TABLE users RENAME COLUMN name TO nickname;
ALTER TABLE users RENAME COLUMN password TO password_hash;
ALTER TABLE users ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE users ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE users ALTER COLUMN deleted_at TYPE TIMESTAMPTZ USING deleted_at AT TIME ZONE 'UTC';

-- A provider account must belong to one member before it becomes unique.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM provider GROUP BY provider_key, provider_uid HAVING COUNT(*) > 1) THEN
        RAISE EXCEPTION 'provider accounts linked to several members: see SELECT provider_key, provider_uid, '
            'array_agg(user_id) FROM provider GROUP BY 1, 2 HAVING COUNT(*) > 1';
    END IF;
    IF EXISTS (SELECT 1 FROM provider WHERE provider_key NOT IN ('G', 'A', 'L')) THEN
        RAISE EXCEPTION 'unknown provider_key values in provider';
    END IF;
END $$;

ALTER TABLE provider RENAME TO user_identities;
ALTER TABLE user_identities RENAME COLUMN provider_id TO id;
ALTER TABLE user_identities RENAME COLUMN provider_key TO provider;
ALTER TABLE user_identities ALTER COLUMN provider TYPE VARCHAR(20);
UPDATE user_identities
   SET provider = CASE provider WHEN 'G' THEN 'google' WHEN 'A' THEN 'apple' WHEN 'L' THEN 'local' END;
ALTER TABLE user_identities ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE user_identities ADD CONSTRAINT user_identities_provider_uid_key UNIQUE (provider, provider_uid);
DROP INDEX idx_provider_user_id_provider_key;
CREATE INDEX idx_user_identities_user ON user_identities (user_id);
ALTER TABLE user_identities RENAME CONSTRAINT provider_pkey TO user_identities_pkey;
ALTER TABLE user_identities RENAME CONSTRAINT provider_user_id_provider_key_key TO user_identities_user_id_provider_key;
ALTER TABLE user_identities RENAME CONSTRAINT fk_provider_user TO user_identities_user_id_fkey;
ALTER INDEX idx_users_active_user_id RENAME TO idx_users_active_id;

ALTER TABLE push_subscription RENAME TO push_subscriptions;
ALTER TABLE push_subscriptions RENAME COLUMN push_subscription_id TO id;
ALTER TABLE push_subscriptions ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE push_subscriptions ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER INDEX idx_push_sub_user_active RENAME TO idx_push_subscriptions_user_active;
ALTER TABLE push_subscriptions RENAME CONSTRAINT push_subscription_pkey TO push_subscriptions_pkey;
ALTER TABLE push_subscriptions RENAME CONSTRAINT push_subscription_endpoint_key TO push_subscriptions_endpoint_key;
