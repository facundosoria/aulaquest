-- G09-HU05 redesign: the challenge belongs to the professor, not the course,
-- and can be reused across the professor's own courses. The course is only
-- validated at creation time (must belong to the authenticated professor);
-- it is no longer persisted as a challenge-course assignment.
-- No other table has a foreign key into challenge_course_assignment, so it
-- can be dropped without a cascading migration.

DROP TABLE IF EXISTS challenge_course_assignment;
