-- A grade revision may waive the failed required minimums of a practical attempt (CHALLENGE_GRADE_RECTIFIED
-- minimums_waived, docs/reference/grade-rectification.md). The original attempt.required_minimums_met is never
-- changed: the waiver belongs to the revision, so a later revision without it applies the minimums again.
-- Existing revisions did not waive anything.
ALTER TABLE attempt_grade_revision ADD COLUMN minimums_waived BOOLEAN NOT NULL DEFAULT FALSE;
