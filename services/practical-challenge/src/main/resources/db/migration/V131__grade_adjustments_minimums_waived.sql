-- V131 a professor can waive the required minimums of a global plan attempt in a grade adjustment.
--
-- The Motor fails an attempt whose CHALLENGE_CORRECTED carried required_minimums_met = false, whatever its
-- grade, and a grade-only revision cannot change that. A professor may now waive those minimums in a grade
-- adjustment: CHALLENGE_GRADE_RECTIFIED carries minimums_waived = true and the Motor takes the verdict from the
-- grade alone. The original fact stays false everywhere; the waiver is a decision of each revision.
--
-- attempt_published_grades keeps the minimum fact announced with the first graded correction, so an adjustment
-- accepts the waiver only when the Motor closed the attempt with failed minimums. It is null when no fact was
-- announced (an attempt without a global plan, or a plan closure without a grade). Rows announced before this
-- column existed keep null and cannot be waived; there are no real users yet, so they are not backfilled.
--
-- The immutability trigger of attempt_grade_adjustments is a row trigger and seals the new column too.

ALTER TABLE attempt_published_grades ADD COLUMN required_minimums_met boolean;

ALTER TABLE attempt_grade_adjustments ADD COLUMN minimums_waived boolean NOT NULL DEFAULT false;
