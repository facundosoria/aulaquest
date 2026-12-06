-- Additive: the published rubric preset of the JavaScript language. It has no static
-- analyzer, so only correctness carries weight and the style criteria are empty.
-- Idempotent: every row is guarded by its natural key, so a database that already holds it, or a fresh
-- one, ends the same. The development seeder (EngineProfileSeeder) creates the same preset in H2, where
-- Flyway is off. The preset is inert while app.toolchain.javascript.enabled is false: the rubric catalog
-- only lists the presets of enabled languages.
INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('1e85fbf8-8bb7-447a-85be-82d900c44146' AS uuid), 'javascript-correctness', 1,
       CAST(50 AS double precision), 'JAVASCRIPT', 'node-22-sandbox', true, ''
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'javascript-correctness' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('5c56361b-9272-4a50-a45f-a3d45f4ea8d1' AS uuid), 'CORRECTNESS', 100),
        (CAST('5c56361b-9272-4a50-a45f-a3d45f4ea8d2' AS uuid), 'PERFORMANCE', 0),
        (CAST('5c56361b-9272-4a50-a45f-a3d45f4ea8d3' AS uuid), 'COMPLEXITY', 0),
        (CAST('5c56361b-9272-4a50-a45f-a3d45f4ea8d4' AS uuid), 'STYLE', 0)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'javascript-correctness' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
