CREATE TABLE vpcr_submission_grade (
    id UUID PRIMARY KEY,
    submission_id UUID NOT NULL,
    attempt_id VARCHAR(36) NOT NULL,
    revision INTEGER NOT NULL,
    source VARCHAR(16) NOT NULL,
    quality NUMERIC(5,2) NOT NULL,
    algorithm_version VARCHAR(32) NOT NULL,
    details TEXT,
    graded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    graded_by VARCHAR(128),
    CONSTRAINT fk_vpcr_submission_grade_submission
        FOREIGN KEY (submission_id) REFERENCES vpcr_submission(id),
    CONSTRAINT uq_vpcr_submission_grade_revision UNIQUE (attempt_id, revision),
    CONSTRAINT ck_vpcr_submission_grade_source CHECK (source IN ('AUTOMATIC', 'MANUAL')),
    CONSTRAINT ck_vpcr_submission_grade_quality CHECK (quality >= 0 AND quality <= 100),
    CONSTRAINT ck_vpcr_submission_grade_revision CHECK (revision > 0)
);

CREATE INDEX ix_vpcr_submission_grade_attempt
    ON vpcr_submission_grade(attempt_id);
