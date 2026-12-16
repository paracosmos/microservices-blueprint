-- Table and column names of the Rust services (migrations/board in that repository).
ALTER TABLE post RENAME TO posts;
ALTER TABLE posts RENAME COLUMN post_id TO id;
ALTER TABLE posts RENAME COLUMN user_id TO author_id;
ALTER TABLE posts ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE posts ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE posts ALTER COLUMN deleted_at TYPE TIMESTAMPTZ USING deleted_at AT TIME ZONE 'UTC';
ALTER INDEX idx_post_active_id RENAME TO idx_posts_active_id;
ALTER INDEX idx_post_list RENAME TO idx_posts_list;
ALTER TABLE posts RENAME CONSTRAINT post_pkey TO posts_pkey;

ALTER TABLE comment RENAME TO comments;
ALTER TABLE comments RENAME COLUMN comment_id TO id;
ALTER TABLE comments RENAME COLUMN user_id TO author_id;
ALTER TABLE comments RENAME COLUMN content TO body;
ALTER TABLE comments ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE comments ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE comments ALTER COLUMN deleted_at TYPE TIMESTAMPTZ USING deleted_at AT TIME ZONE 'UTC';
ALTER INDEX idx_comment_post_active_id RENAME TO idx_comments_post_active_id;
ALTER INDEX idx_comment_list RENAME TO idx_comments_list;
ALTER TABLE comments RENAME CONSTRAINT comment_pkey TO comments_pkey;

ALTER TABLE files RENAME COLUMN file_id TO id;
ALTER TABLE files RENAME COLUMN user_id TO owner_id;
ALTER TABLE files RENAME COLUMN file_size TO size;
