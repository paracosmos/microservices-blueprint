-- The administrators' list over all posts; idx_comments_list serves one post.
CREATE INDEX idx_comments_created_at ON comments (created_at, id);
