-- Durable tutor request evidence and replay. No provider secrets or reference solutions.
CREATE TABLE tutor_interactions (
    interaction_id uuid NOT NULL,
    session_id uuid,
    client_request_id uuid,
    attempt_id varchar(36) NOT NULL,
    challenge_id varchar(36) NOT NULL,
    course_cohort_id varchar(36),
    learner_id varchar(36) NOT NULL,
    modality varchar(64) NOT NULL,
    risk_level varchar(64) NOT NULL,
    content text NOT NULL,
    request_conversation_id varchar(36),
    created_at timestamp(6) with time zone NOT NULL,
    finished_at timestamp(6) with time zone,
    outcome varchar(32) NOT NULL,
    response_message text,
    response_conversation_id varchar(36),
    retry_after text,
    CONSTRAINT pk_tutor_interactions PRIMARY KEY (interaction_id),
    CONSTRAINT fk_tutor_interaction_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT uq_tutor_interaction_session_request UNIQUE (session_id, client_request_id)
);
CREATE INDEX idx_tutor_interaction_attempt_created ON tutor_interactions (attempt_id, created_at);
CREATE INDEX idx_tutor_interaction_attempt_outcome ON tutor_interactions (attempt_id, outcome);
