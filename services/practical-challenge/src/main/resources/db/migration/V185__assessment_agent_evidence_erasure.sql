-- P3.3: the phase-3 AI evidence types (AI_TOOL_CALL, AI_TURN_FINISHED, AGENT_EDIT_APPLIED, AGENT_EDIT_REVERTED, plan B
-- AGENT_EDIT_PROPOSED, AGENT_EDIT_RESOLVED)
-- are erasable too. V183 is immutable: both functions are recreated here with the full list.
CREATE OR REPLACE FUNCTION assessment_erasure_audit(target assessment_events) RETURNS uuid AS $$
    SELECT audit.event_id FROM assessment_events audit
    WHERE target.event_type IN ('FILE_CHANGED', 'FILE_SNAPSHOT', 'PTY_COMMAND',
                               'PTY_OUTPUT', 'AI_REQUEST', 'AI_RESPONSE', 'EDITOR_PASTE',
                               'AI_POLICY_DENIED', 'IDE_AI_SETTINGS_CHANGED', 'AI_TOOL_CALL', 'AI_TURN_FINISHED', 'AGENT_EDIT_APPLIED', 'AGENT_EDIT_REVERTED', 'AGENT_EDIT_PROPOSED', 'AGENT_EDIT_RESOLVED')
      AND target.payload = jsonb_build_object('erased', true, 'erasureEventId', audit.event_id::text)
      AND target.payload_canonical =
          ('{"erased":true,"erasureEventId":"' || audit.event_id::text || '"}')
      AND audit.session_id = target.session_id
      AND audit.stream = 'SERVER' AND audit.event_type = 'PAYLOAD_ERASED'
      AND audit.source = 'EVIDENCE_STORE' AND audit.confidence = 'ATTESTED'
      AND audit.payload -> 'targetEventIds' = jsonb_build_array(target.event_id::text)
      AND audit.payload -> 'targets' = jsonb_build_array(jsonb_build_object(
          'eventId', target.event_id::text, 'payloadHash', trim(target.payload_hash)))
      AND length(trim(audit.payload ->> 'actorId')) > 0
      AND audit.payload ->> 'reason' IN
          ('CREDENTIAL_EXPOSURE', 'PERSONAL_DATA_EXPOSURE', 'SENSITIVE_DATA_EXPOSURE')
      AND audit.payload ->> 'erasedAt' IS NOT NULL
$$ LANGUAGE sql STABLE;

CREATE OR REPLACE FUNCTION guard_assessment_event_erasure() RETURNS trigger AS $$
DECLARE
    audit_id text;
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'assessment evidence is append-only';
    END IF;
    audit_id := NEW.payload ->> 'erasureEventId';
    IF OLD.event_type NOT IN ('FILE_CHANGED', 'FILE_SNAPSHOT', 'PTY_COMMAND',
                             'PTY_OUTPUT', 'AI_REQUEST', 'AI_RESPONSE', 'EDITOR_PASTE',
                               'AI_POLICY_DENIED', 'IDE_AI_SETTINGS_CHANGED', 'AI_TOOL_CALL', 'AI_TURN_FINISHED', 'AGENT_EDIT_APPLIED', 'AGENT_EDIT_REVERTED', 'AGENT_EDIT_PROPOSED', 'AGENT_EDIT_RESOLVED')
       OR assessment_erasure_audit(OLD) IS NOT NULL
       OR audit_id IS NULL
       OR audit_id !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
       OR NEW.payload IS DISTINCT FROM jsonb_build_object('erased', true, 'erasureEventId', audit_id)
       OR NEW.payload_canonical IS DISTINCT FROM
          ('{"erased":true,"erasureEventId":"' || audit_id || '"}')
       OR (to_jsonb(NEW) - 'payload' - 'payload_canonical') IS DISTINCT FROM
          (to_jsonb(OLD) - 'payload' - 'payload_canonical') THEN
        RAISE EXCEPTION 'assessment evidence is append-only except audited payload erasure';
    END IF;
    IF assessment_erasure_audit(NEW) IS NULL THEN
        RAISE EXCEPTION 'payload erasure requires a matching prior audit event';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
