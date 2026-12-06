-- Migration: V101__create_wellbeing_daily_snapshot.sql
-- Description: One wellbeing point per student, course and day. It feeds the seven-day trend and
-- the weekly score/XP comparison. The history starts with this migration; old days are not rebuilt.

CREATE TABLE wellbeing_daily_snapshot (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    snapshot_date DATE NOT NULL,
    score INTEGER NOT NULL,
    state VARCHAR(10) NOT NULL,
    xp_total BIGINT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id, snapshot_date),
    CONSTRAINT ck_wellbeing_daily_snapshot_score CHECK (score BETWEEN 0 AND 100),
    CONSTRAINT ck_wellbeing_daily_snapshot_state CHECK (state IN ('TRISTE', 'NEUTRO', 'FELIZ'))
);

CREATE INDEX idx_wellbeing_daily_snapshot_student_course
    ON wellbeing_daily_snapshot (student_id, course_id, snapshot_date DESC);
