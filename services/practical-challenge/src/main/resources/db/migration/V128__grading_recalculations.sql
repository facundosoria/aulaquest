-- V128 bulk grade recalculation of one challenge row, arithmetic only (challenge-pools.md, 7.3).
--
-- A recalculation recomputes the grade of every published AUTOMATIC attempt of a challenge row from the item
-- results that its original run already accepted. It never runs code, never calls an LLM and never touches the
-- sandbox, so only a plan version compatible with the original one (same items, sources, references, configuration
-- and minimums) can be applied. Each attempt is processed in its own transaction, under the attempt lock.
--
-- The header is created RUNNING, before its items, and becomes COMPLETED when the last attempt is processed.
-- The grade history is never edited: an applied change appends a revision with origin RECALCULATION.

CREATE TABLE grading_recalculations (
    id               uuid PRIMARY KEY,
    challenge_id     varchar(36) NOT NULL,
    plan_version_id  uuid NOT NULL,
    requested_by     varchar(64) NOT NULL,
    reason           varchar(1000) NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 1000),
    status           varchar(16) NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED')),
    affected_count   integer NOT NULL CHECK (affected_count >= 0),
    applied_count    integer NOT NULL DEFAULT 0 CHECK (applied_count >= 0),
    unchanged_count  integer NOT NULL DEFAULT 0 CHECK (unchanged_count >= 0),
    conflict_count   integer NOT NULL DEFAULT 0 CHECK (conflict_count >= 0),
    skipped_count    integer NOT NULL DEFAULT 0 CHECK (skipped_count >= 0),
    created_at       timestamptz NOT NULL,
    finished_at      timestamptz,
    CONSTRAINT fk_grading_recalculations_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT fk_grading_recalculations_plan FOREIGN KEY (plan_version_id, challenge_id)
        REFERENCES grading_plan_versions (plan_version_id, challenge_id)
);

-- One outcome per attempt and recalculation. CONFLICT waits for the teacher; RESOLVED keeps the decision.
CREATE TABLE grading_recalculation_items (
    recalculation_id uuid NOT NULL,
    attempt_id       varchar(36) NOT NULL,
    status           varchar(16) NOT NULL
        CHECK (status IN ('APPLIED', 'UNCHANGED', 'CONFLICT', 'SKIPPED', 'RESOLVED')),
    skip_reason      varchar(64),
    base_revision    integer CHECK (base_revision >= 0),
    previous_quality numeric(5,2) CHECK (previous_quality BETWEEN 0 AND 100),
    new_quality      numeric(5,2) CHECK (new_quality BETWEEN 0 AND 100),
    resolution       varchar(32) CHECK (resolution IN ('KEEP_MANUAL', 'TAKE_RECALCULATED')),
    resolved_by      varchar(64),
    resolved_at      timestamptz,
    PRIMARY KEY (recalculation_id, attempt_id),
    CONSTRAINT fk_grading_recalculation_items_header FOREIGN KEY (recalculation_id)
        REFERENCES grading_recalculations (id)
);

-- ALTER TABLE does not fire the row trigger of V86, and a constant default is not rewritten per row, so the
-- immutability of the existing rows is unchanged. Inserts of the new origin are allowed by that trigger.
ALTER TABLE attempt_grade_adjustments
    ADD COLUMN origin varchar(16) NOT NULL DEFAULT 'MANUAL' CHECK (origin IN ('MANUAL', 'RECALCULATION')),
    ADD COLUMN recalculation_id uuid,
    ADD CONSTRAINT fk_attempt_grade_adjustments_recalculation FOREIGN KEY (recalculation_id)
        REFERENCES grading_recalculations (id),
    ADD CONSTRAINT ck_attempt_grade_adjustments_origin CHECK (
        (origin = 'MANUAL' AND recalculation_id IS NULL)
        OR (origin = 'RECALCULATION' AND recalculation_id IS NOT NULL));
