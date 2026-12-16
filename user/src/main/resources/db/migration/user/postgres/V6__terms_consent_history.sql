-- Terms versions and the consent history (GDPR Art. 7(1)), the same contract
-- as the Rust service. Operators add terms with SQL; published rows and
-- history rows cannot be updated.
ALTER TABLE terms RENAME COLUMN terms_id TO id;
ALTER TABLE terms RENAME COLUMN type TO kind;
ALTER TABLE terms ALTER COLUMN id TYPE VARCHAR(36);
ALTER TABLE terms ALTER COLUMN kind TYPE VARCHAR(20);
-- Stored times were UTC wall clock without a zone.
ALTER TABLE terms ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC';
ALTER TABLE terms ADD COLUMN version VARCHAR(20);
ALTER TABLE terms ADD COLUMN effective_at TIMESTAMPTZ;
-- Earlier rows become versions 1, 2, 3... of their kind, in creation order.
-- Rows created in one transaction share created_at; a microsecond apart keeps
-- (kind, effective_at) unique.
UPDATE terms t
   SET version = n.rn::TEXT,
       effective_at = t.created_at + (n.rn - 1) * INTERVAL '1 microsecond'
  FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY kind ORDER BY created_at, id) AS rn FROM terms) n
 WHERE n.id = t.id;
ALTER TABLE terms ALTER COLUMN version SET NOT NULL;
ALTER TABLE terms ALTER COLUMN effective_at SET NOT NULL;
ALTER TABLE terms ALTER COLUMN created_at DROP DEFAULT;
ALTER TABLE terms ALTER COLUMN required DROP DEFAULT;
ALTER TABLE terms DROP COLUMN updated_at;
ALTER TABLE terms ADD CONSTRAINT terms_kind_check CHECK (kind IN ('TOS', 'PRIVACY', 'MARKETING'));
ALTER TABLE terms ADD CONSTRAINT terms_kind_version_key UNIQUE (kind, version);
ALTER TABLE terms ADD CONSTRAINT terms_kind_effective_at_key UNIQUE (kind, effective_at);
DROP INDEX IF EXISTS idx_terms_type_created;

-- seq numbers a member's entries 1, 2, 3...; the newest per terms_id is the
-- current answer.
CREATE TABLE terms_consents (
    id          VARCHAR(36) PRIMARY KEY,
    user_id     VARCHAR(36) NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    seq         BIGINT      NOT NULL,
    terms_id    VARCHAR(36) NOT NULL REFERENCES terms (id),
    action      VARCHAR(10) NOT NULL CHECK (action IN ('agreed', 'withdrawn')),
    occurred_at TIMESTAMPTZ NOT NULL,
    UNIQUE (user_id, seq)
);
CREATE INDEX idx_terms_consents_user_terms ON terms_consents (user_id, terms_id, seq);

-- Earlier agreements become the first history entries.
INSERT INTO terms_consents (id, user_id, seq, terms_id, action, occurred_at)
SELECT md5(a.user_id || ':' || a.terms_id),
       a.user_id,
       ROW_NUMBER() OVER (PARTITION BY a.user_id ORDER BY a.updated_at, a.terms_id),
       a.terms_id,
       CASE WHEN a.agree THEN 'agreed' ELSE 'withdrawn' END,
       a.updated_at AT TIME ZONE 'UTC'
  FROM user_terms_agreement a
  JOIN users u ON u.user_id = a.user_id
  -- The old table had no foreign key to terms: rows of deleted terms are dropped.
  JOIN terms t ON t.id = a.terms_id;
DROP TABLE user_terms_agreement;

CREATE FUNCTION reject_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% rows are never updated', TG_TABLE_NAME;
END;
$$;
CREATE TRIGGER terms_no_update BEFORE UPDATE ON terms
    FOR EACH ROW EXECUTE FUNCTION reject_update();
CREATE TRIGGER terms_consents_no_update BEFORE UPDATE ON terms_consents
    FOR EACH ROW EXECUTE FUNCTION reject_update();
