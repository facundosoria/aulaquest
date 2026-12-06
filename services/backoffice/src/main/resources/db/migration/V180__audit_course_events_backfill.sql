-- Recover only retained T02 governance facts; never infer missing history or names.
-- ARCHIVED is present only where the historical ingestion flag allowed it.
-- Flyway runs as owner. Keep per-row tenant context for RLS-enabled deployments.
DO $backfill$
DECLARE
    uuid_pattern CONSTANT TEXT := '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$';
    instant_pattern CONSTANT TEXT := '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{1,9})?(Z|[+-][0-9]{2}:[0-9]{2})$';
    previous_organization TEXT := current_setting('app.current_organization', true);
    previous_course TEXT := current_setting('app.current_course', true);
    candidate RECORD;
    facts JSONB;
    field_name TEXT;
    field_value TEXT;
    invalid BOOLEAN;
    cohort UUID;
    professor UUID;
    actor UUID;
    actor_text TEXT;
    instant_text TEXT;
    happened_at TIMESTAMPTZ;
    entity_code TEXT;
    snapshot JSONB;
BEGIN
    FOR candidate IN
        SELECT event_id, event_type, organization_id, occurred_at, payload
        FROM reporting.ingested_event
        WHERE topic = 'courses.events'
          AND source_team = 'T02'
          AND event_type IN ('COURSE_COHORT_ACTIVATED', 'COURSE_COHORT_ARCHIVED',
                             'PROFESSOR_ASSIGNED', 'PROFESSOR_UNASSIGNED',
                             'COURSE_COHORT_AI_TOGGLED')
        ORDER BY received_at, id
    LOOP
        -- A row-local subtransaction also catches impossible calendar dates.
        -- Regex alone would accept, for example, February 30 or hour 99.
        BEGIN
            IF jsonb_typeof(candidate.payload) IS DISTINCT FROM 'object'
               OR candidate.organization_id IS NULL
               OR candidate.event_id !~ uuid_pattern THEN
                CONTINUE;
            END IF;

            -- Prefer snake_case when present, including explicit JSON null.
            SELECT jsonb_object_agg(names.wire, COALESCE(candidate.payload -> names.wire,
                                                        candidate.payload -> names.legacy, 'null'::jsonb))
            INTO facts
            FROM (VALUES
                ('course_cohort_id', 'courseCohortId'), ('course_base_id', 'courseBaseId'),
                ('actor_id', 'actorId'), ('professor_id', 'professorId'), ('user_id', 'userId'),
                ('assigned_by_user_id', 'assignedByUserId'), ('unassigned_by_user_id', 'unassignedByUserId'),
                ('start_date', 'startDate'), ('end_date', 'endDate'), ('role', 'role'),
                ('archived_at', 'archivedAt'), ('assigned_at', 'assignedAt'),
                ('unassigned_at', 'unassignedAt'), ('changed_at', 'changedAt'),
                ('timestamp', 'timestamp'), ('ai_enabled', 'aiEnabled')
            ) AS names(wire, legacy);

            invalid := FALSE;
            FOREACH field_name IN ARRAY ARRAY['course_cohort_id', 'course_base_id', 'actor_id'] LOOP
                field_value := facts ->> field_name;
                IF (field_name = 'course_cohort_id' AND field_value IS NULL)
                   OR (field_value IS NOT NULL AND
                       (jsonb_typeof(facts -> field_name) <> 'string' OR field_value !~ uuid_pattern)) THEN
                    invalid := TRUE;
                END IF;
            END LOOP;
            IF invalid THEN
                CONTINUE;
            END IF;

            cohort := CASE WHEN facts ->> 'course_cohort_id' ~ uuid_pattern
                           THEN (facts ->> 'course_cohort_id')::uuid END;
            actor_text := facts ->> 'actor_id';
            professor := NULL;
            IF candidate.event_type IN ('PROFESSOR_ASSIGNED', 'PROFESSOR_UNASSIGNED') THEN
                -- user_id is a legacy professor alias, never an actor alias.
                field_value := COALESCE(facts ->> 'professor_id', facts ->> 'user_id');
                professor := CASE WHEN field_value ~ uuid_pattern THEN field_value::uuid END;
                IF professor IS NULL THEN
                    CONTINUE;
                END IF;
                IF actor_text IS NULL THEN
                    actor_text := facts ->> CASE WHEN candidate.event_type = 'PROFESSOR_ASSIGNED'
                                                THEN 'assigned_by_user_id' ELSE 'unassigned_by_user_id' END;
                END IF;
            END IF;
            IF actor_text IS NOT NULL AND actor_text !~ uuid_pattern THEN
                CONTINUE;
            END IF;
            actor := CASE WHEN actor_text ~ uuid_pattern THEN actor_text::uuid END;

            -- occurred_at is the persisted envelope timestamp (V15: NOT NULL).
            -- Keep the live fallback order for any legacy nullable deployment.
            happened_at := candidate.occurred_at;
            IF happened_at IS NULL THEN
                instant_text := facts ->> CASE candidate.event_type
                    WHEN 'COURSE_COHORT_ARCHIVED' THEN 'archived_at'
                    WHEN 'PROFESSOR_ASSIGNED' THEN 'assigned_at'
                    WHEN 'PROFESSOR_UNASSIGNED' THEN 'unassigned_at'
                    WHEN 'COURSE_COHORT_AI_TOGGLED' THEN 'changed_at'
                    ELSE 'timestamp' END;
                IF instant_text IS NOT NULL AND instant_text !~ instant_pattern THEN
                    CONTINUE;
                END IF;
                happened_at := COALESCE(CASE WHEN instant_text ~ instant_pattern
                                            THEN instant_text::timestamptz END, CURRENT_TIMESTAMP);
            END IF;

            CASE candidate.event_type
                WHEN 'COURSE_COHORT_ACTIVATED' THEN
                    -- The live parser keeps these optional dates as text, not instants.
                    IF (facts ->> 'start_date' IS NOT NULL AND
                        (jsonb_typeof(facts -> 'start_date') <> 'string' OR btrim(facts ->> 'start_date') = ''))
                       OR (facts ->> 'end_date' IS NOT NULL AND
                        (jsonb_typeof(facts -> 'end_date') <> 'string' OR btrim(facts ->> 'end_date') = '')) THEN
                        CONTINUE;
                    END IF;
                    snapshot := jsonb_build_object('status', 'ACTIVE',
                                                   'start_date', facts -> 'start_date',
                                                   'end_date', facts -> 'end_date');
                WHEN 'COURSE_COHORT_ARCHIVED' THEN
                    snapshot := jsonb_build_object('status', 'ARCHIVED');
                WHEN 'PROFESSOR_ASSIGNED' THEN
                    IF jsonb_typeof(facts -> 'role') IS DISTINCT FROM 'string'
                       OR btrim(facts ->> 'role') = '' THEN
                        CONTINUE;
                    END IF;
                    snapshot := jsonb_build_object('professor_id', professor::text,
                                                   'professor_name', NULL, 'role', facts -> 'role');
                WHEN 'PROFESSOR_UNASSIGNED' THEN
                    snapshot := jsonb_build_object('professor_id', professor::text, 'professor_name', NULL);
                ELSE
                    IF jsonb_typeof(facts -> 'ai_enabled') IS DISTINCT FROM 'boolean' THEN
                        CONTINUE;
                    END IF;
                    snapshot := jsonb_build_object('ai_enabled', facts -> 'ai_enabled');
            END CASE;

            entity_code := 'COH-' || upper(left(cohort::text, 8));
            PERFORM set_config('app.current_organization', candidate.organization_id::text, true);
            PERFORM set_config('app.current_course', 'ALL', true);
            INSERT INTO administration.audit_entry (
                organization_id, occurred_at, event_type, entity_type, entity_key, entity_label,
                course_id, actor_id, actor_name, actor_role, actor_kind, old_value, new_value,
                reason, correlation_id, source, source_event_id
            ) VALUES (
                candidate.organization_id, happened_at, candidate.event_type, 'COURSE_COHORT', entity_code, entity_code,
                cohort, actor::text, NULL, NULL, CASE WHEN actor IS NULL THEN 'SYSTEM' ELSE 'PERSON' END,
                CASE WHEN candidate.event_type = 'PROFESSOR_UNASSIGNED' THEN snapshot END,
                CASE WHEN candidate.event_type <> 'PROFESSOR_UNASSIGNED' THEN snapshot END,
                NULL, NULL, 'course-service', candidate.event_id
            ) ON CONFLICT (source, source_event_id) WHERE source_event_id IS NOT NULL DO NOTHING;
        EXCEPTION WHEN data_exception THEN
            -- Invalid source values are skipped, not permission or schema failures.
            CONTINUE;
        END;
    END LOOP;
    PERFORM set_config('app.current_organization', COALESCE(previous_organization, ''), true);
    PERFORM set_config('app.current_course', COALESCE(previous_course, ''), true);
END
$backfill$;
