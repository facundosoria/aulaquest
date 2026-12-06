-- V20261002153000: HU20 - Baja logica verificada en todas las entidades (CA1, D10).
--
-- Agrega el campo de baja logica (deleted_at TIMESTAMPTZ NULL) a todas las tablas
-- del dominio que no lo tienen. items ya lo tiene desde V4.
-- item_audit queda exceptuada por ser tabla inmutable append-only (HU34).
--
-- Ninguna entidad de la plataforma se borra fisicamente: cuando un registro se da de
-- baja, se marca la fecha en deleted_at (permanece null mientras este activo).

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.content_items
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.draft_attempt
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.evaluation
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.evaluation_item
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.item_versions
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.outbox_event
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.processed_event
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.challenge_owner
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

ALTER TABLE teoricos.calculated_item_draw
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
