ALTER TABLE refactoring_previews ADD COLUMN test_source varchar(16) NOT NULL DEFAULT 'SAVED';
ALTER TABLE refactoring_previews ADD CONSTRAINT ck_refactoring_preview_test_source CHECK (test_source IN ('SAVED', 'DRAFT'));
