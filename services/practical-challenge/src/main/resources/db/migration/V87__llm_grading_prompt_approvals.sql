-- V86 is reserved by PR #287. Merge that prerequisite before deploying V87.
-- Existing versions are deliberately NOT approved by migration. Existing attempts keep their pins.
CREATE TABLE llm_grading_prompt_approvals (
    llm_grading_version_id uuid PRIMARY KEY,
    preview_sha256 varchar(64) NOT NULL,
    approved_by varchar(255) NOT NULL,
    approved_at timestamp with time zone NOT NULL,
    CONSTRAINT fk_llm_prompt_approval_version FOREIGN KEY (llm_grading_version_id)
        REFERENCES llm_grading_versions (llm_grading_version_id),
    CONSTRAINT ck_llm_prompt_approval_hash CHECK (char_length(preview_sha256) = 64)
);
