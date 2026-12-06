-- Inert while app.toolchain.csharp.enabled is false. No runtime profile is published by this migration.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('c5200106-0000-4000-8000-000000000001' AS uuid), 'csharp-correctness', 1,
       CAST(50 AS double precision), 'CSHARP', 'dotnet-sdk-10-proposed', true, ''
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'csharp-correctness' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('c5200106-0000-4000-8000-000000000002' AS uuid), 'CORRECTNESS', 100),
        (CAST('c5200106-0000-4000-8000-000000000003' AS uuid), 'PERFORMANCE', 0),
        (CAST('c5200106-0000-4000-8000-000000000004' AS uuid), 'COMPLEXITY', 0),
        (CAST('c5200106-0000-4000-8000-000000000005' AS uuid), 'STYLE', 0)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'csharp-correctness' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
