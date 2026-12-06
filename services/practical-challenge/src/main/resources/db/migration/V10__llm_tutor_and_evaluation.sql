-- V10 LLM integration: persist the course cohort required by the LLM contract,
-- the ordered tutor transcript and a durable ATTEMPT_CLOSED outbox. Existing
-- attempts predate the contract, so course_cohort_id remains nullable in the
-- database; the create-attempt API requires it for every new row.

ALTER TABLE attempts ADD COLUMN course_cohort_id varchar(36);

CREATE TABLE tutor_transcript_messages (
    message_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    role varchar(16) NOT NULL,
    content text NOT NULL,
    position bigint NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_tutor_transcript_messages PRIMARY KEY (message_id),
    CONSTRAINT fk_tutor_transcript_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT uq_tutor_message_attempt_position UNIQUE (attempt_id, position)
);

CREATE TABLE llm_event_outbox (
    event_id uuid NOT NULL,
    aggregate_id varchar(36) NOT NULL,
    event_type varchar(64) NOT NULL,
    event_body text NOT NULL,
    traceparent varchar(55) NOT NULL,
    request_id varchar(200) NOT NULL,
    status varchar(16) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    created_at timestamp(6) with time zone NOT NULL,
    next_attempt_at timestamp(6) with time zone,
    published_at timestamp(6) with time zone,
    last_error varchar(1000),
    CONSTRAINT pk_llm_event_outbox PRIMARY KEY (event_id)
);

CREATE INDEX idx_llm_event_outbox_status_next_attempt_created
    ON llm_event_outbox (status, next_attempt_at, created_at);

CREATE UNIQUE INDEX uq_llm_corrections_call_id
    ON llm_corrections (llm_call_id);

CREATE INDEX idx_llm_corrections_attempt_response
    ON llm_corrections (attempt_id, response_datetime DESC);
