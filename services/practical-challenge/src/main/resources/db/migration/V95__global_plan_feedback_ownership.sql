-- One academic plan owner, independent of the existence or count of LLM operations.
ALTER TABLE grading_plan_runs ADD CONSTRAINT uq_plan_publication_run_owner UNIQUE (run_id, attempt_id);
CREATE TABLE grading_plan_publications (
    run_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL UNIQUE,
    plan_version_id uuid NOT NULL,
    automatic_grade numeric(5,2) NOT NULL CHECK (automatic_grade BETWEEN 0 AND 100),
    result_content text NOT NULL,
    published_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_plan_publication_owner UNIQUE (run_id, attempt_id),
    CONSTRAINT fk_plan_publication_run FOREIGN KEY (run_id, attempt_id)
        REFERENCES grading_plan_runs (run_id, attempt_id),
    CONSTRAINT fk_plan_publication_version FOREIGN KEY (run_id, plan_version_id)
        REFERENCES grading_plan_runs (run_id, plan_version_id)
);

ALTER TABLE llm_grading_feedback ADD COLUMN plan_run_id uuid;
ALTER TABLE llm_grading_feedback ADD COLUMN legacy_inference_id uuid
    GENERATED ALWAYS AS (CASE WHEN plan_run_id IS NULL THEN feedback_id ELSE NULL END) STORED;
ALTER TABLE llm_grading_feedback DROP CONSTRAINT fk_llm_feedback_inference;
ALTER TABLE llm_grading_feedback ADD CONSTRAINT fk_llm_feedback_inference
    FOREIGN KEY (legacy_inference_id, attempt_id) REFERENCES llm_grading_inferences (inference_id, attempt_id);
ALTER TABLE llm_grading_feedback ADD CONSTRAINT ck_global_feedback_identity CHECK
    (plan_run_id IS NULL OR plan_run_id = feedback_id);
ALTER TABLE llm_grading_feedback ADD CONSTRAINT fk_global_feedback_publication
    FOREIGN KEY (plan_run_id, attempt_id) REFERENCES grading_plan_publications (run_id, attempt_id);
