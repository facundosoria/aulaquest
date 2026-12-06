-- Internal profile the first grade of a plan attempt is stored with. It only owns the FK of the correction and
-- tells the runner which language and sandbox to use; the grade still comes from the plan. Inactive, so it is
-- never offered as a rubric.
INSERT INTO evaluation_profiles (evaluation_profile_id, name, version, correctness_threshold, is_active, language)
SELECT '00000000-0000-4000-8000-0000000e1751', 'plan-retest', 1, 0, false, 'JAVA'
WHERE NOT EXISTS (SELECT 1 FROM evaluation_profiles WHERE name = 'plan-retest' AND version = 1);
