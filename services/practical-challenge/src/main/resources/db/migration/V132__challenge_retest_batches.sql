-- V132 retest of submitted attempts after the tests of a challenge changed.
--
-- A professor who corrects a test of a challenge can send the attempts that were already submitted to be
-- graded again against the new tests. The frozen submission is not touched: a retest is one more row of
-- attempt_regrades that runs the same files, so it reuses the runners, the pending wait and the sandbox
-- result handler of the teacher re-correction. It never changes engine_corrections nor the grade by itself.
-- The grade changes only when the professor confirms the batch, and then each change is appended as a grade
-- adjustment (a new grade revision) that reaches the Motor as CHALLENGE_GRADE_RECTIFIED.
--
-- Additive only: V59, V60 and V85 are already applied elsewhere and stay as they are.

-- A retest has no code review and no suggestions applied; the foreign key to the review stays for the rows
-- that do have one.
ALTER TABLE attempt_regrades ALTER COLUMN code_review_id DROP NOT NULL;

CREATE TABLE challenge_retest_batches (
    batch_id         uuid PRIMARY KEY,
    organization_id  uuid NOT NULL,
    challenge_id     varchar(36) NOT NULL,
    tests_sha        varchar(64) NOT NULL,
    reason           text NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 2000),
    requested_by     varchar(64) NOT NULL,
    requested_at     timestamptz NOT NULL,
    idempotency_key  varchar(64) NOT NULL,
    request_hash     varchar(64) NOT NULL,
    llm_policy       varchar(16) NOT NULL CHECK (llm_policy IN ('KEEP', 'REINFER_CHANGED')),
    rubric_mode      varchar(8) NOT NULL CHECK (rubric_mode IN ('PINNED', 'CURRENT')),
    confirmed_by     varchar(64),
    confirmed_at     timestamptz,
    CONSTRAINT fk_challenge_retest_batches_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT uq_challenge_retest_batches_key UNIQUE (challenge_id, idempotency_key)
);

CREATE INDEX ix_challenge_retest_batches_org
    ON challenge_retest_batches (organization_id, requested_at DESC);

CREATE TABLE challenge_retest_items (
    item_id           uuid PRIMARY KEY,
    batch_id          uuid NOT NULL,
    organization_id   uuid NOT NULL,
    attempt_id        varchar(36) NOT NULL,
    grading_kind      varchar(8) NOT NULL CHECK (grading_kind IN ('ENGINE', 'PLAN', 'FIRST')),
    status            varchar(16) NOT NULL CHECK (status IN ('QUEUED', 'CLAIMED', 'DISPATCHED', 'SKIPPED',
        'FAILED', 'UNCHANGED', 'APPLIED', 'SUPERSEDED', 'EXCLUDED', 'CONFLICT', 'GRADED')),
    reason_code       varchar(32),
    previous_quality  numeric(5,2) CHECK (previous_quality BETWEEN 0 AND 100),
    previous_revision integer,
    regrade_id        uuid,
    correction_id     uuid,
    adjustment_id     uuid,
    claimed_at        timestamptz,
    CONSTRAINT fk_challenge_retest_items_batch FOREIGN KEY (batch_id)
        REFERENCES challenge_retest_batches (batch_id),
    CONSTRAINT uq_challenge_retest_items_attempt UNIQUE (batch_id, attempt_id)
);

-- The worker reads the queued items oldest first and the claims that were left behind.
CREATE INDEX ix_challenge_retest_items_status
    ON challenge_retest_items (status, claimed_at);

CREATE INDEX ix_challenge_retest_items_regrade
    ON challenge_retest_items (regrade_id) WHERE regrade_id IS NOT NULL;

-- The references a retest run of a bug-fixing or refactoring attempt is graded with: the template the attempt
-- started from, the tests the challenge has now and the ready baseline of that pair. They differ from the ones pinned to the attempt
-- when it started, and the sandbox answer arrives later, so they are stored with the run. Commits and an
-- identifier only.
CREATE TABLE attempt_regrade_references (
    regrade_id    uuid PRIMARY KEY,
    kind          varchar(12) NOT NULL CHECK (kind IN ('BUG_FIX', 'REFACTORING')),
    template_sha  varchar(40) NOT NULL,
    tests_sha     varchar(40) NOT NULL,
    baseline_id   uuid NOT NULL,
    CONSTRAINT fk_attempt_regrade_references_regrade FOREIGN KEY (regrade_id)
        REFERENCES attempt_regrades (regrade_id)
);

-- The rubric a retest run of an attempt is graded with when the professor chose the current one of the challenge
-- instead of the one pinned to the attempt when it started. The sandbox answer arrives later, so the identifier is
-- stored with the run. An identifier only.
CREATE TABLE attempt_regrade_profiles (
    regrade_id            uuid PRIMARY KEY,
    evaluation_profile_id uuid NOT NULL,
    CONSTRAINT fk_attempt_regrade_profiles_regrade FOREIGN KEY (regrade_id)
        REFERENCES attempt_regrades (regrade_id)
);

-- The measurements of the deterministic criteria of a global grading plan, taken from the sandbox answer of a
-- retest while that answer is at hand. The grade of a plan attempt is a weighted sum of criteria, so it is
-- computed from these and from the scores the AI evaluator already gave, instead of from the single quality
-- the engine would compute. The row belongs to its re-correction, which carries the attempt and the
-- organization through the batch item that points at it; it holds scores and states only, never source code.
CREATE TABLE attempt_regrade_plan_evidence (
    regrade_id    uuid PRIMARY KEY,
    item_results  text NOT NULL,
    recorded_at   timestamptz NOT NULL,
    CONSTRAINT fk_attempt_regrade_plan_evidence_regrade FOREIGN KEY (regrade_id)
        REFERENCES attempt_regrades (regrade_id)
);
