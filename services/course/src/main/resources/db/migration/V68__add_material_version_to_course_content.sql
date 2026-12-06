ALTER TABLE course_content
    ADD COLUMN material_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE course_content
    ADD CONSTRAINT ck_course_content_material_version CHECK (material_version >= 1);
