-- The AI usage read and the agent turn read are audited like every other evidence read (TML-023). Additive: every
-- action the earlier migrations allowed stays allowed.
ALTER TABLE evidence_access_audit
    DROP CONSTRAINT evidence_access_audit_action_check;

ALTER TABLE evidence_access_audit
    ADD CONSTRAINT evidence_access_audit_action_check
    CHECK (action IN ('SUMMARY', 'TIMELINE', 'PAYLOAD', 'TUTOR_INTERACTIONS', 'TELEMETRY',
                      'INTEGRITY_BOARD', 'SIMILARITY', 'PROVENANCE', 'REPLAY', 'DEFENSE_POINTS',
                      'AI_USAGE', 'AI_TURN'));
