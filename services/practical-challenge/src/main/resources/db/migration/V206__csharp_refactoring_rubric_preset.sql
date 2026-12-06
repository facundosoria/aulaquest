-- Additive: the default rubric of a C# refactoring challenge. A refactoring challenge without a rubric of its own
-- reads the preset "<language>-refactoring", and C# only had "csharp-correctness" (V106), so a C# refactoring
-- challenge would have had no rubric for its draft preview nor for its attempts (the failure V192 fixed for
-- TypeScript). The C# analyzer scores the same two static dimensions as the JavaScript one (complexity from
-- branching and nesting, style from the selected checks) and evaluates the same default style checks, so the preset
-- weighs them the same way. The image id is the one of the other C# preset.
-- Idempotent: every row is guarded by its natural key. The development seeder (EngineProfileSeeder) creates the
-- same preset in H2, where Flyway is off. Inert while app.challenge.refactoring.csharp.enabled is false.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('c5200204-0000-4000-8000-000000000001' AS uuid), 'csharp-refactoring', 1,
       CAST(50 AS double precision), 'CSHARP', 'dotnet-sdk-10-proposed', true,
       'NAMING,LONG_METHOD,DUPLICATE_LITERAL'
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'csharp-refactoring' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('c5200204-0000-4000-8000-000000000002' AS uuid), 'CORRECTNESS', 40),
        (CAST('c5200204-0000-4000-8000-000000000003' AS uuid), 'PERFORMANCE', 0),
        (CAST('c5200204-0000-4000-8000-000000000004' AS uuid), 'COMPLEXITY', 40),
        (CAST('c5200204-0000-4000-8000-000000000005' AS uuid), 'STYLE', 20)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'csharp-refactoring' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
