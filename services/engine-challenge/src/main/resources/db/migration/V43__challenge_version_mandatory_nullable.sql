-- G09-HU39: agnostic challenge catalog. Mandatory no longer belongs to the
-- academic definition; new versions store NULL. Historical rows keep their
-- values. Never edit this file; add a new migration for corrections.
ALTER TABLE challenge_version ALTER COLUMN mandatory DROP NOT NULL;
ALTER TABLE challenge_version ALTER COLUMN mandatory DROP DEFAULT;
