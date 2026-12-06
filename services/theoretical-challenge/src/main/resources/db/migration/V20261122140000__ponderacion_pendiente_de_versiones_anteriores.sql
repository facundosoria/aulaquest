-- V20261122140000: ponderacion pendiente de una version anterior del cuestionario (QA H-01).
--
-- Un cambio de puntajes en la version vigente llega a las versiones anteriores que conservan entregas
-- con las mismas preguntas. Una version con un intento abierto no se puede tocar en ese momento (el
-- alumno ya vio sus puntajes, V6): queda marcada aca y el barrido le aplica la ponderacion vigente
-- cuando se cierra su ultimo intento abierto. Sin marca (NULL) no hay nada pendiente.
ALTER TABLE teoricos.contents
    ADD COLUMN points_sync_requested_by VARCHAR(64),
    ADD COLUMN points_sync_requested_at TIMESTAMPTZ;

CREATE INDEX ix_contents_points_sync_pending
    ON teoricos.contents (organization_id, points_sync_requested_at)
    WHERE points_sync_requested_at IS NOT NULL AND deleted_at IS NULL;
