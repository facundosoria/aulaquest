-- A pool variant copies the prompt approvals of its base only while they are current (challenge-pools.md).
-- The copy keeps the original approver and instant and records the rubric version it was inherited from.
-- Approvals given directly to a version keep this column null.
ALTER TABLE llm_grading_prompt_approvals ADD COLUMN inherited_from_llm_grading_version_id uuid;
ALTER TABLE llm_grading_prompt_approvals ADD CONSTRAINT fk_llm_prompt_approval_inherited_from
    FOREIGN KEY (inherited_from_llm_grading_version_id) REFERENCES llm_grading_versions (llm_grading_version_id);
ALTER TABLE llm_grading_prompt_approvals ADD CONSTRAINT ck_llm_prompt_approval_not_self_inherited
    CHECK (inherited_from_llm_grading_version_id IS NULL OR inherited_from_llm_grading_version_id <> llm_grading_version_id);
