-- Activation, technical abort and safe repository cleanup of a practical attempt.
-- Additive and nullable/defaulted: every row written before this migration keeps the
-- legacy behaviour (activation_required=false, cleanup_state='NOT_REQUIRED').

-- Opt-in marker written by the new Motor on the create request. Legacy attempts never require activation.
ALTER TABLE attempts ADD COLUMN activation_required boolean NOT NULL DEFAULT false;

-- Authoritative activation applied by Practical (Motor owns the academic start): immutable once written.
ALTER TABLE attempts ADD COLUMN activated_at timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN activation_key varchar(64);
ALTER TABLE attempts ADD COLUMN activation_started_at timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN activation_deadline timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN desktop_session_id varchar(36);

-- Absolute availability cap sent at creation, distinct from the academic deadline applied at activation.
ALTER TABLE attempts ADD COLUMN absolute_deadline timestamp(6) with time zone;

-- Terminal technical failure: no academic consequence, no late READY resurrection.
ALTER TABLE attempts ADD COLUMN technical_aborted_at timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN technical_abort_reason varchar(64);
ALTER TABLE attempts ADD COLUMN technical_abort_key varchar(64);

-- Provider identifier of the student repository, stored when the row becomes READY, used as cleanup proof.
ALTER TABLE attempts ADD COLUMN repository_provider_id varchar(64);

-- Exact head the provisioning run generated, checkpointed before the binding, so a late repository of an
-- aborted unbound creation is deleted only against that stored head (author/message strings are not proof).
ALTER TABLE attempts ADD COLUMN repository_generated_head varchar(64);
ALTER TABLE attempts ADD COLUMN repository_generated_at timestamp(6) with time zone;

-- Durable cleanup of an attempt-owned repository. PENDING retries; CONFIRMED means absence/delete proven;
-- PRESERVED is a terminal truthful preservation (student work or unproven ownership); NOT_REQUIRED means
-- no repository artifact was ever created.
ALTER TABLE attempts ADD COLUMN cleanup_state varchar(16) NOT NULL DEFAULT 'NOT_REQUIRED';
ALTER TABLE attempts ADD COLUMN cleanup_reason varchar(64);
ALTER TABLE attempts ADD COLUMN cleanup_not_before timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN cleanup_attempts integer NOT NULL DEFAULT 0;
ALTER TABLE attempts ADD COLUMN cleanup_claimed_until timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN cleanup_claim_token varchar(36);

ALTER TABLE attempts ADD CONSTRAINT ck_attempt_cleanup_state
    CHECK (cleanup_state IN ('NOT_REQUIRED', 'PENDING', 'CONFIRMED', 'PRESERVED'));

CREATE INDEX ix_attempt_cleanup_due
    ON attempts (cleanup_state, cleanup_not_before);
