ALTER TABLE course_base
    ADD COLUMN IF NOT EXISTS short_description VARCHAR(255),
    ADD COLUMN IF NOT EXISTS long_description TEXT;

UPDATE course_base
SET long_description = description
WHERE long_description IS NULL AND description IS NOT NULL;

ALTER TABLE course_base
    ADD COLUMN IF NOT EXISTS short_name VARCHAR(50);