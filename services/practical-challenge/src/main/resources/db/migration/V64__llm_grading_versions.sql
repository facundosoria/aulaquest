-- Additive configuration only: existing attempts retain their original grading behavior.
CREATE TABLE llm_grading_versions (
    llm_grading_version_id uuid PRIMARY KEY,
    practical_challenge_id varchar(36) NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    prompt_template_version varchar(128) NOT NULL,
    rubric_content text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT fk_llm_rubric_owner FOREIGN KEY (practical_challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT uq_llm_rubric_version UNIQUE (practical_challenge_id, version),
    CONSTRAINT uq_llm_rubric_identity_owner UNIQUE (llm_grading_version_id, practical_challenge_id)
);

ALTER TABLE practical_challenges ADD COLUMN llm_grading_version_id uuid;
ALTER TABLE practical_challenges ADD CONSTRAINT fk_challenge_llm_rubric
    FOREIGN KEY (llm_grading_version_id, practical_challenge_id)
    REFERENCES llm_grading_versions (llm_grading_version_id, practical_challenge_id);

ALTER TABLE attempts ADD COLUMN llm_grading_version_id uuid;
ALTER TABLE attempts ADD CONSTRAINT fk_attempt_llm_rubric
    FOREIGN KEY (llm_grading_version_id, practical_challenge_id)
    REFERENCES llm_grading_versions (llm_grading_version_id, practical_challenge_id);
CREATE INDEX idx_attempt_llm_rubric ON attempts (llm_grading_version_id, practical_challenge_id);
