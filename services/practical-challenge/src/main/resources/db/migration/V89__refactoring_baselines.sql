-- Runs of the hidden regression suite and the static analyzer against the starter of a
-- refactoring challenge (one per template and tests commit). Additive: a new table that no
-- existing reader touches, plus nullable columns on existing tables.
CREATE TABLE refactoring_baselines (
    baseline_id uuid NOT NULL PRIMARY KEY,
    challenge_id varchar(36) NOT NULL REFERENCES practical_challenges(practical_challenge_id),
    template_commit_sha varchar(40) NOT NULL,
    tests_commit_sha varchar(40) NOT NULL,
    status varchar(16) NOT NULL,
    sandbox_execution_id varchar(100),
    complexity_score numeric(5, 2),
    style_score numeric(5, 2),
    cyclomatic_complexity integer,
    max_nesting_depth integer,
    complexity_issue_count integer,
    style_issue_count integer,
    policy_hash varchar(64),
    policy_json text,
    failing_tests text,
    passing_tests text,
    reason varchar(1000),
    requested_at timestamp(6) with time zone NOT NULL,
    dispatch_started_at timestamp(6) with time zone,
    recovery_requested_at timestamp(6) with time zone,
    completed_at timestamp(6) with time zone,
    version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_refactoring_baseline_status CHECK (status IN ('PENDING', 'READY', 'INVALID', 'FAILED'))
);

-- The latest run of a challenge decides whether its attempts may start.
CREATE INDEX ix_refactoring_baseline_challenge ON refactoring_baselines (challenge_id, requested_at);
-- The sandbox answer names the run by its execution id.
CREATE UNIQUE INDEX ux_refactoring_baseline_execution ON refactoring_baselines (sandbox_execution_id);

-- Runs of the hidden regression suite and the static analyzer against an unsaved editor draft.
CREATE TABLE refactoring_previews (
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
    complexity_score numeric(5, 2),
    style_score numeric(5, 2),
    cyclomatic_complexity integer,
    max_nesting_depth integer,
    complexity_issue_count integer,
    style_issue_count integer,
    failing_tests text,
    passing_tests text,
    reason varchar(1000),
    requested_at timestamp(6) with time zone NOT NULL,
    completed_at timestamp(6) with time zone,
    version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_refactoring_preview_status CHECK (status IN ('PENDING', 'READY', 'INVALID', 'FAILED'))
);

CREATE INDEX ix_refactoring_preview_challenge ON refactoring_previews (challenge_id, requested_at);
CREATE UNIQUE INDEX ux_refactoring_preview_execution ON refactoring_previews (sandbox_execution_id);

-- Keep the exact refactoring baseline an attempt was graded against.
ALTER TABLE attempt_template_bindings ADD COLUMN refactoring_baseline_id uuid
    REFERENCES refactoring_baselines(baseline_id);
ALTER TABLE attempt_template_bindings ADD COLUMN refactoring_tests_commit_sha varchar(40);
CREATE INDEX ix_attempt_template_bindings_refactoring_baseline
    ON attempt_template_bindings (refactoring_baseline_id);

ALTER TABLE engine_corrections ADD COLUMN evaluated_refactoring_baseline_id uuid
    REFERENCES refactoring_baselines(baseline_id);
CREATE INDEX ix_engine_corrections_refactoring_baseline
    ON engine_corrections (evaluated_refactoring_baseline_id);
ALTER TABLE engine_corrections ADD COLUMN refactoring_evidence text;

-- Structural static metrics are persisted with the dimension rows so an
-- asynchronous correction can rebuild the same refactoring evidence it saw at
-- submission time. They are nullable for rows written before this migration and
-- for dimensions that do not carry them.
ALTER TABLE correction_dimensions ADD COLUMN cyclomatic_complexity integer;
ALTER TABLE correction_dimensions ADD COLUMN max_nesting_depth integer;
-- A source set that could not be parsed has no trustworthy maintainability
-- metrics; the flag keeps the correction from presenting a misleading score.
ALTER TABLE correction_dimensions ADD COLUMN parse_failure boolean NOT NULL DEFAULT false;

-- Commit of the template a refactoring author preview was requested for, plus
-- the dispatch and recovery leases that keep duplicate events idempotent.
ALTER TABLE refactoring_previews ADD COLUMN template_commit_sha varchar(40);
ALTER TABLE refactoring_previews ADD COLUMN dispatch_started_at timestamp(6) with time zone;
ALTER TABLE refactoring_previews ADD COLUMN recovery_requested_at timestamp(6) with time zone;

-- One pending run per template/tests pair: concurrent saves cannot duplicate
-- the sandbox work, while explicit reruns remain possible once the previous run
-- reaches a terminal state.
CREATE UNIQUE INDEX ux_refactoring_baseline_pending
    ON refactoring_baselines (challenge_id, template_commit_sha, tests_commit_sha)
    WHERE status = 'PENDING';
