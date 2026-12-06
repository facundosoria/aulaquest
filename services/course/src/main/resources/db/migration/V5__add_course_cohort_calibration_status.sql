ALTER TABLE course_cohort
    ADD COLUMN calibration_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

ALTER TABLE course_cohort
    ADD CONSTRAINT chk_course_cohort_calibration_status
        CHECK (calibration_status IN ('PENDING', 'APPROVED', 'REJECTED'));
