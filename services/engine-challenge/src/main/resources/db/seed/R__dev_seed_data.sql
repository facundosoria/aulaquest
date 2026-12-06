-- Development seed data (repeatable migration — dev profile only).
-- Provides a minimal, reproducible dataset so any team member or reviewer
-- can exercise the full Sprint 2 API and demo flows immediately after running:
--   docker compose -f .compose/docker-compose.yml up --build
--
-- UUIDs are fixed and canonical across restarts.
--
-- Author UUID represents fictional professor prof-01.
-- Student UUIDs represent fictional students.

-- -------------------------------------------------------------------------
-- Clean slate: scoped deletion preserving unrelated rows and respecting FKs
-- -------------------------------------------------------------------------
-- Remove demo-owned children before their attempt, outbox and version parents.
DELETE FROM attempt_result_propagation
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_grade_revision_conflict
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_grade_revision
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_reversal
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_ai_evaluation
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM student_daily_streak_claim
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM student_streak_claim
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_streak_snapshot
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_criterion_score
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_experience_row
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_experience_modifier
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM practical_attempt_event_receipt
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_result
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_liquidation_rejection
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt_liquidation_confirmation
WHERE attempt_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM outbox_event
WHERE aggregate_id IN (
    SELECT id FROM attempt WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
    )
);

DELETE FROM attempt
WHERE challenge_id IN (
    'aaaaaaaa-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000002',
    'bbbbbbbb-0000-4000-8000-000000000003',
    'bbbbbbbb-0000-4000-8000-000000000004'
);

DELETE FROM challenge_progress
WHERE challenge_id IN (
    'aaaaaaaa-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000002',
    'bbbbbbbb-0000-4000-8000-000000000003',
    'bbbbbbbb-0000-4000-8000-000000000004'
);

DELETE FROM practical_content_receipt
WHERE challenge_id IN (
    'aaaaaaaa-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000002',
    'bbbbbbbb-0000-4000-8000-000000000003',
    'bbbbbbbb-0000-4000-8000-000000000004'
);

DELETE FROM challenge_publication_revision
WHERE challenge_id IN (
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
        'bbbbbbbb-0000-4000-8000-000000000003',
        'bbbbbbbb-0000-4000-8000-000000000004'
);

DELETE FROM challenge_version
WHERE challenge_id IN (
    'aaaaaaaa-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000002',
    'bbbbbbbb-0000-4000-8000-000000000003',
    'bbbbbbbb-0000-4000-8000-000000000004'
);


-- -------------------------------------------------------------------------
-- Canonical IDs for reference:
-- prof-01    : 11111111-1111-4111-8111-111111111111
-- student-01 : 00000000-0000-4000-8000-000000000099
-- student-02 : 00000000-0000-4000-8000-000000000098
-- course-01  : 00000000-0000-4000-8000-000000000010
-- node-01    : 00000000-0000-4000-8000-000000000020
-- -------------------------------------------------------------------------

-- -------------------------------------------------------------------------
-- Challenge A — DRAFT (THEORETICAL, use to test publish / edit / archive)
-- Includes Version 1 so publish succeeds when content is confirmed.
-- -------------------------------------------------------------------------
INSERT INTO challenge (id, organization_id, author_id, type, status, current_version, created_by, created_at)
VALUES (
    'aaaaaaaa-0000-4000-8000-000000000001',
    '${dev_organization_id}',
    '11111111-1111-4111-8111-111111111111',
    'THEORETICAL',
    'DRAFT',
    1,
    '11111111-1111-4111-8111-111111111111',
    now()
)
ON CONFLICT (id) DO UPDATE SET
    organization_id = EXCLUDED.organization_id, author_id = EXCLUDED.author_id,
    type = EXCLUDED.type, status = EXCLUDED.status, current_version = EXCLUDED.current_version,
    created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at,
    updated_at = NULL, archived_at = NULL;

INSERT INTO challenge_version (
    id, challenge_id, version_number, title, description,
    difficulty, content_reference, approval_threshold, retries, mandatory,
    items_allowed, llm_allowed,
    created_by, created_at
) VALUES (
    'cccccccc-0000-4000-8000-000000000000',
    'aaaaaaaa-0000-4000-8000-000000000001',
    1,
    'Seed challenge — Borrador Teórico',
    'Desafío en borrador preparado para prueba de publicación.',
    'BASIC',
    'content-ref-seed-000',
    60,
    3,
    true,
    false,
    false,
    '11111111-1111-4111-8111-111111111111',
    now()
);

INSERT INTO practical_content_receipt (challenge_id, event_id, received_at)
VALUES (
    'aaaaaaaa-0000-4000-8000-000000000001',
    '00000000-0000-4000-8000-000000000000',
    now()
);

