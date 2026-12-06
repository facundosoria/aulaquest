-- A published practical challenge can be edited: every later freeze with other content appends the next revision
-- instead of being refused. Additive and forward only (V120 stays as it is): the rows that exist are revision 1,
-- the one-per-challenge constraint becomes one per challenge and revision number, and the rows stay append-only.
ALTER TABLE practical_publications ADD COLUMN revision_number integer NOT NULL DEFAULT 1;
ALTER TABLE practical_publications ALTER COLUMN revision_number DROP DEFAULT;
ALTER TABLE practical_publications ADD CONSTRAINT ck_practical_publication_revision_number
    CHECK (revision_number >= 1);
ALTER TABLE practical_publications DROP CONSTRAINT uk_practical_publication_challenge;
ALTER TABLE practical_publications ADD CONSTRAINT uk_practical_publication_revision
    UNIQUE (challenge_id, revision_number);
