-- The statement and the challenge commit the student was given when the attempt started, so a
-- reviewer reads what the student saw and not what a teacher edited later. Attempts created before
-- this migration keep NULL, meaning "version not recorded": they are never filled with the current text.
ALTER TABLE attempts ADD COLUMN statement_at_start text;
ALTER TABLE attempts ADD COLUMN challenge_sha_at_start varchar(64);
