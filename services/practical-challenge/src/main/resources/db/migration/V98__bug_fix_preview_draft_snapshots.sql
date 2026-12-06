ALTER TABLE bug_fix_previews ADD COLUMN test_source varchar(16) NOT NULL DEFAULT 'SAVED';
ALTER TABLE bug_fix_previews ADD COLUMN snapshot_digest varchar(64);
ALTER TABLE bug_fix_previews ADD COLUMN private_test_classes text;
ALTER TABLE bug_fix_previews ADD CONSTRAINT ck_bug_fix_preview_test_source CHECK (test_source IN ('SAVED', 'DRAFT'));
