-- R__seed_dev_data.sql
-- Datos de ejemplo SOLO para desarrollo/QA: una cohorte activa con secciones y
-- un profesor asignado, con UUIDs fijos para que todos los entornos de
-- desarrollo compartan los mismos identificadores. Es idempotente
-- (ON CONFLICT DO NOTHING), asi que puede re-aplicarse sin duplicar.
--
-- IMPORTANTE: esta migracion vive en la location Flyway "db/dev-seed", que NO
-- forma parte de "db/migration". Solo se aplica cuando el compose de desarrollo
-- (.compose/docker-compose-dev.yml) la agrega a FLYWAY_LOCATIONS. Produccion
-- ejecuta unicamente db/migration, por lo que nunca recibe estos datos.

-- La organizacion duena de los datos de ejemplo llega por el placeholder Flyway
-- dev_organization_id (sin valor por defecto: si falta, la migracion falla). Se
-- define unicamente en .compose/docker-compose-dev.yml.
-- Course base de ejemplo, reutilizando la institucion seedeada en V1.
INSERT INTO course_base (id, institution_id, organization_id, name, short_description, long_description)
SELECT '725a8647-57b9-43d8-9d3c-475ef929c255', i.id, '${dev_organization_id}'::uuid, 'Programacion IV', 'Materia de ejemplo (seed)', 'Materia de ejemplo (seed)'
FROM institution i
WHERE i.name = 'Universidad Tecnológica Nacional' AND i.is_active = TRUE
LIMIT 1
ON CONFLICT (id) DO NOTHING;

-- Cohorte activa de ejemplo.
INSERT INTO course_cohort (id, course_base_id, status, start_date, end_date)
VALUES ('7926fe83-ab14-40b7-b146-63724c7f1586',
        '725a8647-57b9-43d8-9d3c-475ef929c255',
        'ACTIVE', DATE '2026-03-01', DATE '2026-07-31')
ON CONFLICT (id) DO NOTHING;

-- Profesor asignado a la cohorte (rol en ingles, esquema post V9).
INSERT INTO course_cohort_professor (id, course_cohort_id, professor_id, role)
VALUES ('dd0d307f-9b28-492b-b6b9-b504461b000f',
        '7926fe83-ab14-40b7-b146-63724c7f1586',
        '2db91e4f-a408-4b4f-85ec-a68804984cad', 'PROFESSOR')
ON CONFLICT (id) DO NOTHING;

-- Secciones de la cohorte:
--   0 Unidad 1 - visible, activa
--   1 Unidad 2 - visible, activa
--   2 Unidad 3 - oculta (visible=false), activa
--   3 Unidad 4 - dada de baja (is_active=false)
INSERT INTO course_section (id, course_cohort_id, title, order_index, is_active, settings, created_user)
VALUES
  ('fb97c7cd-5c9f-4b10-bccf-fb3bd3f4a15d', '7926fe83-ab14-40b7-b146-63724c7f1586',
   'Unidad 1 - Introduccion', 0, TRUE, '{"visible": true}'::jsonb, '2db91e4f-a408-4b4f-85ec-a68804984cad'),
  ('1904ac98-5635-4d2f-a792-04ff1fb5be3c', '7926fe83-ab14-40b7-b146-63724c7f1586',
   'Unidad 2 - Variables', 1, TRUE, '{"visible": true}'::jsonb, '2db91e4f-a408-4b4f-85ec-a68804984cad'),
  ('99235139-5d75-4f42-802d-f5a46423fc75', '7926fe83-ab14-40b7-b146-63724c7f1586',
   'Unidad 3 - Control de flujo', 2, TRUE, '{"visible": false}'::jsonb, '2db91e4f-a408-4b4f-85ec-a68804984cad'),
  ('d526f041-fe0e-4fa0-8eb0-8629554ed290', '7926fe83-ab14-40b7-b146-63724c7f1586',
   'Unidad 4', 3, FALSE, '{"visible": true}'::jsonb, '2db91e4f-a408-4b4f-85ec-a68804984cad')
ON CONFLICT (id) DO NOTHING;
