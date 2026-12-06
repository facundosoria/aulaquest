-- D22: la entrega queda atada a su alumno. Reemplaza la correccion a ciegas estructural de CI-75: el profesor
-- tiene que poder abrir el intento de un alumno y ver sus respuestas.
--
-- Es nullable a proposito: el despacho del motor sin borrador (HU16-CA5, NO_ANSWERS) no trae al alumno. Toda
-- entrega con borrador copia el student_id del borrador al cerrar.
ALTER TABLE teoricos.evaluation ADD COLUMN student_id VARCHAR(255);

-- Las entregas anteriores toman el alumno de su borrador, unido por delivery_id. No se filtra deleted_at: una
-- entrega dada de baja tambien pertenece a su alumno, y HU19 tiene que poder anonimizarla igual.
UPDATE teoricos.evaluation e
SET student_id = d.student_id
FROM teoricos.draft_attempt d
WHERE d.delivery_id = e.delivery_id
  AND e.student_id IS NULL;

-- El listado docente de intentos de un contenido y el reemplazo de HU19 por alumno.
CREATE INDEX IF NOT EXISTS idx_evaluation_content_closed
    ON teoricos.evaluation (content_id, closed_at DESC, id DESC)
    WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_evaluation_student
    ON teoricos.evaluation (student_id);
