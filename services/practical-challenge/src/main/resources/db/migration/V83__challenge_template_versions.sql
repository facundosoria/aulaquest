-- V76 immutable template version ledger and shared web/Git write CAS.
--
-- One operation row per accepted, partial or failed write, plus the durable
-- PENDING row that serializes every write of a challenge across web authoring
-- and the teacher Git proxy. A version keeps the complete resulting refs/heads
-- map: an absent ref in an accepted map means the branch was deleted. Accepted
-- versions, their refs and the journaled changes are append-only; only the
-- pending row transitions state.
--
-- The two scalar SHA columns of practical_challenges remain the compatibility
-- read model and are updated only when a version is finalized.

CREATE TABLE challenge_template_version (
    version_id          uuid PRIMARY KEY,
    challenge_id        varchar(36) NOT NULL,
    sequence_number     bigint,
    source              varchar(16) NOT NULL,
    operation_id        varchar(128) NOT NULL,
    state               varchar(16) NOT NULL,
    observed_version_id uuid,
    lease_token         varchar(36),
    lease_expires_at    timestamptz,
    created_at          timestamptz NOT NULL,
    finalized_at        timestamptz,
    failure_code        varchar(64),
    sealed              boolean NOT NULL DEFAULT false,
    CONSTRAINT fk_template_version_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT fk_template_version_observed FOREIGN KEY (observed_version_id)
        REFERENCES challenge_template_version (version_id),
    CONSTRAINT ck_template_version_source CHECK (source IN ('BASELINE', 'WEB', 'GIT')),
    CONSTRAINT ck_template_version_state CHECK (state IN ('PENDING', 'ACCEPTED', 'PARTIAL', 'FAILED')),
    CONSTRAINT ck_template_version_sequence CHECK (
        (state IN ('ACCEPTED', 'PARTIAL') AND sequence_number IS NOT NULL AND finalized_at IS NOT NULL)
        OR (state NOT IN ('ACCEPTED', 'PARTIAL') AND sequence_number IS NULL)),
    CONSTRAINT ck_template_version_pending_lease CHECK (
        (state = 'PENDING' AND lease_token IS NOT NULL AND lease_expires_at IS NOT NULL)
        OR (state <> 'PENDING'))
);

CREATE UNIQUE INDEX uq_template_version_operation
    ON challenge_template_version (challenge_id, operation_id);

CREATE UNIQUE INDEX uq_template_version_sequence
    ON challenge_template_version (challenge_id, sequence_number)
    WHERE sequence_number IS NOT NULL;

-- A challenge has at most one in-flight write across web authoring and Git.
CREATE UNIQUE INDEX uq_template_version_one_pending
    ON challenge_template_version (challenge_id)
    WHERE state = 'PENDING';

CREATE INDEX ix_template_version_pending_lease
    ON challenge_template_version (lease_expires_at)
    WHERE state = 'PENDING';

CREATE TABLE challenge_template_version_ref (
    version_id uuid NOT NULL,
    ref_key    varchar(64) NOT NULL,
    ref_name   text NOT NULL,
    commit_sha varchar(64) NOT NULL,
    CONSTRAINT pk_template_version_ref PRIMARY KEY (version_id, ref_key),
    CONSTRAINT fk_template_version_ref_version FOREIGN KEY (version_id)
        REFERENCES challenge_template_version (version_id),
    CONSTRAINT ck_template_version_ref_name CHECK (ref_name LIKE 'refs/heads/%')
);

CREATE INDEX ix_template_version_ref_version
    ON challenge_template_version_ref (version_id);

-- What the operation intended, journaled before any upstream ref update. The
-- new SHA is unknown for a web CONTENT change until its commit object is
-- prepared and recorded as a candidate.
CREATE TABLE challenge_template_version_change (
    version_id       uuid NOT NULL,
    ref_key          varchar(64) NOT NULL,
    ref_name         text NOT NULL,
    expected_old_sha varchar(64),
    new_sha          varchar(64),
    kind             varchar(16) NOT NULL,
    CONSTRAINT pk_template_version_change PRIMARY KEY (version_id, ref_key),
    CONSTRAINT fk_template_version_change_version FOREIGN KEY (version_id)
        REFERENCES challenge_template_version (version_id),
    CONSTRAINT ck_template_version_change_name CHECK (ref_name LIKE 'refs/heads/%'),
    CONSTRAINT ck_template_version_change_kind CHECK (kind IN ('CREATE', 'UPDATE', 'DELETE', 'CONTENT'))
);

