-- An attempt without a deadline is unlimited (Motor HU39): the session keeps
-- no fixed deadline cap instead of a far-future placeholder, which the legacy
-- guard of capToTotalDeadline rightly distrusts.
ALTER TABLE assessment_sessions ALTER COLUMN total_deadline_at DROP NOT NULL;
