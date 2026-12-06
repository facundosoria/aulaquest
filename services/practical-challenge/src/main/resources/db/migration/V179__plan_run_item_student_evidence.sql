-- What a deterministic criterion of a grading plan found, worded for the student, kept next to its score so the
-- published feedback can say what failed and not only how much. Null for every row measured before this column.
ALTER TABLE grading_plan_run_items
    ADD COLUMN student_evidence VARCHAR(1000);
