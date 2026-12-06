-- V63 SQL challenges (SQL_QUERY, an inline challenge type solved in the browser and graded on the server).
-- Additive and idempotent: nothing existing changes.
--
-- 1. inline_item_verdicts.detail keeps the feedback of an item as JSON. An SQL attempt has one item per
--    dataset; the detail of the visible dataset carries the expected and the obtained result.
-- 2. The published rubric preset of the SQL language. It has no static analyzer and nothing is run in a
--    sandbox, so only correctness carries weight and the style criteria are empty. It is inert while
--    app.sql.enabled is false. The development seeder (EngineProfileSeeder) creates the same preset in H2,
--    where Flyway is off.

ALTER TABLE inline_item_verdicts ADD COLUMN IF NOT EXISTS detail text;

INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active, style_checks)
SELECT CAST('6d1c3a3e-5d52-4f0c-8c1e-0f0f4a7d2b61' AS uuid), 'sql-correctness', 1,
       CAST(50 AS double precision), 'SQL', NULL, true, ''
WHERE NOT EXISTS (
    SELECT 1 FROM evaluation_profiles
    WHERE name = 'sql-correctness' AND version = 1 AND owner_challenge_id IS NULL);

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
SELECT w.weight_id, p.evaluation_profile_id, w.dimension, w.weight
FROM (VALUES
        (CAST('7e2d4b4f-6e63-4a1d-9d2f-1a1a5b8e3c71' AS uuid), 'CORRECTNESS', 100),
        (CAST('7e2d4b4f-6e63-4a1d-9d2f-1a1a5b8e3c72' AS uuid), 'PERFORMANCE', 0),
        (CAST('7e2d4b4f-6e63-4a1d-9d2f-1a1a5b8e3c73' AS uuid), 'COMPLEXITY', 0),
        (CAST('7e2d4b4f-6e63-4a1d-9d2f-1a1a5b8e3c74' AS uuid), 'STYLE', 0)
     ) AS w(weight_id, dimension, weight)
JOIN evaluation_profiles p
  ON p.name = 'sql-correctness' AND p.version = 1 AND p.owner_challenge_id IS NULL
WHERE NOT EXISTS (
    SELECT 1 FROM profile_dimension_weights existing
    WHERE existing.evaluation_profile_id = p.evaluation_profile_id AND existing.dimension = w.dimension);
