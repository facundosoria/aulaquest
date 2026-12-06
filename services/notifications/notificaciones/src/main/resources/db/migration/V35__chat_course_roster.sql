-- Local roster of which students share a cohort. Chat does not own enrollments;
-- this table is filled from courses.events and is what eligibility reads.

CREATE TABLE chat_course_roster (
    course_cohort_id UUID NOT NULL,
    student_id UUID NOT NULL,
    phase VARCHAR(16) NOT NULL,
    PRIMARY KEY (course_cohort_id, student_id),
    CONSTRAINT ck_chat_course_roster_phase
        CHECK (phase IN ('ACTIVE', 'ARCHIVED', 'DISABLED'))
);

CREATE INDEX idx_chat_course_roster_student_phase
    ON chat_course_roster (student_id, phase);
