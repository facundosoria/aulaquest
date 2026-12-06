ALTER TABLE course_content
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0;
