CREATE TABLE bug_fix_previews (
    preview_id uuid NOT NULL PRIMARY KEY,
    challenge_id varchar(36) NOT NULL REFERENCES practical_challenges(practical_challenge_id),
    status varchar(16) NOT NULL,
    sandbox_execution_id varchar(100),
    repository_url varchar(1000) NOT NULL,
    course_id varchar(36),
    course_cohort_id varchar(36),
    creator_id varchar(36),
    language varchar(32),
    tests_commit_sha varchar(40),
    source_files text,
    failing_tests text,
    passing_tests text,
    reason varchar(1000),
    requested_at timestamp(6) with time zone NOT NULL,
    completed_at timestamp(6) with time zone,
    CONSTRAINT ck_bug_fix_preview_status CHECK (status IN ('PENDING', 'READY', 'INVALID', 'FAILED'))
);

CREATE INDEX ix_bug_fix_preview_challenge ON bug_fix_previews (challenge_id, requested_at);
CREATE UNIQUE INDEX ux_bug_fix_preview_execution ON bug_fix_previews (sandbox_execution_id);
