-- V58 code reviews of a submitted attempt (line comments a professor leaves on the submitted code).
--
-- A review works like a pull request review: the professor keeps comments in one DRAFT, then
-- publishes them all at once. A PUBLISHED review is immutable and a new round opens a new review.
-- The student only sees PUBLISHED reviews (a later story). Reviews never touch the attempt grade.

CREATE TABLE attempt_code_reviews (
    review_id      uuid PRIMARY KEY,
    attempt_id     varchar(36) NOT NULL,
    submission_sha varchar(40) NOT NULL,
    reviewer_id    varchar(64) NOT NULL,
    state          varchar(16) NOT NULL CHECK (state IN ('DRAFT', 'PUBLISHED')),
    summary        text,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    published_at   timestamptz,
    CONSTRAINT ck_attempt_code_reviews_publication CHECK (
        (state = 'DRAFT' AND published_at IS NULL)
        OR (state = 'PUBLISHED' AND published_at IS NOT NULL))
);

-- A professor has at most one open draft per attempt; concurrent first comments converge on it.
CREATE UNIQUE INDEX ux_attempt_code_reviews_one_draft
    ON attempt_code_reviews (attempt_id, reviewer_id) WHERE state = 'DRAFT';

CREATE INDEX ix_attempt_code_reviews_attempt
    ON attempt_code_reviews (attempt_id, published_at DESC);

CREATE TABLE attempt_code_comments (
    comment_id uuid PRIMARY KEY,
    review_id  uuid NOT NULL,
    path       varchar(512) NOT NULL,
    start_line int NOT NULL,
    end_line   int NOT NULL,
    body       text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 5000),
    suggestion text CHECK (char_length(suggestion) <= 5000),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT fk_attempt_code_comments_review FOREIGN KEY (review_id)
        REFERENCES attempt_code_reviews (review_id),
    CONSTRAINT ck_attempt_code_comments_lines CHECK (start_line >= 1 AND end_line >= start_line)
);

CREATE INDEX ix_attempt_code_comments_review
    ON attempt_code_comments (review_id, path, start_line);

-- Comments are written only while their review is a DRAFT, and never changed or removed after publication.
CREATE FUNCTION reject_published_code_comment_mutation() RETURNS trigger AS $$
DECLARE
    owner_state varchar(16);
BEGIN
    IF TG_OP <> 'INSERT' THEN
        SELECT state INTO owner_state FROM attempt_code_reviews WHERE review_id = OLD.review_id;
        IF owner_state = 'PUBLISHED' THEN
            RAISE EXCEPTION 'Comments of a published code review are immutable'
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        SELECT state INTO owner_state FROM attempt_code_reviews WHERE review_id = NEW.review_id;
        IF owner_state IS DISTINCT FROM 'DRAFT' THEN
            RAISE EXCEPTION 'Comments can only be written into a draft code review'
                USING ERRCODE = 'check_violation';
        END IF;
        RETURN NEW;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER attempt_code_comments_draft_only
    BEFORE INSERT OR UPDATE OR DELETE ON attempt_code_comments
    FOR EACH ROW EXECUTE FUNCTION reject_published_code_comment_mutation();

-- A published review is sealed: reuse the mutation-rejecting function of V14 for its rows.
CREATE TRIGGER attempt_code_reviews_sealed_when_published
    BEFORE UPDATE OR DELETE ON attempt_code_reviews
    FOR EACH ROW WHEN (OLD.state = 'PUBLISHED')
    EXECUTE FUNCTION reject_assessment_evidence_mutation();
