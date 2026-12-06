-- Records how a practical attempt was bound to one variant of a challenge pool:
-- the Motor challenge id it was opened with, the instant of the draw and the
-- candidate set the draw picked from. Nullable: attempts on a single-row
-- challenge and every historical row keep no draw.

ALTER TABLE attempts
    ADD COLUMN drawn_from_challenge_id varchar(255);

ALTER TABLE attempts
    ADD COLUMN drawn_at timestamp(6) with time zone;

ALTER TABLE attempts
    ADD COLUMN pool_revision text;

CREATE INDEX ix_attempts_student_drawn_challenge
    ON attempts (student_id, drawn_from_challenge_id);
