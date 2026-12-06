-- Academic feedback outlives temporary inference payloads. No inference or legacy publication is backfilled.
ALTER TABLE llm_grading_inferences ADD COLUMN feedback_draft_open boolean NOT NULL DEFAULT false;
ALTER TABLE llm_grading_inferences ADD CONSTRAINT uq_llm_feedback_inference_owner UNIQUE (inference_id, attempt_id);

CREATE TABLE llm_grading_feedback (
    feedback_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL UNIQUE,
    grade numeric(5,2) NOT NULL CHECK (grade BETWEEN 0 AND 100),
    grade_details text NOT NULL,
    published_content text NOT NULL,
    revision integer NOT NULL CHECK (revision > 0),
    teacher_modified boolean NOT NULL DEFAULT false,
    published_at timestamp with time zone NOT NULL,
    CONSTRAINT fk_llm_feedback_inference FOREIGN KEY (feedback_id, attempt_id)
        REFERENCES llm_grading_inferences (inference_id, attempt_id)
);

CREATE TABLE llm_grading_feedback_drafts (
    id uuid PRIMARY KEY,
    feedback_id uuid NOT NULL REFERENCES llm_grading_feedback (feedback_id),
    reviewer_id varchar(64) NOT NULL,
    base_revision integer NOT NULL CHECK (base_revision > 0),
    content text NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_llm_feedback_reviewer UNIQUE (feedback_id, reviewer_id)
);

CREATE TABLE llm_grading_feedback_revisions (
    id uuid PRIMARY KEY,
    feedback_id uuid NOT NULL REFERENCES llm_grading_feedback (feedback_id),
    revision integer NOT NULL CHECK (revision > 0),
    reviewer_id varchar(64),
    content text NOT NULL,
    published_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_llm_feedback_revision UNIQUE (feedback_id, revision)
);

-- A dedicated flag prevents closing a feedback draft from releasing an unrelated review/appeal hold.
ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_feedback_draft_retention CHECK
    (payload_erased_at IS NULL OR feedback_draft_open = false);
