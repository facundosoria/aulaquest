-- Private single-criterion projections reuse V87 prompt acknowledgements, never legacy selection.
ALTER TABLE grading_plan_items ADD CONSTRAINT uq_grading_plan_item_source
    UNIQUE (plan_version_id, item_id, source);

CREATE TABLE grading_plan_llm_projections (
    projection_id uuid PRIMARY KEY,
    plan_version_id uuid NOT NULL,
    challenge_id varchar(36) NOT NULL,
    item_id varchar(64) NOT NULL,
    source varchar(24) NOT NULL CHECK (source = 'NON_DETERMINISTIC'),
    llm_grading_version_id uuid NOT NULL,
    CONSTRAINT uq_plan_llm_projection UNIQUE (plan_version_id, item_id),
    CONSTRAINT fk_plan_projection_owner FOREIGN KEY (plan_version_id, challenge_id)
        REFERENCES grading_plan_versions (plan_version_id, challenge_id),
    CONSTRAINT fk_plan_projection_item FOREIGN KEY (plan_version_id, item_id, source)
        REFERENCES grading_plan_items (plan_version_id, item_id, source),
    CONSTRAINT fk_plan_projection_rubric_owner FOREIGN KEY (llm_grading_version_id, challenge_id)
        REFERENCES llm_grading_versions (llm_grading_version_id, practical_challenge_id)
);
