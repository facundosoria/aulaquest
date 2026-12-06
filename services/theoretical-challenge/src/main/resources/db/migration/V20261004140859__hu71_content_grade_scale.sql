-- V20261004140859: Escala de nota del contenido (HU71, D15).
--
-- El profesor elige si el cuestionario se puntua de 0 a 10 o de 0 a 100. La
-- escala es solo de presentacion: los puntajes se siguen guardando, validando y
-- corrigiendo sobre 100,00 (ck_contents_total_points no cambia) y la nota que
-- recibe el motor en CHALLENGE_CORRECTED sigue yendo de 0 a 100. El front
-- multiplica por 10 lo que carga el profesor y divide por 10 lo que muestra.
--
-- NOT NULL con DEFAULT 100: los contenidos compuestos antes de esta migracion se
-- leen con escala 100 (CA3), y una composicion que no envia escala queda en 100.
-- El CHECK deja afuera cualquier otro valor aunque la aplicacion lo deje pasar.

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS grade_scale INT NOT NULL DEFAULT 100;

ALTER TABLE teoricos.contents
    ADD CONSTRAINT ck_contents_grade_scale CHECK (grade_scale IN (10, 100));
