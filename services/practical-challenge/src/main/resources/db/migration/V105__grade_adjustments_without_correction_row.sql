-- V105 grade adjustments of attempts whose announced grade has no correction row.
--
-- An inline attempt (SQL query, fill in the blanks, locate) is graded by rules and announced to the Motor as
-- CHALLENGE_CORRECTED without a correction row, so attempt_published_grades keeps its grade with a null
-- correction_id (V85). Its adjustment starts from that announced grade and has no correction to name, so
-- correction_id becomes optional here too. Until now the first adjustment of every inline attempt answered 409.
--
-- The immutability trigger is a row trigger: it does not affect this change of the column.

ALTER TABLE attempt_grade_adjustments ALTER COLUMN correction_id DROP NOT NULL;
