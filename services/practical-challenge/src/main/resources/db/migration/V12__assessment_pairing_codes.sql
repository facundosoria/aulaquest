-- V12 assessment pairing codes: the one-time codes a student asks for to open an attempt in
-- the desktop app. Only the HMAC of the code is stored, never the code. attempt_id is a plain
-- column on purpose (no foreign key): the assessment module has no relation to the attempt
-- entities. live_attempt_id is unique and nullable: it holds the attempt id while the code is
-- live and null once it is consumed or replaced, so an attempt can never have two live codes.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

CREATE TABLE assessment_pairing_codes (
    code_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    student_id varchar(255) NOT NULL,
    code_hash varchar(64) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    consumed_at timestamp(6) with time zone,
    invalidated_at timestamp(6) with time zone,
    live_attempt_id varchar(36),
    CONSTRAINT pk_assessment_pairing_codes PRIMARY KEY (code_id),
    CONSTRAINT uq_pairing_code_hash UNIQUE (code_hash),
    CONSTRAINT uq_pairing_code_live_attempt UNIQUE (live_attempt_id)
);

CREATE INDEX idx_pairing_code_attempt_created ON assessment_pairing_codes (attempt_id, created_at);
