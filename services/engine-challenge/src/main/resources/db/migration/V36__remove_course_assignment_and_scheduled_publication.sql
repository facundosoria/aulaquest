-- Remove the schema introduced by PR #131 without changing its migration history.
-- Deploy only after stopping instances that still use assignments or publication schedules.
DROP TABLE challenge_course_assignment;
ALTER TABLE challenge DROP COLUMN scheduled_publication_at;
