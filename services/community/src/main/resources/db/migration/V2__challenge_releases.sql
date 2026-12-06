-- V2: challenge_releases (D18, HU-C7.3-T1). V1 is frozen because it is already deployed.
-- A row means the challenge is released in the cohort: the opening window (tpi-roadmap) has closed and
-- tpi-engine-challenge reports no open attempts. A release is final: once the row exists, neither
-- tpi-roadmap nor tpi-engine-challenge is queried again for that pair. Rows are only ever inserted
-- (INSERT ... ON CONFLICT DO NOTHING), never updated or deleted.

CREATE TABLE challenge_releases (
    -- Intentionally NO foreign key to cohort_communities, as in challenge_closures: the cohort
    -- community is created lazily on first access, so a release can be decided before the row exists.
    cohort_id UUID NOT NULL,                 -- course_cohort_id de tpi-course
    challenge_id UUID NOT NULL,              -- UUID del desafío en tpi-engine-challenge
    released_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (cohort_id, challenge_id)
);
