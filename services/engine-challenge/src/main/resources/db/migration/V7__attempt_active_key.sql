-- G09-HU07: database-enforced protection against concurrent active attempts.
ALTER TABLE attempt ADD COLUMN active_attempt_key VARCHAR(73);

ALTER TABLE attempt ADD CONSTRAINT uk_attempt_active_student_challenge
    UNIQUE (active_attempt_key);