-- Produced commit candidates, recorded before each upstream ref update so an
-- interrupted web write can prove which effect is its own after a crash.
CREATE TABLE challenge_template_version_candidate (
    version_id    uuid NOT NULL,
    ref_key       varchar(64) NOT NULL,
    ref_name      text NOT NULL,
    candidate_sha varchar(64) NOT NULL,
    recorded_at   timestamptz NOT NULL,
    CONSTRAINT pk_template_version_candidate PRIMARY KEY (version_id, ref_key),
    CONSTRAINT fk_template_version_candidate_version FOREIGN KEY (version_id)
        REFERENCES challenge_template_version (version_id),
    CONSTRAINT ck_template_version_candidate_name CHECK (ref_name LIKE 'refs/heads/%')
);

-- Operator evidence of a proven-quiescent external reconciliation. It never
-- replaces the candidate proof used by the automatic path.
CREATE TABLE challenge_template_version_recovery (
    version_id   uuid PRIMARY KEY,
    operator_id  varchar(255) NOT NULL,
    reason       varchar(1000) NOT NULL,
    recorded_at  timestamptz NOT NULL,
    CONSTRAINT fk_template_version_recovery_version FOREIGN KEY (version_id)
        REFERENCES challenge_template_version (version_id)
);

-- A finalized operation can never be rewritten: no metadata change, no ref map
-- edit and no journal rewrite. Duplicated completion is rejected in the
-- database, not only by the service.
CREATE FUNCTION reject_finalized_template_version_mutation() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.sealed THEN
            RAISE EXCEPTION 'A finalized template version is immutable'
                USING ERRCODE = 'check_violation';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.sealed THEN
        RAISE EXCEPTION 'A finalized template version is immutable'
            USING ERRCODE = 'check_violation';
    END IF;
    IF OLD.state IN ('ACCEPTED', 'PARTIAL', 'FAILED')
            AND NOT (OLD.sealed = false AND NEW.sealed = true AND NEW.state = OLD.state) THEN
        RAISE EXCEPTION 'A finalized template version is immutable'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER template_version_sealed_when_finalized
    BEFORE UPDATE OR DELETE ON challenge_template_version
    FOR EACH ROW EXECUTE FUNCTION reject_finalized_template_version_mutation();

CREATE FUNCTION reject_template_version_ledger_mutation() RETURNS trigger AS $$
DECLARE
    sealed_version boolean;
BEGIN
    IF TG_OP = 'INSERT' THEN
        SELECT sealed INTO sealed_version FROM challenge_template_version
            WHERE version_id = NEW.version_id;
        IF sealed_version THEN
            RAISE EXCEPTION 'A finalized template version map is sealed'
                USING ERRCODE = 'check_violation';
        END IF;
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'Template version ledger rows are append-only'
        USING ERRCODE = 'check_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER template_version_ref_append_only
    BEFORE INSERT OR UPDATE OR DELETE ON challenge_template_version_ref
    FOR EACH ROW EXECUTE FUNCTION reject_template_version_ledger_mutation();

CREATE TRIGGER template_version_change_append_only
    BEFORE INSERT OR UPDATE OR DELETE ON challenge_template_version_change
    FOR EACH ROW EXECUTE FUNCTION reject_template_version_ledger_mutation();

CREATE TRIGGER template_version_candidate_append_only
    BEFORE INSERT OR UPDATE OR DELETE ON challenge_template_version_candidate
    FOR EACH ROW EXECUTE FUNCTION reject_template_version_ledger_mutation();

CREATE TRIGGER template_version_recovery_append_only
    BEFORE INSERT OR UPDATE OR DELETE ON challenge_template_version_recovery
    FOR EACH ROW EXECUTE FUNCTION reject_template_version_ledger_mutation();
