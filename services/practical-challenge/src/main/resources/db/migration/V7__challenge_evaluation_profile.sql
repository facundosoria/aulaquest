-- V6 challenge evaluation profile: a practical challenge can name the evaluation profile (the
-- rubric: dimension weights and correctness threshold) its attempts are scored with. The
-- column is the name of an evaluation_profiles row (the newest active version of that name is
-- used), and it is nullable: a challenge without one is scored with the default profile
-- ("introductory"), which is an explicit, documented fallback.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE practical_challenges ADD COLUMN evaluation_profile_name varchar(255);
