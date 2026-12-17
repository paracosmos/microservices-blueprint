-- The administrators' list, newest first; files from before this column have no time.
CREATE INDEX idx_files_created_at ON files (created_at DESC NULLS LAST, id DESC);
