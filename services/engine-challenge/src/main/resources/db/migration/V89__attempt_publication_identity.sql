-- The publication an attempt was opened against. Additive and nullable: attempts opened before
-- this migration, with the publication revision gate disabled, or on theoretical challenges keep
-- NULL and behave exactly as before. The FK points at the immutable journal row, which also holds
-- the Practical identity (main_sha, tests_sha, ledger_version_id, composition and evaluation hashes).
ALTER TABLE attempt ADD COLUMN publication_freeze_id UUID;
ALTER TABLE attempt ADD COLUMN publication_id VARCHAR(255);
ALTER TABLE attempt ADD COLUMN publication_revision VARCHAR(255);

ALTER TABLE attempt
    ADD CONSTRAINT fk_attempt_publication_freeze
        FOREIGN KEY (publication_freeze_id) REFERENCES challenge_publication_revision (id);
