-- Index the list orders: posts newest first, comments oldest first, active rows only.
CREATE INDEX idx_post_list ON post (created_at DESC, post_id DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_comment_list ON comment (post_id, created_at, comment_id) WHERE deleted_at IS NULL;
