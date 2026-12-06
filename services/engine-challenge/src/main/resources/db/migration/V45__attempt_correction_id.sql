-- #316: the Tema 05 correction that set the academic result of an attempt.
-- Written once, together with the result, and never replaced by a duplicated,
-- deferred, recovered or later correction. Historical attempts stay NULL: the
-- reference is never deduced from the score or the date.
ALTER TABLE attempt ADD COLUMN correction_id VARCHAR(100);

-- A correction that arrives before the submission is kept as a pending receipt;
-- its reference travels with it until the submission applies it.
ALTER TABLE practical_attempt_event_receipt ADD COLUMN correction_id VARCHAR(100);
