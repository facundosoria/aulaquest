-- US-7362 T04: Drop legacy course_closure table.
-- MANUAL script, not a migration: nothing runs it automatically.
-- Who: whoever deploys Mercado to an environment with a persistent database (docker, prod).
-- When: once, AFTER the US-7362 version is running; the previous version still reads this table.
-- See the "Deploy note" section of the README.
-- Cursos (course-service) is now the single source of truth for cohort status.
-- Local closure tracking and the course_closure table are fully decommissioned.
DROP TABLE IF EXISTS course_closure;
