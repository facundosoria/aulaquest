-- HU33: las preguntas abiertas esperan una nota; un cero ya es una correccion.
-- Los estados se amplian con INSERT aditivo, sin reemplazar listas cerradas.
CREATE TABLE IF NOT EXISTS teoricos.evaluation_statuses (
    code VARCHAR(30) PRIMARY KEY
);
INSERT INTO teoricos.evaluation_statuses (code) VALUES ('FINAL'), ('SIN_CORRECCION')
    ON CONFLICT (code) DO NOTHING;
INSERT INTO teoricos.evaluation_statuses (code) VALUES ('PENDIENTE')
    ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.evaluation DROP CONSTRAINT ck_evaluation_status;
ALTER TABLE teoricos.evaluation ADD CONSTRAINT fk_evaluation_status
    FOREIGN KEY (status) REFERENCES teoricos.evaluation_statuses (code);

ALTER TABLE teoricos.evaluation_item ALTER COLUMN points_obtained DROP NOT NULL;
ALTER TABLE teoricos.evaluation_item ADD COLUMN status VARCHAR(30) NOT NULL DEFAULT 'FINAL';
ALTER TABLE teoricos.evaluation_item ADD CONSTRAINT fk_evaluation_item_status
    FOREIGN KEY (status) REFERENCES teoricos.evaluation_statuses (code);
ALTER TABLE teoricos.evaluation_item DROP CONSTRAINT ck_evaluation_item_points;
ALTER TABLE teoricos.evaluation_item ADD CONSTRAINT ck_evaluation_item_points CHECK (
    (status = 'PENDIENTE' AND points_obtained IS NULL)
    OR (status <> 'PENDIENTE' AND points_obtained IS NOT NULL
        AND points_obtained >= -points_assigned AND points_obtained <= points_assigned)
);
