-- Sections a student has already unlocked. Append-only: raising a threshold
-- later must not lock them again (HU-13 CA4, RF-CFG-06).

CREATE TABLE section_unlock (
    id          UUID PRIMARY KEY,
    student_id  UUID NOT NULL,
    section_id  UUID NOT NULL REFERENCES section (id),
    unlocked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_section_unlock UNIQUE (student_id, section_id)
);
