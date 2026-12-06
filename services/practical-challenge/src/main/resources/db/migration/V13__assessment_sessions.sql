-- V13 assessment sessions and consents: the trusted link between one attempt, one student and
-- one device (SES-002), and the consent the student accepted to open it (SES-004). The token is
-- stored only as a hash. attempt_id is a plain column on purpose (no foreign key): the assessment
-- module has no relation to the attempt entities. active_attempt_id is unique and nullable: it
-- holds the attempt id while the session is ACTIVE and null afterwards, so an attempt can never
-- have two active sessions. session_id of the consent is a plain column too: the consent is
-- inserted before the session in the same transaction.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

CREATE TABLE assessment_sessions (
    session_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    student_id varchar(255) NOT NULL,
    active_attempt_id varchar(36),
    state varchar(32) NOT NULL,
    liveness varchar(32) NOT NULL,
    device_key_id varchar(64) NOT NULL,
    device_public_key varchar(64) NOT NULL,
    install_id uuid NOT NULL,
    app_version varchar(100) NOT NULL,
    os varchar(100) NOT NULL,
    token_hash varchar(64) NOT NULL,
    token_expires_at timestamp(6) with time zone NOT NULL,
    previous_token_hash varchar(64),
    previous_token_valid_until timestamp(6) with time zone,
    last_refresh_signed_at timestamp(6) with time zone,
    scopes varchar(32) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    ended_at timestamp(6) with time zone,
    end_reason varchar(32),
    ended_by varchar(255),
    end_note varchar(500),
    previous_session_id uuid,
    superseded_by_session_id uuid,
    last_signal_at timestamp(6) with time zone,
    version bigint NOT NULL,
    CONSTRAINT pk_assessment_sessions PRIMARY KEY (session_id),
    CONSTRAINT uq_session_token_hash UNIQUE (token_hash),
    CONSTRAINT uq_session_active_attempt UNIQUE (active_attempt_id)
);

CREATE INDEX idx_session_previous_token_hash ON assessment_sessions (previous_token_hash);
CREATE INDEX idx_session_attempt ON assessment_sessions (attempt_id);

CREATE TABLE assessment_consents (
    consent_id uuid NOT NULL,
    session_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    student_id varchar(255) NOT NULL,
    version varchar(64) NOT NULL,
    accepted_at timestamp(6) with time zone NOT NULL,
    text_hash varchar(128) NOT NULL,
    recorded_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_assessment_consents PRIMARY KEY (consent_id)
);

CREATE INDEX idx_consent_attempt ON assessment_consents (attempt_id);
