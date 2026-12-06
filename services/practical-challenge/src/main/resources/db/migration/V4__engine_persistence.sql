-- V4 engine persistence: the evaluation engine starts writing its result into the
-- correction tables, and three things in the baseline do not fit what it writes.
--
-- 1. engine_corrections.quality was integer NOT NULL. The engine scores with two
--    decimals and a partial correction (dynamic dimensions still pending) has no
--    quality yet, so the column becomes numeric(5,2) and nullable. The cast keeps
--    any value already stored.
-- 2. engine_corrections gets an optimistic lock version, so two concurrent
--    completions of the same correction cannot both win.
-- 3. evaluation_profiles gets the language and the sandbox image the engine needs
--    to rebuild a profile from its row, and the two development profiles are seeded
--    so a correction can reference one. The seed mirrors EngineProfileSeeder, which
--    does the same in the dev profile, where this script does not run.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE engine_corrections ALTER COLUMN quality DROP NOT NULL;
ALTER TABLE engine_corrections ALTER COLUMN quality TYPE numeric(5, 2) USING quality::numeric(5, 2);
ALTER TABLE engine_corrections ADD COLUMN version bigint NOT NULL DEFAULT 0;

ALTER TABLE evaluation_profiles ADD COLUMN language varchar(255) NOT NULL DEFAULT 'JAVA';
ALTER TABLE evaluation_profiles ALTER COLUMN language DROP DEFAULT;
ALTER TABLE evaluation_profiles ADD COLUMN sandbox_image_id varchar(255);

INSERT INTO evaluation_profiles
    (evaluation_profile_id, name, version, correctness_threshold, language, sandbox_image_id, is_active)
VALUES
    ('7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e01', 'introductory', 1, 50, 'JAVA', 'java-21-sandbox', true),
    ('7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e02', 'advanced', 1, 60, 'JAVA', 'java-21-sandbox', true)
ON CONFLICT (evaluation_profile_id) DO NOTHING;

INSERT INTO profile_dimension_weights (profile_dimension_weight_id, evaluation_profile_id, dimension, weight)
VALUES
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b01', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e01', 'CORRECTNESS', 80),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b02', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e01', 'PERFORMANCE', 0),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b03', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e01', 'COMPLEXITY', 0),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b04', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e01', 'STYLE', 20),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b05', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e02', 'CORRECTNESS', 25),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b06', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e02', 'PERFORMANCE', 25),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b07', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e02', 'COMPLEXITY', 25),
    ('3a9f0c11-5e2d-4c7a-8b31-0d4e6f8a1b08', '7d6c1f52-0a0e-4b5e-9f0a-1c3b5a7d9e02', 'STYLE', 25)
ON CONFLICT (profile_dimension_weight_id) DO NOTHING;
