-- The refactoring baseline now records the analyzed language, the style checks the rubric selected and
-- the hash of the non-test files that identify the starter. A statement-only or readme-only commit keeps
-- the same source hash and reuses the ready baseline. Additive and nullable: rows written before this
-- migration keep the template-commit lookup until a new baseline is requested.
ALTER TABLE refactoring_baselines ADD COLUMN language varchar(32);
ALTER TABLE refactoring_baselines ADD COLUMN style_checks varchar(255);
ALTER TABLE refactoring_baselines ADD COLUMN source_hash varchar(64);

CREATE INDEX ix_refactoring_baseline_source
    ON refactoring_baselines (challenge_id, source_hash, tests_commit_sha, requested_at);

-- The legacy template/tests index only covers rows without a source hash. Rows with an identity
-- hash use the source/style index below, so a rubric change can request a new pending run while
-- the previous one is still running.
DROP INDEX ux_refactoring_baseline_pending;

CREATE UNIQUE INDEX ux_refactoring_baseline_pending
    ON refactoring_baselines (challenge_id, template_commit_sha, tests_commit_sha)
    WHERE status = 'PENDING' AND source_hash IS NULL;

-- Concurrent saves of the same starter, tests and rubric cannot duplicate the pending work.
CREATE UNIQUE INDEX ux_refactoring_baseline_source_pending
    ON refactoring_baselines (challenge_id, source_hash, tests_commit_sha, style_checks)
    WHERE status = 'PENDING' AND source_hash IS NOT NULL;

-- The challenge keeps the identity hash of its current starter so an attempt can find the reused baseline
-- without reading Git, and each attempt binding freezes the hash it started from.
ALTER TABLE practical_challenges ADD COLUMN refactoring_source_hash varchar(64);
ALTER TABLE attempt_template_bindings ADD COLUMN refactoring_source_hash varchar(64);

-- Inert while app.toolchain.javascript.enabled is false. The JavaScript refactoring preset scores the
-- deterministic maintainability dimensions instead of correctness alone.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('c5200116-0000-4000-8000-000000000001' AS uuid), 'javascript-refactoring', 1,
       CAST(50 AS double precision), 'JAVASCRIPT', 'node-22-sandbox', true,
       'NAMING,LONG_METHOD,DUPLICATE_LITERAL'
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'javascript-refactoring' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('c5200116-0000-4000-8000-000000000002' AS uuid), 'CORRECTNESS', 40),
        (CAST('c5200116-0000-4000-8000-000000000003' AS uuid), 'PERFORMANCE', 0),
        (CAST('c5200116-0000-4000-8000-000000000004' AS uuid), 'COMPLEXITY', 40),
        (CAST('c5200116-0000-4000-8000-000000000005' AS uuid), 'STYLE', 20)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'javascript-refactoring' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
