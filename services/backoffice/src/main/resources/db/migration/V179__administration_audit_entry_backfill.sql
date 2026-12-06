-- Temporary sanitizer matching AuditSnapshotSanitizer (scalar secret carriers + nested keys). Dropped at end.
CREATE OR REPLACE FUNCTION administration.audit_mask_snapshot(snapshot jsonb, key_hint text)
RETURNS jsonb
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    norm_hint text;
    result jsonb;
BEGIN
    IF snapshot IS NULL OR jsonb_typeof(snapshot) = 'null' THEN
        RETURN snapshot;
    END IF;

    IF jsonb_typeof(snapshot) = 'object' THEN
        SELECT COALESCE(
            jsonb_object_agg(
                entry.key,
                CASE
                    WHEN normalized_entry <> 'maxtokens'
                         AND normalized_entry ~ '(apikey|token|password|secret|authorization|privatekey)'
                        THEN to_jsonb('****'::text)
                    WHEN entry.key IN ('value', 'default_value')
                        THEN administration.audit_mask_snapshot(entry.value, key_hint)
                    ELSE administration.audit_mask_snapshot(entry.value, NULL)
                END
            ),
            '{}'::jsonb
        )
        INTO result
        FROM (
            SELECT e.key,
                   e.value,
                   lower(regexp_replace(e.key, '[^A-Za-z0-9]', '', 'g')) AS normalized_entry
            FROM jsonb_each(snapshot) e
        ) entry;
        RETURN result;
    END IF;

    IF jsonb_typeof(snapshot) = 'array' THEN
        SELECT COALESCE(
            jsonb_agg(administration.audit_mask_snapshot(elem.val, key_hint) ORDER BY elem.ord),
            '[]'::jsonb
        )
        INTO result
        FROM jsonb_array_elements(snapshot) WITH ORDINALITY elem(val, ord);
        RETURN result;
    END IF;

    IF key_hint IS NOT NULL AND jsonb_typeof(snapshot) = 'string' THEN
        norm_hint := lower(regexp_replace(key_hint, '[^A-Za-z0-9]', '', 'g'));
        IF norm_hint <> 'maxtokens'
           AND norm_hint ~ '(apikey|token|password|secret|authorization|privatekey)' THEN
            RETURN to_jsonb('****'::text);
        END IF;
    END IF;

    RETURN snapshot;
END
$$;

-- Preserve the organization history exposed by GET /audit, not the global seed history.
WITH history AS (
    SELECT h.*,
           lag(h.value) OVER (
               PARTITION BY h.organization_id, h.param_key ORDER BY h.version
           ) AS previous_value
    FROM administration.organization_parameter_history h
)
INSERT INTO administration.audit_entry (
    id, organization_id, occurred_at, event_type, entity_type, entity_key, entity_label,
    actor_id, actor_name, actor_role, actor_kind, old_value, new_value, reason,
    source, source_event_id
)
SELECT h.id, h.organization_id, h.updated_at AT TIME ZONE 'UTC',
       CASE WHEN h.reason IN ('OVERRIDE_REMOVED', 'ORGANIZATION_PARAMETER_DELETED')
            THEN 'PARAMETER_DELETED' ELSE 'PARAMETER_CHANGED' END,
       CASE WHEN h.reason = 'ORGANIZATION_PARAMETER_DELETED'
            THEN 'PARAMETER_DEFINITION' ELSE 'GLOBAL_PARAMETER' END,
       h.param_key, left(coalesce(od.name, gp.name, h.param_key), 200),
       h.updated_by, NULL, NULL,
       CASE WHEN h.updated_by IS NULL OR h.updated_by ~ '^[[:space:]]*$'
                 OR h.updated_by ~ '^SYSTEM(_[A-Z0-9_]+)?$'
            THEN 'SYSTEM' ELSE 'PERSON' END,
       administration.audit_mask_snapshot(
           CASE WHEN h.reason = 'ORGANIZATION_PARAMETER_DELETED'
                THEN h.value ELSE h.previous_value END,
           h.param_key
       ),
       administration.audit_mask_snapshot(
           CASE WHEN h.reason = 'ORGANIZATION_PARAMETER_DELETED' THEN NULL ELSE h.value END,
           h.param_key
       ),
       NULLIF(h.reason, ''), 'backoffice-service', 'organization_parameter_history:' || h.id
FROM history h
LEFT JOIN administration.organization_parameter_definition od
    ON od.organization_id = h.organization_id AND od.param_key = h.param_key
