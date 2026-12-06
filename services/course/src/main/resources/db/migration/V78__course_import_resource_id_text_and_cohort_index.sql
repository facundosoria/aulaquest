-- Theory items use numeric ids and Practical challenges string ids: a step's
-- resource_id is stored as text so every service id fits (API field unchanged).
ALTER TABLE cohort_import_step ALTER COLUMN resource_id TYPE VARCHAR(64) USING resource_id::text;

-- GET /course-imports?cohortId=&status= lists the imports of a cohort.
CREATE INDEX IF NOT EXISTS idx_cohort_import_cohort_status ON cohort_import(cohort_id, status);
