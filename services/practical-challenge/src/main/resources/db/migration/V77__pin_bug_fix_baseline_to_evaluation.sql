-- Keep the exact authoring snapshot an attempt was graded against.
ALTER TABLE engine_corrections ADD COLUMN evaluated_template_commit_sha varchar(40);
ALTER TABLE engine_corrections ADD COLUMN evaluated_tests_commit_sha varchar(40);
