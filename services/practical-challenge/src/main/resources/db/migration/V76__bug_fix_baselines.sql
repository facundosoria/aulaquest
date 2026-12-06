-- Runs of the hidden tests of a bug-fixing challenge against its original, buggy code (one per
-- template and tests commit). The tests that fail here are the ones the student has to make pass.
-- Additive: a new table that no existing reader touches.
CREATE TABLE bug_fix_baselines (
    baseline_id uuid NOT NULL PRIMARY KEY,
    challenge_id varchar(36) NOT NULL REFERENCES practical_challenges(practical_challenge_id),
    template_commit_sha varchar(40) NOT NULL,
    tests_commit_sha varchar(40),
    status varchar(16) NOT NULL,
    sandbox_execution_id varchar(100),
    failing_tests text,
    passing_tests text,
    reason varchar(1000),
    requested_at timestamp(6) with time zone NOT NULL,
    completed_at timestamp(6) with time zone,
    CONSTRAINT ck_bug_fix_baseline_status CHECK (status IN ('PENDING', 'READY', 'INVALID', 'FAILED'))
);

-- The latest run of a challenge decides whether its attempts may start.
CREATE INDEX ix_bug_fix_baseline_challenge ON bug_fix_baselines (challenge_id, requested_at);
-- The sandbox answer names the run by its execution id.
CREATE UNIQUE INDEX ux_bug_fix_baseline_execution ON bug_fix_baselines (sandbox_execution_id);