-- -------------------------------------------------------------------------
-- Challenge B — PUBLISHED (PRACTICAL, test HU19 / HU20 with workspace / T05)
-- -------------------------------------------------------------------------
INSERT INTO challenge (id, organization_id, author_id, type, status, current_version, created_by, created_at)
VALUES (
    'bbbbbbbb-0000-4000-8000-000000000001',
    '${dev_organization_id}',
    '11111111-1111-4111-8111-111111111111',
    'PRACTICAL',
    'PUBLISHED',
    1,
    '11111111-1111-4111-8111-111111111111',
    now()
)
ON CONFLICT (id) DO UPDATE SET
    organization_id = EXCLUDED.organization_id, author_id = EXCLUDED.author_id,
    type = EXCLUDED.type, status = EXCLUDED.status, current_version = EXCLUDED.current_version,
    created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at,
    updated_at = NULL, archived_at = NULL;

INSERT INTO challenge_version (
    id, challenge_id, version_number, title, description,
    difficulty, content_reference, approval_threshold, retries, mandatory,
    items_allowed, llm_allowed,
    created_by, created_at
) VALUES (
    'cccccccc-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000001',
    1,
    'Seed challenge — Práctico REST Spring Boot',
    'Desafío práctico con workspace y corrección diferida contra Tema 05.',
    'MEDIUM',
    'content-ref-seed-001',
    60,
    3,
    true,
    false,
    false,
    '11111111-1111-4111-8111-111111111111',
    now()
);

-- -------------------------------------------------------------------------
-- Challenge C — PUBLISHED (THEORETICAL, test HU17 / HU18 with T04 questions)
-- -------------------------------------------------------------------------
INSERT INTO challenge (id, organization_id, author_id, type, status, current_version, created_by, created_at)
VALUES (
    'bbbbbbbb-0000-4000-8000-000000000002',
    '${dev_organization_id}',
    '11111111-1111-4111-8111-111111111111',
    'THEORETICAL',
    'PUBLISHED',
    1,
    '11111111-1111-4111-8111-111111111111',
    now()
)
ON CONFLICT (id) DO UPDATE SET
    organization_id = EXCLUDED.organization_id, author_id = EXCLUDED.author_id,
    type = EXCLUDED.type, status = EXCLUDED.status, current_version = EXCLUDED.current_version,
    created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at,
    updated_at = NULL, archived_at = NULL;

INSERT INTO challenge_version (
    id, challenge_id, version_number, title, description,
    difficulty, content_reference, approval_threshold, retries, mandatory,
    items_allowed, llm_allowed,
    created_by, created_at
) VALUES (
    'cccccccc-0000-4000-8000-000000000002',
    'bbbbbbbb-0000-4000-8000-000000000002',
    1,
    'Seed challenge — Teórico Algoritmos y Estructuras',
    'Preguntas teóricas corregidas por Tema 04 con evaluación diferida.',
    'MEDIUM',
    'content-ref-seed-002',
    70,
    2,
    false,
    false,
    false,
    '11111111-1111-4111-8111-111111111111',
    now()
);

-- -------------------------------------------------------------------------
-- Challenge D — PUBLISHED (LLM, test HU30 / HU31 with item effects and PAR-02)
-- Note: LLM challenges award XP only (never coins), per platform agreement.
-- -------------------------------------------------------------------------
INSERT INTO challenge (id, organization_id, author_id, type, status, current_version, created_by, created_at)
VALUES (
    'bbbbbbbb-0000-4000-8000-000000000003',
    '${dev_organization_id}',
    '11111111-1111-4111-8111-111111111111',
    'THEORETICAL',
    'PUBLISHED',
    1,
    '11111111-1111-4111-8111-111111111111',
    now()
)
ON CONFLICT (id) DO UPDATE SET
    organization_id = EXCLUDED.organization_id, author_id = EXCLUDED.author_id,
    type = EXCLUDED.type, status = EXCLUDED.status, current_version = EXCLUDED.current_version,
    created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at,
    updated_at = NULL, archived_at = NULL;

INSERT INTO challenge_version (
    id, challenge_id, version_number, title, description,
    difficulty, content_reference, approval_threshold, retries, mandatory,
    items_allowed, max_items_per_attempt, allowed_item_effects,
    llm_allowed, llm_complexity,
    created_by, created_at
) VALUES (
    'cccccccc-0000-4000-8000-000000000003',
    'bbbbbbbb-0000-4000-8000-000000000003',
    1,
    'Seed challenge — Tutoría Inteligente IA LLM',
    'Desafío adaptativo con evaluación LLM (PAR-02) y soporte de ítems equipados.',
    'ADVANCED',
    'content-ref-seed-003',
    70,
    2,
    false,
    true,
    2,
    'BOOST_COINS,BOOST_XP,SHIELD',
    true,
    'high',
    '11111111-1111-4111-8111-111111111111',
    now()
);

