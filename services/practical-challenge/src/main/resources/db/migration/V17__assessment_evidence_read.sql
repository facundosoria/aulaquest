-- Evidence read model: the cursor index for the teacher timeline (CON-502) and the append-only
-- access audit (TML-023). V14 owns the evidence store; this migration only adds read-side objects.
-- It reuses the reject_assessment_evidence_mutation() trigger function created by V14.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep Hibernate
-- ddl-auto against H2.

-- Total order of the timeline is (server_ts, seq, stream, event_id); the attempt is resolved by
-- joining assessment_sessions on session_id. The existing assessment_events_session_order_idx
-- (session_id, stream, seq) does not serve that order.
CREATE INDEX assessment_events_timeline_order_idx
    ON assessment_events (server_ts, seq, stream, event_id);

-- Every evidence read (summary, timeline page, payload) is recorded with actor and time, and the
-- record cannot be changed or deleted (TML-023). DENIED rows record the reads that were refused.
CREATE TABLE evidence_access_audit (
    audit_id      uuid PRIMARY KEY,
    attempt_id    varchar(36) NOT NULL,
    actor_id      varchar(64) NOT NULL,
    actor_roles   varchar(200) NOT NULL,
    action        varchar(24) NOT NULL CHECK (action IN ('SUMMARY', 'TIMELINE', 'PAYLOAD')),
    outcome       varchar(16) NOT NULL CHECK (outcome IN ('GRANTED', 'DENIED')),
    cursor_used   varchar(120),
    item_count    integer,
    occurred_at   timestamptz NOT NULL,
    source_ip     varchar(45)
);

CREATE INDEX evidence_access_audit_attempt_idx
    ON evidence_access_audit (attempt_id, occurred_at DESC);

CREATE TRIGGER evidence_access_audit_immutable
    BEFORE UPDATE OR DELETE ON evidence_access_audit
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();
