-- V207 a grade revision appended by the integrity sanction names its origin.
--
-- When the capture of the IDE is proven disabled, the platform appends a 0.00 revision on its own. The origin
-- admits INTEGRITY, which carries no recalculation, like MANUAL and RETEST. The event to the Motor keeps its
-- shape: the origin is local audit. No row is rewritten and no other column changes.

ALTER TABLE attempt_grade_adjustments DROP CONSTRAINT ck_attempt_grade_adjustments_origin;

ALTER TABLE attempt_grade_adjustments
    ADD CONSTRAINT ck_attempt_grade_adjustments_origin CHECK (
        origin IN ('MANUAL', 'RECALCULATION', 'RETEST', 'INTEGRITY')
        AND ((origin = 'RECALCULATION' AND recalculation_id IS NOT NULL)
            OR (origin <> 'RECALCULATION' AND recalculation_id IS NULL)));
