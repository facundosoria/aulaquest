-- Additive: the published rubric preset of the TypeScript language (Angular projects). It has no static
-- analyzer, so only correctness and performance carry weight and the style criteria are empty.
-- Idempotent: every row is guarded by its natural key, so a database that already holds it, or a fresh
-- one, ends the same. The development seeder (EngineProfileSeeder) creates the same preset in H2, where
-- Flyway is off. The preset is inert while app.toolchain.typescript.enabled is false: the rubric catalog
-- only lists the presets of enabled languages.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e11' AS uuid), 'typescript-correctness', 1,
       CAST(50 AS double precision), 'TYPESCRIPT', 'node-22-sandbox', true, ''
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'typescript-correctness' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b11' AS uuid), 'CORRECTNESS', 100),
        (CAST('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b12' AS uuid), 'PERFORMANCE', 0),
        (CAST('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b13' AS uuid), 'COMPLEXITY', 0),
        (CAST('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b14' AS uuid), 'STYLE', 0)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'typescript-correctness' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
