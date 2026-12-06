-- V65 attempt llm_allowed snapshot: the effective, versioned challenge setting captured when the
-- attempt opens. The tutor and the AI-use score are gated by this immutable column.
--
-- Existing attempts predate the setting, so they keep the behavior they had: allowed. New rows
-- fail closed when the caller omits the setting; the application writes explicit true/false and
-- the database default is false for any other writer. The application never updates this column.

ALTER TABLE attempts ADD COLUMN llm_allowed boolean NOT NULL DEFAULT true;
ALTER TABLE attempts ALTER COLUMN llm_allowed SET DEFAULT false;
