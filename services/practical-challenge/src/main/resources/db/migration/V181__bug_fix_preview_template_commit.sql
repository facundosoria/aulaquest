-- Binds a bug-fix preview to the template commit the challenge had when the preview was requested, so the
-- composition read at dispatch (stacks, component roots, grading profile of a web challenge) belongs to the same
-- snapshot as the retained files and tests, even if a save moves the template in between.
-- Nullable: historical rows keep reading the template commit of the challenge at dispatch, as before.

ALTER TABLE bug_fix_previews
    ADD COLUMN template_commit_sha varchar(40);