LEFT JOIN administration.global_parameter gp ON gp.param_key = h.param_key
ON CONFLICT DO NOTHING;

-- Definitions retain their creation entry even when they are now deprecated.
INSERT INTO administration.audit_entry (
    id, organization_id, occurred_at, event_type, entity_type, entity_key, entity_label,
    actor_id, actor_name, actor_role, actor_kind, old_value, new_value, reason,
    source, source_event_id
)
SELECT od.id, od.organization_id, od.created_at AT TIME ZONE 'UTC',
       'PARAMETER_DEFINITION_CREATED', 'PARAMETER_DEFINITION', od.param_key,
       left(coalesce(od.name, gp.name, od.param_key), 200), od.created_by, NULL, NULL,
       CASE WHEN od.created_by IS NULL OR od.created_by ~ '^[[:space:]]*$'
                 OR od.created_by ~ '^SYSTEM(_[A-Z0-9_]+)?$'
            THEN 'SYSTEM' ELSE 'PERSON' END,
       NULL,
       administration.audit_mask_snapshot(
           jsonb_build_object(
               'param_key', od.param_key,
               'name', od.name,
               'description', od.description,
               'owner_microservice', od.owner_microservice,
               'parameter_type', od.parameter_type,
               'value_type', od.value_type,
               'validation_rules', od.validation_rules,
               'default_value', od.default_value,
               'status', od.status
           ),
           od.param_key
       ),
       NULL, 'backoffice-service', 'organization_parameter_definition:' || od.id
FROM administration.organization_parameter_definition od
LEFT JOIN administration.global_parameter gp ON gp.param_key = od.param_key
ON CONFLICT DO NOTHING;

DROP FUNCTION IF EXISTS administration.audit_mask_snapshot(jsonb, text);

-- Inspect nested objects and scalar secret carriers for any unmasked values without logging them.
DO $$
BEGIN
    IF EXISTS (
        WITH RECURSIVE snapshots(value, normalized_key, normalized_entity_key) AS (
            SELECT snapshot.value,
                   NULL::text,
                   lower(regexp_replace(coalesce(a.entity_key, ''), '[^A-Za-z0-9]', '', 'g'))
            FROM administration.audit_entry a
            CROSS JOIN LATERAL (VALUES (a.old_value), (a.new_value)) snapshot(value)
            WHERE a.source = 'backoffice-service'
              AND snapshot.value IS NOT NULL
              AND (a.source_event_id LIKE 'organization\_parameter\_history:%' ESCAPE '\'
                   OR a.source_event_id LIKE 'organization\_parameter\_definition:%' ESCAPE '\')
            UNION ALL
            SELECT child.value,
                   child.normalized_key,
                   child.carrier_key
            FROM snapshots parent
            CROSS JOIN LATERAL (
                SELECT entry.value,
                       lower(regexp_replace(entry.key, '[^A-Za-z0-9]', '', 'g')) AS normalized_key,
                       CASE WHEN entry.key IN ('value', 'default_value')
                            THEN parent.normalized_entity_key
                            ELSE NULL::text END AS carrier_key
                FROM jsonb_each(CASE WHEN jsonb_typeof(parent.value) = 'object'
                                    THEN parent.value ELSE '{}'::jsonb END) entry
                UNION ALL
                SELECT element.value,
                       NULL::text,
                       parent.normalized_entity_key
                FROM jsonb_array_elements(CASE WHEN jsonb_typeof(parent.value) = 'array'
                                              THEN parent.value ELSE '[]'::jsonb END) element(value)
            ) child
        )
        SELECT 1 FROM snapshots
        WHERE (normalized_key IS NOT NULL
               AND normalized_key <> 'maxtokens'
               AND normalized_key ~ '(apikey|token|password|secret|authorization|privatekey)'
               AND value IS DISTINCT FROM to_jsonb('****'::text))
           OR (normalized_key IS NULL
               AND normalized_entity_key IS NOT NULL
               AND normalized_entity_key <> 'maxtokens'
               AND normalized_entity_key ~ '(apikey|token|password|secret|authorization|privatekey)'
               AND jsonb_typeof(value) = 'string'
               AND value IS DISTINCT FROM to_jsonb('****'::text))
    ) THEN
        RAISE WARNING 'Audit backfill contains sensitive keys; review historical snapshots without logging their values.';
    END IF;
END
$$;
