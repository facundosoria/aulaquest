-- Pin the Git template commit used to provision each practical attempt.
ALTER TABLE attempt ADD COLUMN practical_content_id VARCHAR(255);
