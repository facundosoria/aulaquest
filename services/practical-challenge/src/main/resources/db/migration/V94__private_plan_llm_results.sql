-- Safe component data only. No academic feedback, finality, event or first grade is created.
CREATE TABLE grading_plan_llm_results (
    operation_id uuid PRIMARY KEY,
    score integer NOT NULL CHECK (score BETWEEN 0 AND 100),
    feedback_content text NOT NULL,
    approved_comment_count integer NOT NULL CHECK (approved_comment_count >= 0),
    accepted_at timestamp with time zone NOT NULL,
    CONSTRAINT fk_private_llm_result_operation FOREIGN KEY (operation_id)
        REFERENCES llm_grading_inferences (plan_operation_id)
);
