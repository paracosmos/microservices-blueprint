-- New ids are UUIDv7 strings (36 characters, RFC 9562), as in the Rust services.
-- Existing ULIDs (26 characters) stay valid; widening a VARCHAR keeps the rows as they are.
ALTER TABLE post ALTER COLUMN post_id TYPE VARCHAR(36);
ALTER TABLE post ALTER COLUMN user_id TYPE VARCHAR(36);
ALTER TABLE comment ALTER COLUMN comment_id TYPE VARCHAR(36);
ALTER TABLE comment ALTER COLUMN post_id TYPE VARCHAR(36);
ALTER TABLE comment ALTER COLUMN user_id TYPE VARCHAR(36);
ALTER TABLE files ALTER COLUMN file_id TYPE VARCHAR(36);
ALTER TABLE files ALTER COLUMN user_id TYPE VARCHAR(36);
ALTER TABLE files ALTER COLUMN related_id TYPE VARCHAR(36);
