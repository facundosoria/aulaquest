-- G09-HU45: challenge course assignment and scheduled publication.
-- Enables assigning challenges to specific courses and automatic publication
-- when the scheduled publication date is reached.

CREATE TABLE challenge_course_assignment (
    id           UUID PRIMARY KEY,
    challenge_id UUID         NOT NULL REFERENCES challenge (id),
    course_id    UUID         NOT NULL,
    created_by   UUID         NOT NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at   TIMESTAMP,
    deleted_at   TIMESTAMP
);

CREATE INDEX idx_challenge_course_assignment_course_id ON challenge_course_assignment (course_id);
CREATE INDEX idx_challenge_course_assignment_challenge_id ON challenge_course_assignment (challenge_id);
CREATE UNIQUE INDEX uq_challenge_course_assignment_active ON challenge_course_assignment (challenge_id, course_id)
    WHERE deleted_at IS NULL;

ALTER TABLE challenge
    ADD COLUMN scheduled_publication_at TIMESTAMP WITH TIME ZONE NULL;

CREATE INDEX idx_challenge_scheduled_publication
    ON challenge (status, scheduled_publication_at)
    WHERE status = 'DRAFT' AND scheduled_publication_at IS NOT NULL;
