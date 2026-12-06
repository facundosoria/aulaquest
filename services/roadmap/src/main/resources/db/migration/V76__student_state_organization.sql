ALTER TABLE student_course ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_student_course_organization_course ON student_course (organization_id, course_cohort_id);
CREATE INDEX ix_student_course_organization_student ON student_course (organization_id, student_id);

ALTER TABLE xp_movement ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_xp_movement_organization_course_student
    ON xp_movement (organization_id, course_cohort_id, student_id);

ALTER TABLE badge_award ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_badge_award_organization_course_student
    ON badge_award (organization_id, course_cohort_id, student_id);

ALTER TABLE daily_activity ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_daily_activity_organization_student_course
    ON daily_activity (organization_id, student_id, course_cohort_id);

ALTER TABLE student_avatar ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_student_avatar_organization_course ON student_avatar (organization_id, course_cohort_id);
