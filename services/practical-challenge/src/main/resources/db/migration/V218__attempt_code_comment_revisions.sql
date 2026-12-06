-- V218 append-only revisions of published code review comments (edit and logical retract).
--
-- Published rows in attempt_code_comments remain immutable for grading/regrade reproducibility.
-- Each EDIT or RETRACT appends a monotonically numbered revision starting at 1.

CREATE TABLE attempt_code_comment_revisions (
    revision_id uuid PRIMARY KEY,
    comment_id  uuid NOT NULL,
    revision    int NOT NULL,
    action      varchar(16) NOT NULL CHECK (action IN ('EDIT', 'RETRACT')),
    start_line  int,
    end_line    int,
    body        text,
    suggestion  text,
    editor_id   varchar(64) NOT NULL,
    created_at  timestamptz NOT NULL,
    CONSTRAINT fk_attempt_code_comment_revisions_comment FOREIGN KEY (comment_id)
        REFERENCES attempt_code_comments (comment_id),
    CONSTRAINT ux_attempt_code_comment_revisions_comment_rev UNIQUE (comment_id, revision),
    CONSTRAINT ck_attempt_code_comment_revisions_revision CHECK (revision >= 1),
    CONSTRAINT ck_attempt_code_comment_revisions_action_payload CHECK (
        (action = 'EDIT'
            AND start_line IS NOT NULL
            AND end_line IS NOT NULL
            AND start_line >= 1
            AND end_line >= start_line
            AND body IS NOT NULL
            AND char_length(body) BETWEEN 1 AND 5000
            AND (suggestion IS NULL OR char_length(suggestion) <= 5000))
        OR (action = 'RETRACT'
            AND start_line IS NULL
            AND end_line IS NULL
            AND body IS NULL
            AND suggestion IS NULL)
    )
);

CREATE INDEX ix_attempt_code_comment_revisions_comment
    ON attempt_code_comment_revisions (comment_id, revision DESC);

-- Revisions can only be appended to comments whose owning review is already PUBLISHED.
CREATE FUNCTION reject_draft_code_comment_revision() RETURNS trigger AS $$
DECLARE
    owner_state varchar(16);
BEGIN
    SELECT r.state INTO owner_state
    FROM attempt_code_comments c
    JOIN attempt_code_reviews r ON r.review_id = c.review_id
    WHERE c.comment_id = NEW.comment_id;

    IF owner_state IS DISTINCT FROM 'PUBLISHED' THEN
        RAISE EXCEPTION 'Revisions can only be added to comments of a published code review'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER attempt_code_comment_revisions_published_only
    BEFORE INSERT ON attempt_code_comment_revisions
    FOR EACH ROW EXECUTE FUNCTION reject_draft_code_comment_revision();

-- Revisions are append-only: reuse the mutation-rejecting function of V14.
CREATE TRIGGER attempt_code_comment_revisions_append_only
    BEFORE UPDATE OR DELETE ON attempt_code_comment_revisions
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();
