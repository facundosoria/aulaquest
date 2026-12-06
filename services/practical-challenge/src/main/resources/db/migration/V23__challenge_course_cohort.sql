-- U20: course cohort is the reference for challenge Git configuration.
-- Existing challenge rows predate this contract, so the field is nullable.
ALTER TABLE practical_challenges ADD COLUMN course_cohort_id varchar(36);
