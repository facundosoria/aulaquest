-- Audit of the independent review that authorised publication. Additive: existing rows stay null.
ALTER TABLE llm_grading_feedback ADD COLUMN review_verdict varchar(16);
ALTER TABLE llm_grading_feedback ADD COLUMN review_reason text;
ALTER TABLE llm_grading_feedback ADD COLUMN reviewed_at timestamp with time zone;
ALTER TABLE llm_grading_feedback ADD CONSTRAINT ck_llm_feedback_review
    CHECK (review_verdict IS NULL OR review_verdict IN ('APPROVED', 'REJECTED'));
