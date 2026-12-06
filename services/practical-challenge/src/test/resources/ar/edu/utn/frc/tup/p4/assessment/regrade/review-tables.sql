-- H2 mirror of the V58 review tables, which have no JPA entity and so are missing from the
-- Hibernate-generated schema. Only the regrade isolation test loads it.
CREATE TABLE IF NOT EXISTS attempt_code_reviews (
    review_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL,
    submission_sha varchar(40) NOT NULL,
    reviewer_id varchar(64) NOT NULL,
    state varchar(16) NOT NULL,
    summary clob,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    published_at timestamp with time zone
);

CREATE TABLE IF NOT EXISTS attempt_code_comments (
    comment_id uuid PRIMARY KEY,
    review_id uuid NOT NULL,
    path varchar(512) NOT NULL,
    start_line int NOT NULL,
    end_line int NOT NULL,
    body clob NOT NULL,
    suggestion clob,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL
);
