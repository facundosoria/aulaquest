-- Additive: the default rubric of a TypeScript refactoring challenge. A refactoring challenge without a rubric of
-- its own reads the preset "<language>-refactoring", and only JavaScript had one (V116), so every draft preview and
-- every attempt of a TypeScript refactoring challenge was refused with "The legacy evaluation profile is
-- unavailable". Same weights and style checks as the JavaScript preset: the deterministic maintainability
-- dimensions score the refactoring instead of correctness alone.
-- Idempotent: every row is guarded by its natural key. The development seeder (EngineProfileSeeder) creates the
-- same preset in H2, where Flyway is off. Inert while app.toolchain.typescript.enabled is false.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('c5200182-0000-4000-8000-000000000001' AS uuid), 'typescript-refactoring', 1,
       CAST(50 AS double precision), 'TYPESCRIPT', 'node-22-sandbox', true,
       'NAMING,LONG_METHOD,DUPLICATE_LITERAL'
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'typescript-refactoring' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('c5200182-0000-4000-8000-000000000002' AS uuid), 'CORRECTNESS', 40),
        (CAST('c5200182-0000-4000-8000-000000000003' AS uuid), 'PERFORMANCE', 0),
        (CAST('c5200182-0000-4000-8000-000000000004' AS uuid), 'COMPLEXITY', 40),
        (CAST('c5200182-0000-4000-8000-000000000005' AS uuid), 'STYLE', 20)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'typescript-refactoring' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
