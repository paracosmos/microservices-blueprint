-- The administrators' list: deleted posts included, so the partial idx_posts_list does not serve it.
CREATE INDEX idx_posts_created_at ON posts (created_at, id);
