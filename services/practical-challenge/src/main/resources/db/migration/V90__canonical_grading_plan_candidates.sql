-- Authoring only. No challenge/attempt evaluator is changed, activated or backfilled.
-- V86-V89 belong to peer changes already merged into develop, so this block starts at V90.
CREATE TABLE grading_plan_versions (
    plan_version_id uuid PRIMARY KEY,
    challenge_id varchar(36) NOT NULL REFERENCES practical_challenges (practical_challenge_id),
    version integer NOT NULL CHECK (version > 0),
    document_content text NOT NULL,
    content_hash varchar(64) NOT NULL CHECK (length(content_hash) = 64),
    adapter_policy_version varchar(64) NOT NULL,
    created_by varchar(64) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_grading_plan_number UNIQUE (challenge_id, version),
    CONSTRAINT uq_grading_plan_owner UNIQUE (plan_version_id, challenge_id)
);

CREATE TABLE grading_plan_items (
    id uuid PRIMARY KEY,
    plan_version_id uuid NOT NULL REFERENCES grading_plan_versions (plan_version_id),
    item_id varchar(64) NOT NULL CHECK (length(item_id) > 0),
    source varchar(24) NOT NULL CHECK (source IN ('DETERMINISTIC', 'NON_DETERMINISTIC')),
    weight numeric(5,2) NOT NULL CHECK (weight > 0 AND weight <= 100),
    priority integer NOT NULL CHECK (priority > 0),
    minimum numeric(5,2) CHECK (minimum BETWEEN 0 AND 100),
    CONSTRAINT uq_grading_plan_item UNIQUE (plan_version_id, item_id)
);

CREATE TABLE grading_plan_selections (
    challenge_id varchar(36) PRIMARY KEY REFERENCES practical_challenges (practical_challenge_id),
    candidate_version_id uuid NOT NULL,
    active_version_id uuid,
    lock_version bigint NOT NULL DEFAULT 0,
    CONSTRAINT fk_grading_candidate_owner FOREIGN KEY (candidate_version_id, challenge_id)
        REFERENCES grading_plan_versions (plan_version_id, challenge_id),
    CONSTRAINT fk_grading_active_owner FOREIGN KEY (active_version_id, challenge_id)
        REFERENCES grading_plan_versions (plan_version_id, challenge_id)
);
