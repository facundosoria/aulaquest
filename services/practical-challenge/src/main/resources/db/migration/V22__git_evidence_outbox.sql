-- Durable journal for Git evidence accepted by the proxy. The proxy remains
-- disabled until its writer can atomically persist these receipts.
CREATE TABLE git_evidence_outbox (
    evidence_id uuid NOT NULL,
    session_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    request_id uuid NOT NULL,
    accepted_at timestamp(6) with time zone NOT NULL,
    payload jsonb NOT NULL,
    delivery_state varchar(24) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    last_attempt_at timestamp(6) with time zone,
    delivered_at timestamp(6) with time zone,
    failure_code varchar(64),
    CONSTRAINT pk_git_evidence_outbox PRIMARY KEY (evidence_id),
    CONSTRAINT uq_git_evidence_request UNIQUE (session_id, request_id),
    CONSTRAINT fk_git_evidence_session FOREIGN KEY (session_id) REFERENCES assessment_sessions (session_id),
    CONSTRAINT fk_git_evidence_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT ck_git_evidence_delivery_state CHECK (delivery_state IN ('PENDING', 'DELIVERED', 'INDETERMINATE'))
);
CREATE INDEX idx_git_evidence_outbox_pending ON git_evidence_outbox (accepted_at, evidence_id)
    WHERE delivery_state = 'PENDING';
