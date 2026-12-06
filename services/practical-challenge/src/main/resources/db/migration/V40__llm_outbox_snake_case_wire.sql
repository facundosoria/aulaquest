-- contratos-kafka v8 moves the JSON of llm.events to snake_case. llm_event_outbox.event_body keeps the already
-- serialized envelope and the dispatcher sends it verbatim, so a row still waiting at the cutover would leave in the
-- previous camelCase format and be rejected by a snake_case-only llm-service.
--
-- This renames only the KEYS of ATTEMPT_CLOSED rows that have not been sent yet (PENDING, HELD):
--   envelope: eventId, eventType, eventVersion
--   payload:  attemptId, courseCohortId, learnerId, challengeId, conversationId
--   transcript turns: interactionId
-- Values and transcript text are preserved (timestamp, producer, position, role, content, at and outcome are not
-- touched), but the body is re-serialized by jsonb: it is semantically equal, NOT byte-for-byte equal (key order,
-- whitespace and \uXXXX escapes may change, and a duplicated key keeps its last value). Only rows that are not
-- converted keep their exact bytes. PUBLISHED and FAILED rows are history and are left alone.
--
-- Idempotent: an old key is renamed when the new one is absent; when both are present the snake_case value wins and
-- the old key is dropped. A row that ends up unchanged is not updated, so a body already in snake_case is a no-op.
-- A body that is not a valid JSON object (or cannot be represented as jsonb, e.g. it contains \u0000) is left as it
-- is and reported as a warning instead of failing the deploy.
--
-- Assumes a single-instance cutover: an old instance still running can send a camelCase body just before this
-- commits and mark it PUBLISHED. The version number must be re-checked at merge time (outOfOrder is false).
--
-- Rollback note: after rolling the service back to a version that predates the snake_case wire, the rows converted
-- here stay in snake_case; that version would send them as they are.

CREATE OR REPLACE FUNCTION pg_temp.llm_rename_keys(obj jsonb, old_keys text[], new_keys text[]) RETURNS jsonb AS $$
DECLARE
    result jsonb := obj;
    i integer;
BEGIN
    IF obj IS NULL OR jsonb_typeof(obj) <> 'object' THEN
        RETURN obj;
    END IF;
    FOR i IN 1 .. array_length(old_keys, 1) LOOP
        IF jsonb_exists(result, old_keys[i]) THEN
            IF jsonb_exists(result, new_keys[i]) THEN
                result := result - old_keys[i];
            ELSE
                result := (result - old_keys[i]) || jsonb_build_object(new_keys[i], result -> old_keys[i]);
            END IF;
        END IF;
    END LOOP;
    RETURN result;
END;
$$ LANGUAGE plpgsql IMMUTABLE;

DO $$
DECLARE
    pending record;
    original jsonb;
    converted jsonb;
    body jsonb;
    turns jsonb;
BEGIN
    FOR pending IN
        SELECT event_id, event_body
        FROM llm_event_outbox
        WHERE status IN ('PENDING', 'HELD') AND event_type = 'ATTEMPT_CLOSED'
        FOR UPDATE
    LOOP
        BEGIN
            original := pending.event_body::jsonb;
            IF jsonb_typeof(original) <> 'object' THEN
                RAISE WARNING 'llm_event_outbox % left unchanged: the body is not a JSON object', pending.event_id;
                CONTINUE;
            END IF;
            converted := pg_temp.llm_rename_keys(original,
                ARRAY['eventId', 'eventType', 'eventVersion'],
                ARRAY['event_id', 'event_type', 'event_version']);
            body := converted -> 'payload';
            IF body IS NOT NULL AND jsonb_typeof(body) = 'object' THEN
                body := pg_temp.llm_rename_keys(body,
                    ARRAY['attemptId', 'courseCohortId', 'learnerId', 'challengeId', 'conversationId'],
                    ARRAY['attempt_id', 'course_cohort_id', 'learner_id', 'challenge_id', 'conversation_id']);
                turns := body -> 'transcript';
                IF turns IS NOT NULL AND jsonb_typeof(turns) = 'array' THEN
                    body := jsonb_set(body, '{transcript}', COALESCE((
                        SELECT jsonb_agg(pg_temp.llm_rename_keys(turn.value, ARRAY['interactionId'],
                                                                 ARRAY['interaction_id']) ORDER BY turn.ord)
                        FROM jsonb_array_elements(turns) WITH ORDINALITY AS turn(value, ord)
                    ), '[]'::jsonb));
                END IF;
                converted := jsonb_set(converted, '{payload}', body);
            END IF;
            IF converted IS DISTINCT FROM original THEN
                UPDATE llm_event_outbox SET event_body = converted::text WHERE event_id = pending.event_id;
            END IF;
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING 'llm_event_outbox % left unchanged: %', pending.event_id, SQLERRM;
        END;
    END LOOP;
END;
$$;

DROP FUNCTION pg_temp.llm_rename_keys(jsonb, text[], text[]);
