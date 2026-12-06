ALTER TABLE course_content
    ADD COLUMN pending_object_key VARCHAR(255),
    ADD COLUMN pending_original_name VARCHAR(255),
    ADD COLUMN pending_content_type VARCHAR(255),
    ADD COLUMN pending_size_bytes BIGINT,
    ADD COLUMN pending_title VARCHAR(200),
    ADD COLUMN pending_upload_datetime TIMESTAMP WITHOUT TIME ZONE;
