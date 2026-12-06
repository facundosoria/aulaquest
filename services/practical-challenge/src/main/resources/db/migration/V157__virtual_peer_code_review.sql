CREATE TABLE vpcr_content (
    id UUID PRIMARY KEY,
    challenge_id VARCHAR(64) NOT NULL,
    created_by VARCHAR(128),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lock_version BIGINT NOT NULL DEFAULT 0,
    title VARCHAR(255),
    description TEXT,
    diff TEXT,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    version_number INTEGER NOT NULL DEFAULT 1,
    content_hash CHAR(64),
    CONSTRAINT uq_vpcr_content_challenge UNIQUE (challenge_id)
);

CREATE TABLE vpcr_content_version (
    id UUID PRIMARY KEY,
    content_id UUID NOT NULL,
    version_number INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    title VARCHAR(255) NOT NULL,
    statement TEXT NOT NULL,
    language VARCHAR(32) NOT NULL,
    content_language VARCHAR(2) NOT NULL,
    pr_number INTEGER NOT NULL,
    pr_title VARCHAR(255) NOT NULL,
    pr_description TEXT NOT NULL,
    pr_author VARCHAR(255) NOT NULL,
    pr_state VARCHAR(16) NOT NULL,
    pr_head_branch VARCHAR(255) NOT NULL,
    pr_base_branch VARCHAR(255) NOT NULL,
    conventions TEXT,
    evaluation_config_ref VARCHAR(255),
    content_hash CHAR(64),
    diff TEXT,
    ready_at TIMESTAMP WITH TIME ZONE,
    ready_by VARCHAR(128),
    CONSTRAINT fk_vpcr_version_content FOREIGN KEY (content_id) REFERENCES vpcr_content(id),
    CONSTRAINT uq_vpcr_version_number UNIQUE (content_id, version_number),
    CONSTRAINT ck_vpcr_version_status CHECK (status IN ('DRAFT', 'READY')),
    CONSTRAINT ck_vpcr_version_language CHECK (language IN ('JAVA', 'JAVASCRIPT', 'TYPESCRIPT', 'SQL')),
    CONSTRAINT ck_vpcr_version_content_language CHECK (content_language IN ('es', 'en')),
    CONSTRAINT ck_vpcr_version_pr_state CHECK (pr_state = 'OPEN')
);

-- PostgreSQL uses a partial unique index for the single draft rule; the
-- application also enforces it for H2/dev where partial indexes differ.
CREATE UNIQUE INDEX uq_vpcr_one_draft ON vpcr_content_version(content_id)
    WHERE status = 'DRAFT';

CREATE TABLE vpcr_content_file (
    id UUID PRIMARY KEY,
    version_id UUID NOT NULL,
    path VARCHAR(512) NOT NULL,
    position INTEGER NOT NULL,
    original_content VARCHAR(131072),
    modified_content VARCHAR(131072),
    CONSTRAINT fk_vpcr_file_version FOREIGN KEY (version_id) REFERENCES vpcr_content_version(id),
    CONSTRAINT uq_vpcr_file_path UNIQUE (version_id, path),
    CONSTRAINT ck_vpcr_file_has_content CHECK (original_content IS NOT NULL OR modified_content IS NOT NULL)
);

CREATE TABLE vpcr_submission (
    id UUID PRIMARY KEY,
    attempt_id VARCHAR(36) NOT NULL UNIQUE,
    content_version_id UUID,
    content_version_number INTEGER,
    content_snapshot TEXT,
    summary VARCHAR(1000),
    decision VARCHAR(50) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
    content_hash CHAR(64) NOT NULL,
    idempotency_key VARCHAR(200),
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_vpcr_submission_content_version
        FOREIGN KEY (content_version_id) REFERENCES vpcr_content_version(id),
    CONSTRAINT ck_vpcr_submission_status CHECK (status = 'SUBMITTED')
);

CREATE INDEX ix_vpcr_submission_content_version
    ON vpcr_submission(content_version_id);

CREATE TABLE vpcr_submission_comment (
    id UUID PRIMARY KEY,
    review_submission_id UUID NOT NULL,
    position INTEGER NOT NULL,
    file_path VARCHAR(512),
    start_line INTEGER,
    end_line INTEGER,
    side VARCHAR(10),
    severity VARCHAR(50) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    suggested_fix VARCHAR(2000),
    target_type VARCHAR(16) NOT NULL DEFAULT 'FILE',
    pr_part VARCHAR(32),
    branch_role VARCHAR(16),
    CONSTRAINT ck_vpcr_comment_target CHECK (
        (target_type = 'FILE' AND file_path IS NOT NULL AND start_line IS NOT NULL
         AND end_line IS NOT NULL AND side IS NOT NULL AND pr_part IS NULL AND branch_role IS NULL)
        OR (target_type = 'PR_MESSAGE' AND pr_part IS NOT NULL AND file_path IS NULL
            AND start_line IS NULL AND end_line IS NULL AND side IS NULL
            AND ((pr_part = 'BRANCH' AND branch_role IS NOT NULL) OR (pr_part <> 'BRANCH' AND branch_role IS NULL)))
    ),
    CONSTRAINT ck_vpcr_comment_lines CHECK (end_line IS NULL OR start_line IS NULL OR end_line >= start_line),
    CONSTRAINT uq_vpcr_comment_position UNIQUE (review_submission_id, position),
    CONSTRAINT fk_review_comment_submission FOREIGN KEY (review_submission_id)
        REFERENCES vpcr_submission(id)
);

CREATE INDEX ix_vpcr_comment_submission
    ON vpcr_submission_comment(review_submission_id);
