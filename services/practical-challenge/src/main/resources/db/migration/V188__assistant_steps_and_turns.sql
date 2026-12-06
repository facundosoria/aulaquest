-- V188 assistant steps and agent turns of the ai/completions endpoint.
--
-- assistant_steps keeps one row per Idempotency-Key of a session: the same key with the same request hash replays the
-- stored answer, the same key with another hash is a conflict. assistant_turns keeps the counters of an agent turn
-- (steps, tokens, allowed tool calls, start) so the per-turn caps hold across replicas. Neither table keeps prompts or
-- code: the response column holds the JSON answer to replay and nothing else.

CREATE TABLE assistant_steps (
    session_id      uuid          NOT NULL,
    idempotency_key uuid          NOT NULL,
    organization_id uuid          NOT NULL,
    attempt_id      varchar(36)   NOT NULL,
    turn_id         uuid,
    request_hash    varchar(64)   NOT NULL,
    status          varchar(16)   NOT NULL,
    step_id         varchar(64),
    llm_step_id     varchar(128),
    response        text,
    created_at      timestamp(6) with time zone NOT NULL,
    completed_at    timestamp(6) with time zone,
    PRIMARY KEY (session_id, idempotency_key)
);

CREATE INDEX idx_assistant_steps_step_id ON assistant_steps (session_id, step_id);
CREATE INDEX idx_assistant_steps_organization ON assistant_steps (organization_id);

CREATE TABLE assistant_turns (
    session_id      uuid          NOT NULL,
    turn_id         uuid          NOT NULL,
    organization_id uuid          NOT NULL,
    attempt_id      varchar(36)   NOT NULL,
    steps           integer       NOT NULL,
    tokens          bigint        NOT NULL,
    tool_calls      integer       NOT NULL,
    started_at      timestamp(6) with time zone NOT NULL,
    finished_reason varchar(16),
    PRIMARY KEY (session_id, turn_id)
);

CREATE INDEX idx_assistant_turns_organization ON assistant_turns (organization_id);
