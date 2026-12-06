ALTER TABLE course_content
    ADD COLUMN github_repair_attempted BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE course_content
    ADD COLUMN github_repair_attempts INTEGER NOT NULL DEFAULT 0;

ALTER TABLE course_content
    ADD CONSTRAINT ck_course_content_repair_attempts CHECK (github_repair_attempts >= 0);
