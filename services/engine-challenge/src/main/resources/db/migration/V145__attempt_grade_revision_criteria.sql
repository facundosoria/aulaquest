-- Stores per-criterion or per-dimension breakdowns reported with practical grade revisions,
-- and tracks source calculation mismatches without altering original attempt_criterion_score rows.
CREATE TABLE attempt_grade_revision_criterion (
    revision_id UUID NOT NULL REFERENCES attempt_grade_revision (id),
    criterion_id VARCHAR(100) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    label TEXT,
    weight NUMERIC NOT NULL,
    effective_weight NUMERIC,
    score NUMERIC NOT NULL,
    contribution NUMERIC NOT NULL,
    minimum NUMERIC,
    minimum_met BOOLEAN,
    not_applicable BOOLEAN NOT NULL DEFAULT FALSE,
    capped BOOLEAN,
    source VARCHAR(32),
    PRIMARY KEY (revision_id, criterion_id)
);

ALTER TABLE attempt_grade_revision
    ADD COLUMN required_minimums_met BOOLEAN,
    ADD COLUMN source_mismatch BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN source_quality NUMERIC(6, 2),
    ADD COLUMN source_minimums_met BOOLEAN;
