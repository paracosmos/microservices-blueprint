-- The photo a member uploaded; a provider's photo link is user_identities.provider_picture.
-- user_id names a member without a constraint: the row outlives a purged member until its file is deleted.
CREATE TABLE user_avatars (
    user_id    VARCHAR(36)   PRIMARY KEY,
    url        VARCHAR(2048) NOT NULL,
    -- False while the file may not be stored; such a photo is not shown.
    ready      BOOLEAN       NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    updated_at TIMESTAMPTZ   NOT NULL
);
