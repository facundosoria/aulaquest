-- Where the official answer of an attempt lives: the attempt row (INLINE) or a file of the student
-- repository (GIT). Databases start empty, so there is no existing row to classify: a row that does not say
-- its source is a repository attempt, which is how every attempt behaved before this column.

ALTER TABLE attempts ADD COLUMN answer_source varchar(8) NOT NULL DEFAULT 'GIT';

ALTER TABLE attempts ADD CONSTRAINT ck_attempt_answer_source CHECK (answer_source IN ('INLINE', 'GIT'));
-- An inline answer needs the pinned grading version that stores and corrects it.
ALTER TABLE attempts ADD CONSTRAINT ck_attempt_inline_answer_version
    CHECK (answer_source <> 'INLINE' OR inline_grading_version_id IS NOT NULL);
