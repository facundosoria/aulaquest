-- V20261017212323: los dos cierres del motor que no son una entrega (HU102).
--
-- El motor (G09) avisa con CHALLENGE_ABORTED (closure_reason EXPIRED) y desde el acuerdo del
-- 16/10 agrega un campo cause para distinguir los casos:
--   - TIME_LIMIT_CLOSE: el intento tenia on_time_limit CLOSE y vencio sin entrega. Se cierra el
--     borrador y el alumno ve que lo cerro el motor.
--   - LATE_DELIVERY_REJECTED: el alumno entrego tarde (MARK_LATE) y el motor lo rechazo por
--     late_policy REJECT. La entrega sale de la cola docente y el alumno ve el rechazo.
--   - CORRECTION_DEADLINE (o sin cause): la correccion vencio (HU82), como hasta ahora.
--
-- Una marca de tiempo por caso, como engine_expired_at (V20261010133537). CI-76: timestamptz.
-- Opcionales: un intento o una entrega de antes de este cambio quedan en NULL.

ALTER TABLE teoricos.draft_attempt ADD COLUMN IF NOT EXISTS engine_closed_at TIMESTAMPTZ;

ALTER TABLE teoricos.evaluation ADD COLUMN IF NOT EXISTS engine_rejected_at TIMESTAMPTZ;
