-- Concurrency metadata is kept outside the editorial JSON document.
-- Existing sections retain their settings (including legacy visibility).
ALTER TABLE course_section ADD COLUMN revision BIGINT NOT NULL DEFAULT 0;
