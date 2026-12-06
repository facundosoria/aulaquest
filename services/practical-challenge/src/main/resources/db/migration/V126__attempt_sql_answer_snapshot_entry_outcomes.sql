-- A symbolic link or a submodule at the answer path of an SQL attempt answered in Git is told apart from a regular file by
-- the mode of its tree entry, and graded as an empty answer like any other unusable outcome. It widens the check of
-- V125 with the two new outcomes; it touches no row and the other constraint of the table still holds for them
-- (only PRESENT carries a script and a blob).

ALTER TABLE attempt_sql_answer_snapshots DROP CONSTRAINT ck_attempt_sql_answer_snapshot_outcome;
ALTER TABLE attempt_sql_answer_snapshots ADD CONSTRAINT ck_attempt_sql_answer_snapshot_outcome
    CHECK (outcome IN ('PRESENT', 'MISSING', 'TOO_LARGE', 'NOT_TEXT', 'LFS_POINTER', 'SYMLINK', 'SUBMODULE'));
