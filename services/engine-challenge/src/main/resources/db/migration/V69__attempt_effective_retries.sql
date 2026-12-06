-- Cohort-aware retry allowance frozen when a NORMAL attempt series starts.
-- The first NORMAL attempt of a student/challenge/cohort series persists
-- min(version.retries, cohort PAR-13); every later attempt of the series reuses
-- that value and never recomputes it, not even on a new academic version.
-- Nullable only for rows created before this policy: new rows always persist it
-- and consumers fail explicitly instead of falling back to the version value.
ALTER TABLE attempt ADD COLUMN effective_retries INTEGER;

ALTER TABLE attempt ADD CONSTRAINT chk_attempt_effective_retries
    CHECK (effective_retries IS NULL OR effective_retries >= 0);
