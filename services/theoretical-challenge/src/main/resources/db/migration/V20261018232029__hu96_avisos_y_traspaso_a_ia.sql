-- V20261018232029: HU96 - plazo propio del profesor, avisos y paso a la sugerencia de la IA.
--
-- La HU82 vence la correccion manual en correction_due_at. La HU96 pone, antes, un plazo propio del
-- profesor (teacher_due_at): desde ahi las respuestas con una sugerencia usable de la HU91 quedan en
-- manos de la IA, el profesor todavia puede cambiarlas hasta finalize_at y en ese momento el sistema
-- las asienta y publica la nota. engine_due_at es el plazo real del motor (entrega + horas del motor):
-- despues el motor ya cerro el intento y no se publica nada.
--
-- CI-76: timestamptz. Sin backfill, como la HU82: una evaluacion sin estos plazos sigue solo la HU82.

-- 1. Los plazos de cada evaluacion, calculados al cerrar junto con correction_due_at.
ALTER TABLE teoricos.evaluation
    ADD COLUMN IF NOT EXISTS teacher_due_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS pre_notice_at  TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS finalize_at    TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS engine_due_at  TIMESTAMPTZ;

-- 2. Las marcas de cada respuesta. El traspaso (handed_to_ai_at) es del dominio y se marca siempre;
--    las de aviso se ponen solo cuando se escribe el aviso en el outbox, y guardan su event_id para
--    saber que aviso cubrio cada respuesta.
ALTER TABLE teoricos.manual_correction
    ADD COLUMN IF NOT EXISTS pre_notice_sent_at      TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS pre_notice_event_id     UUID,
    ADD COLUMN IF NOT EXISTS handed_to_ai_at         TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS handoff_notice_sent_at  TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS handoff_notice_event_id UUID;

-- Un event_id solo junto a su marca: sin marca no se escribio ningun aviso.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_pre_notice_event
    CHECK (pre_notice_event_id IS NULL OR pre_notice_sent_at IS NOT NULL);
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_handoff_notice_event
    CHECK (handoff_notice_event_id IS NULL OR handoff_notice_sent_at IS NOT NULL);

-- El barrido busca, de lo que espera nota, lo que cruzo cada umbral. Los indices parciales guardan
-- solo lo pendiente, que es poco frente a todas las evaluaciones.
CREATE INDEX IF NOT EXISTS idx_evaluation_pre_notice
    ON teoricos.evaluation (pre_notice_at)
    WHERE status = 'PENDING' AND deleted_at IS NULL AND pre_notice_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_evaluation_teacher_due
    ON teoricos.evaluation (teacher_due_at)
    WHERE status = 'PENDING' AND deleted_at IS NULL AND teacher_due_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_evaluation_finalize
    ON teoricos.evaluation (finalize_at)
    WHERE status = 'PENDING' AND deleted_at IS NULL AND finalize_at IS NOT NULL;
