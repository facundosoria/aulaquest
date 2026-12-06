-- #84, contratos-kafka v8: el relay envia el JSON persistido sin serializarlo otra vez.
-- Migrar los tres tipos que escribe este servicio antes de reanudar su publicacion.
-- Las filas publicadas conservan su contenido historico; las fallidas no se reactivan.
UPDATE teoricos.outbox_event
SET payload = (
    SELECT jsonb_object_agg(
        CASE envelope.key
            WHEN 'eventId' THEN 'event_id'
            WHEN 'eventType' THEN 'event_type'
            WHEN 'eventVersion' THEN 'event_version'
            ELSE envelope.key
        END,
        CASE WHEN envelope.key = 'payload' THEN (
            SELECT jsonb_object_agg(
                CASE body.key
                    WHEN 'attemptId' THEN 'attempt_id'
                    WHEN 'submittedAt' THEN 'submitted_at'
                    WHEN 'challengeId' THEN 'challenge_id'
                    WHEN 'contentId' THEN 'content_id'
                    ELSE body.key
                END,
                body.value
            )
            FROM jsonb_each(envelope.value) AS body
        ) ELSE envelope.value END
    )
    FROM jsonb_each(payload) AS envelope
) || '{"event_version": 1}'::jsonb
WHERE status IN ('PENDING', 'FAILED')
  AND event_type IN ('CHALLENGE_CORRECTED', 'ATTEMPT_FINALIZED', 'THEORETICAL_CONTENT_PERSISTED')
  AND jsonb_typeof(payload) = 'object'
  AND jsonb_typeof(payload -> 'payload') = 'object';
