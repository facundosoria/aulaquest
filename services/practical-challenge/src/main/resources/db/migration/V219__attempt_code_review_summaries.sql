-- V219 summaries that group published code review comments for an attempt.
--
-- Summaries are logically deleted (deleted_at and deleted_by set together) and rows are never
-- deleted. Updating the comment list of a live summary replaces its link rows in caller order.

CREATE TABLE attempt_code_review_summaries (
    summary_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL,
    author_id  varchar(64) NOT NULL,
    title      varchar(120),
    body       text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 5000),
    version    int NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    deleted_at timestamptz NULL,
    deleted_by varchar(64) NULL,
    CONSTRAINT ck_attempt_code_review_summaries_deletion CHECK (
        (deleted_at IS NULL AND deleted_by IS NULL)
        OR (deleted_at IS NOT NULL AND deleted_by IS NOT NULL))
);

CREATE INDEX ix_attempt_code_review_summaries_attempt
    ON attempt_code_review_summaries (attempt_id, created_at, summary_id)
    WHERE deleted_at IS NULL;

CREATE TABLE attempt_code_review_summary_comments (
    summary_id uuid NOT NULL,
    comment_id uuid NOT NULL,
    position   int NOT NULL CHECK (position >= 0),
    PRIMARY KEY (summary_id, comment_id),
    CONSTRAINT fk_attempt_code_review_summary_comments_summary FOREIGN KEY (summary_id)
        REFERENCES attempt_code_review_summaries (summary_id),
    CONSTRAINT fk_attempt_code_review_summary_comments_comment FOREIGN KEY (comment_id)
        REFERENCES attempt_code_comments (comment_id),
    CONSTRAINT ux_attempt_code_review_summary_comments_position UNIQUE (summary_id, position)
);
