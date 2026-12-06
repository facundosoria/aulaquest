-- Binds a bug-fix save preview to the exact request (files, deletions, message and observed refs).
-- Nullable: optional previews and historical rows keep no save binding.

ALTER TABLE bug_fix_previews
    ADD COLUMN save_request_digest varchar(64);