-- -------------------------------------------------------------------------
-- Challenge E — PUBLISHED (RECOVERY, test HU26 life recovery challenge)
-- -------------------------------------------------------------------------
INSERT INTO challenge (id, organization_id, author_id, type, status, current_version, created_by, created_at)
VALUES (
    'bbbbbbbb-0000-4000-8000-000000000004',
    '${dev_organization_id}',
    '11111111-1111-4111-8111-111111111111',
    'THEORETICAL',
    'PUBLISHED',
    1,
    '11111111-1111-4111-8111-111111111111',
    now()
)
ON CONFLICT (id) DO UPDATE SET
    organization_id = EXCLUDED.organization_id, author_id = EXCLUDED.author_id,
    type = EXCLUDED.type, status = EXCLUDED.status, current_version = EXCLUDED.current_version,
    created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at,
    updated_at = NULL, archived_at = NULL;

INSERT INTO challenge_version (
    id, challenge_id, version_number, title, description,
    difficulty, content_reference, approval_threshold, retries, mandatory,
    items_allowed, llm_allowed,
    created_by, created_at
) VALUES (
    'cccccccc-0000-4000-8000-000000000004',
    'bbbbbbbb-0000-4000-8000-000000000004',
    1,
    'Seed challenge — Recuperación de Vida',
    'Desafío express de recuperación que otorga una vida al aprobar.',
    'BASIC',
    'content-ref-seed-004',
    50,
    1,
    false,
    false,
    false,
    '11111111-1111-4111-8111-111111111111',
    now()
);

-- -------------------------------------------------------------------------
-- Attempt 1 — STARTED on Challenge B (PRACTICAL opening / in-flight demo)
-- -------------------------------------------------------------------------
INSERT INTO attempt (
    id, organization_id, student_id, challenge_id, challenge_version_id, course_id, node_id,
    attempt_number, effective_retries, reward_parameters_snapshot, status, correction_idempotency_key,
    active_attempt_key, category, is_late, is_mandatory,
    created_by, created_at, started_at
) VALUES (
    'dddddddd-0000-4000-8000-000000000001',
    '${dev_organization_id}',
    '00000000-0000-4000-8000-000000000099',
    'bbbbbbbb-0000-4000-8000-000000000001',
    'cccccccc-0000-4000-8000-000000000001',
    '00000000-0000-4000-8000-000000000010',
    '00000000-0000-4000-8000-000000000020',
    1,
    3,
    '{"xpByDifficulty":{"easy":100,"medium":250,"hard":500},"personalizedXpByComplexity":{"low":10,"medium":20,"high":30},"qualityVariationPercent":15,"aiBonusPenaltyPercent":20,"versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},"coinsByRequirement":{"mandatory":100,"optional":50},"maxRetries":3,"configurationRevision":0}',
    'STARTED',
    'seed-idempotency-key-001',
    '00000000-0000-4000-8000-000000000099:bbbbbbbb-0000-4000-8000-000000000001:00000000-0000-4000-8000-000000000010',
    'NORMAL',
    false,
    true,
    '00000000-0000-4000-8000-000000000099',
    now(),
    now()
);

-- -------------------------------------------------------------------------
-- Attempt 2 — SUBMITTED on Challenge C (THEORETICAL callback ready)
-- Seeded in SUBMITTED state so that the correction callback executes immediately.
-- -------------------------------------------------------------------------
INSERT INTO attempt (
    id, organization_id, student_id, challenge_id, challenge_version_id, course_id, node_id,
    attempt_number, effective_retries, reward_parameters_snapshot, status, correction_idempotency_key,
    active_attempt_key, category, is_late, is_mandatory,
    created_by, created_at, started_at, submitted_at
) VALUES (
    'dddddddd-0000-4000-8000-000000000002',
    '${dev_organization_id}',
    '00000000-0000-4000-8000-000000000099',
    'bbbbbbbb-0000-4000-8000-000000000002',
    'cccccccc-0000-4000-8000-000000000002',
    '00000000-0000-4000-8000-000000000010',
    '00000000-0000-4000-8000-000000000020',
    1,
    2,
    '{"xpByDifficulty":{"easy":100,"medium":250,"hard":500},"personalizedXpByComplexity":{"low":10,"medium":20,"high":30},"qualityVariationPercent":15,"aiBonusPenaltyPercent":20,"versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},"coinsByRequirement":{"mandatory":100,"optional":50},"maxRetries":3,"configurationRevision":0}',
    'SUBMITTED',
    'seed-idempotency-key-002',
    NULL,
    'NORMAL',
    false,
    false,
    '00000000-0000-4000-8000-000000000099',
    now(),
    now(),
    now()
);
