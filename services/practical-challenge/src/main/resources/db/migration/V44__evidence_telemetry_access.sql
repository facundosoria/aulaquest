-- Additive teacher telemetry audit action; retain tutor and every prior read action.
ALTER TABLE evidence_access_audit
    DROP CONSTRAINT evidence_access_audit_action_check;

ALTER TABLE evidence_access_audit
    ADD CONSTRAINT evidence_access_audit_action_check
    CHECK (action IN ('SUMMARY', 'TIMELINE', 'PAYLOAD', 'TUTOR_INTERACTIONS', 'TELEMETRY'));
