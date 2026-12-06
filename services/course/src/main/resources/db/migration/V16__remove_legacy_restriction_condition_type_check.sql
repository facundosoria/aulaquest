-- V12 created this unnamed inline CHECK constraint. V15 added the
-- SECTION_COMPLETED type constraint, but the original constraint remained
-- active and still limited condition_type to DATE/GROUP.
ALTER TABLE content_restriction_condition
    DROP CONSTRAINT IF EXISTS content_restriction_condition_condition_type_check;
