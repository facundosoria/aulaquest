-- Immutable snapshot of the SQL answer an attempt submitted through its Git repository: the script as it
-- was in the frozen commit. Grading and regrading read this row, never the head of the repository, so a push
-- after the freeze cannot change a grade. It owns no organization_id: as a child reached only through its attempt it
-- inherits the organization of that attempt via the primary-key foreign key.
-- Additive: nothing reads it unless an attempt answers in Git (answer_source = 'GIT' with a pinned key).

CREATE TABLE attempt_sql_answer_snapshots (
    attempt_id varchar(36) NOT NULL,
    answer_path varchar(120) NOT NULL,
    commit_sha varchar(40),
    blob_sha varchar(40),
    outcome varchar(16) NOT NULL,
    script text NOT NULL,
    head_source varchar(32),
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_attempt_sql_answer_snapshots PRIMARY KEY (attempt_id),
    CONSTRAINT fk_attempt_sql_answer_snapshot_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT ck_attempt_sql_answer_snapshot_outcome
        CHECK (outcome IN ('PRESENT', 'MISSING', 'TOO_LARGE', 'NOT_TEXT', 'LFS_POINTER')),
    -- Only a readable file has a script and a blob; any other outcome grades as an empty answer.
    CONSTRAINT ck_attempt_sql_answer_snapshot_script
        CHECK (outcome = 'PRESENT' OR (script = '' AND blob_sha IS NULL))
);
