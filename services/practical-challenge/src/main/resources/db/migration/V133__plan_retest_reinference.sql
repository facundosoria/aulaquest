-- V133 reinference of the AI criteria of a global grading plan when a retest changes what they would see.
--
-- A retest of an attempt graded by a plan keeps the AI scores of the original run (policy KEEP). When the
-- professor asks for REINFER_CHANGED and the new sandbox run changed the facts the AI evaluator is shown, the
-- AI criteria are scored again. V93 and V95 stay as they are: they say that an inference is the original
-- operation of an item of the original run, and that an attempt has one publication. A reinference is a second
-- run of the same plan, of kind RETEST, that points to the run it corrects, owns its own items and its own
-- operations, and is never published by itself: its grade is a proposal that the professor confirms through the
-- retest batch, which appends a grade revision exactly as any other retest does.
--
-- Additive only. The unique index on the attempt becomes one that covers the original run only.

ALTER TABLE grading_plan_runs ADD COLUMN kind varchar(8) NOT NULL DEFAULT 'ORIGINAL'
    CHECK (kind IN ('ORIGINAL', 'RETEST'));
ALTER TABLE grading_plan_runs ADD COLUMN corrects_run_id uuid;
ALTER TABLE grading_plan_runs ADD COLUMN retest_regrade_id uuid;
ALTER TABLE grading_plan_runs ADD CONSTRAINT fk_grading_run_corrects
    FOREIGN KEY (corrects_run_id) REFERENCES grading_plan_runs (run_id);
ALTER TABLE grading_plan_runs ADD CONSTRAINT fk_grading_run_retest_regrade
    FOREIGN KEY (retest_regrade_id) REFERENCES attempt_regrades (regrade_id);
ALTER TABLE grading_plan_runs ADD CONSTRAINT ck_grading_run_kind CHECK (
    (kind = 'ORIGINAL' AND corrects_run_id IS NULL AND retest_regrade_id IS NULL)
    OR (kind = 'RETEST' AND corrects_run_id IS NOT NULL AND retest_regrade_id IS NOT NULL));

ALTER TABLE grading_plan_runs DROP CONSTRAINT uq_grading_plan_run_attempt;
CREATE UNIQUE INDEX uq_grading_plan_run_original ON grading_plan_runs (attempt_id) WHERE kind = 'ORIGINAL';
CREATE UNIQUE INDEX uq_grading_plan_run_retest ON grading_plan_runs (retest_regrade_id) WHERE kind = 'RETEST';

-- What the new sandbox run reported, which is all the AI evaluator is shown besides the frozen files, the
-- statement and the rubric: the identifier of the run and its counts. The reinference is needed only when they
-- differ from the ones of the original run.
ALTER TABLE attempt_regrade_plan_evidence ADD COLUMN sandbox_execution_id varchar(255);
ALTER TABLE attempt_regrade_plan_evidence ADD COLUMN tests_total integer CHECK (tests_total >= 0);
ALTER TABLE attempt_regrade_plan_evidence ADD COLUMN tests_passed integer CHECK (tests_passed >= 0);
ALTER TABLE attempt_regrade_plan_evidence ADD COLUMN tests_timed_out integer CHECK (tests_timed_out >= 0);

-- The reinference of an item: the run that scores its AI criteria again, and when the professor authorized the
-- spend. Spending is never implied by asking for the batch, because the number of calls is only known once the
-- sandbox answered.
ALTER TABLE challenge_retest_items ADD COLUMN plan_run_id uuid;
ALTER TABLE challenge_retest_items ADD COLUMN ai_authorized_by varchar(64);
ALTER TABLE challenge_retest_items ADD COLUMN ai_authorized_at timestamptz;
ALTER TABLE challenge_retest_items ADD CONSTRAINT fk_challenge_retest_items_plan_run
    FOREIGN KEY (plan_run_id) REFERENCES grading_plan_runs (run_id);
CREATE UNIQUE INDEX uq_challenge_retest_items_plan_run ON challenge_retest_items (plan_run_id)
    WHERE plan_run_id IS NOT NULL;
