-- V182 a grade revision appended by a retest names its origin.
--
-- A retest appends its grade through the same grade adjustments as a professor, so the audit could not tell
-- the two apart: both stored MANUAL. The origin admits RETEST, which carries no recalculation (that column
-- names a bulk recalculation). The event to the Motor keeps its shape: the origin is local audit, not part of
-- the wire. No row is rewritten and no other column changes.

ALTER TABLE attempt_grade_adjustments DROP CONSTRAINT attempt_grade_adjustments_origin_check;
ALTER TABLE attempt_grade_adjustments DROP CONSTRAINT ck_attempt_grade_adjustments_origin;

ALTER TABLE attempt_grade_adjustments
    ADD CONSTRAINT ck_attempt_grade_adjustments_origin CHECK (
        origin IN ('MANUAL', 'RECALCULATION', 'RETEST')
        AND ((origin = 'RECALCULATION' AND recalculation_id IS NOT NULL)
            OR (origin <> 'RECALCULATION' AND recalculation_id IS NULL)));
