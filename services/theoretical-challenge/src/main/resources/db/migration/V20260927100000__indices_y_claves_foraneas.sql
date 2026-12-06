-- Indices y restricciones que faltaban desde V10 y V13.
--
-- Los indices son los de las columnas por las que se busca o se une: el borrador
-- y la evaluacion por contenido, y el detalle de la correccion por pregunta del
-- contenido. PostgreSQL no indexa una clave foranea solo.
CREATE INDEX IF NOT EXISTS ix_draft_attempt_content_id ON teoricos.draft_attempt (content_id);
CREATE INDEX IF NOT EXISTS ix_evaluation_content_id ON teoricos.evaluation (content_id);
CREATE INDEX IF NOT EXISTS ix_evaluation_item_content_item_id ON teoricos.evaluation_item (content_item_id);

-- NOT VALID: la regla vale para toda fila nueva o modificada desde ahora, pero no
-- revisa las que ya existen. Un borrador huerfano de antes no frena el arranque;
-- se puede validar despues con ALTER TABLE ... VALIDATE CONSTRAINT.
ALTER TABLE teoricos.draft_attempt
    ADD CONSTRAINT fk_draft_attempt_content FOREIGN KEY (content_id) REFERENCES teoricos.contents (id) NOT VALID;

-- El alumno es con lo que se autoriza cada lectura y cada guardado del borrador.
ALTER TABLE teoricos.draft_attempt
    ADD CONSTRAINT ck_draft_attempt_student_id CHECK (student_id IS NOT NULL) NOT VALID;

ALTER TABLE teoricos.item_audit
    ADD CONSTRAINT fk_item_audit_item FOREIGN KEY (item_id) REFERENCES teoricos.items (id) NOT VALID;
