-- The Practical identity a freeze was confirmed against. The academic digest alone cannot tell
-- that the Practical refs, ledger version or evaluation moved, so a CONFIRMED row now records
-- all of them. Additive: columns are nullable for every other state, and no CONFIRMED or LEGACY
-- row exists to rewrite (nothing wrote CONFIRMED rows before this migration).
ALTER TABLE challenge_publication_revision ADD COLUMN main_sha VARCHAR(64);
ALTER TABLE challenge_publication_revision ADD COLUMN tests_sha VARCHAR(64);
ALTER TABLE challenge_publication_revision ADD COLUMN ledger_version_id UUID;
ALTER TABLE challenge_publication_revision ADD COLUMN composition_sha256 VARCHAR(64);
ALTER TABLE challenge_publication_revision ADD COLUMN evaluation_sha256 VARCHAR(64);

ALTER TABLE challenge_publication_revision
    ADD CONSTRAINT chk_challenge_publication_revision_identity
        CHECK (status <> 'CONFIRMED'
            OR (main_sha IS NOT NULL AND tests_sha IS NOT NULL AND ledger_version_id IS NOT NULL
                AND composition_sha256 IS NOT NULL AND evaluation_sha256 IS NOT NULL));
