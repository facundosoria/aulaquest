-- Migration: V33__create_course_projections.sql
-- Description: Local read-only projection of courses, memberships and roles (HU3/12, T03).
--
-- The chat module resolves every authorization against this local copy instead of asking the
-- courses microservice on the hot path. It is fed exclusively by events on courses.lifecycle and
-- is never written by anything else (HU3/12, business rule).
--
-- The unit of the courses domain is the cohort (course_cohort_id), not the base course, so
-- course_id here is the cohort identifier. That is decision D4.

CREATE TABLE course_projection (
    course_id UUID PRIMARY KEY,
    status VARCHAR(20) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- The four normalized course states of the canon. Every external vocabulary the courses
    -- domain publishes is translated to these before it reaches this table (HU3/12, T05).
    CONSTRAINT ck_course_projection_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED', 'DISABLED'))
);

CREATE TABLE course_membership_projection (
    course_id UUID NOT NULL,
    user_id UUID NOT NULL,
    role VARCHAR(20) NOT NULL,
    -- A person is never deleted from the projection: leaving a course only flips this flag, so the
    -- historical teacher-student link HU3/4 needs survives a course ending.
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- One row per pair, and the primary key is the (course_id, user_id) access path. It starts with
    -- course_id, so the reads that filter by user_id alone need the index created below.
    CONSTRAINT pk_course_membership_projection PRIMARY KEY (course_id, user_id),
    -- Only the two course roles exist in the projection; platform roles are not members of a course.
    CONSTRAINT ck_course_membership_projection_role
        CHECK (role IN ('STUDENT', 'PROFESSOR'))
);

-- The composite primary key starts with course_id, so it cannot serve the two reads that filter by
-- user_id alone: findByUserIdAndActiveTrue (the eligibility check HU3/12 exists for) and
-- findByUserIdAndRole. Without this index the planner scans the table, and evictAll on every
-- membership write turns that into a hot miss.
CREATE INDEX idx_course_membership_projection_user ON course_membership_projection (user_id);

-- Idempotency of the consumer (HU3/12, T04): an event_id that was already processed is skipped, so
-- a Kafka rebalance that redelivers a batch does not change the projection. It is separate from the
-- notifications module's processed_events on purpose: that one is keyed for another consumer group,
-- and sharing it would make one pipeline swallow the other's events.
CREATE TABLE chat_course_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
