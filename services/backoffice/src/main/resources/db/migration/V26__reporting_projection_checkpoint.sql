-- =========================================================================
-- V26: Reporting projection checkpoint (Task #305)
-- Remembers up to which ingested event the read model projector advanced,
-- so each event of reporting.ingested_event is projected exactly once.
-- =========================================================================

CREATE SCHEMA IF NOT EXISTS reporting;

-- One row per projector. The position is the (received_at, id) of the last
-- projected event; it is updated in the same transaction as the read model.
CREATE TABLE IF NOT EXISTS reporting.projection_checkpoint (
    projector          VARCHAR(64)  NOT NULL,
    last_received_at   TIMESTAMPTZ  NOT NULL,
    last_event_row_id  UUID         NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT pk_projection_checkpoint PRIMARY KEY (projector),
    CONSTRAINT ck_projection_checkpoint_projector_not_blank CHECK (btrim(projector) <> '')
);

-- Seed both projections at the beginning, so their rows always exist and can
-- be locked (SELECT ... FOR UPDATE) by concurrent instances:
--   cohort-read-model: T03 challenge outcomes.
--   cohort-roster:     T02 enrollments. It has its own position because it only
--                      runs with reporting.projection.t02-roster-enabled; when it
--                      is turned on it starts here and projects every enrollment
--                      already ingested, instead of skipping those received
--                      while it was off.
INSERT INTO reporting.projection_checkpoint (projector, last_received_at, last_event_row_id)
VALUES ('cohort-read-model', TIMESTAMPTZ '1970-01-01 00:00:00+00', '00000000-0000-0000-0000-000000000000'),
       ('cohort-roster',     TIMESTAMPTZ '1970-01-01 00:00:00+00', '00000000-0000-0000-0000-000000000000')
ON CONFLICT (projector) DO NOTHING;
