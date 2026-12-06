-- Tutor interaction evidence is served through the same audited read boundary as summary,
-- timeline and payload evidence. Extend the V17 action constraint without changing history.
ALTER TABLE evidence_access_audit
    DROP CONSTRAINT evidence_access_audit_action_check;

ALTER TABLE evidence_access_audit
    ADD CONSTRAINT evidence_access_audit_action_check
    CHECK (action IN ('SUMMARY', 'TIMELINE', 'PAYLOAD', 'TUTOR_INTERACTIONS'));
