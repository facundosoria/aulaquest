-- G09-HU33: optional submission deadline per challenge version.
-- Versions are complete snapshots (G09-HU06), so the deadline lives on
-- challenge_version, not on challenge. Nullable: existing rows keep no
-- deadline, and without a deadline no submission is ever late.
ALTER TABLE challenge_version
    ADD COLUMN due_date TIMESTAMP NULL;
