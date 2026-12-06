ALTER TABLE bug_fix_previews ADD COLUMN save_operation_id varchar(100);
CREATE UNIQUE INDEX ux_bug_fix_preview_save_operation
    ON bug_fix_previews (challenge_id, save_operation_id);
