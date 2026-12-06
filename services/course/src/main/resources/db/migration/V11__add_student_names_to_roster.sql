-- G01-US-07: agrega nombre y apellido al padron oficial de cada cohorte.
--
-- Hasta ahora el padron solo guardaba legajo y email institucional, asi que el
-- front no podia mostrar a quien pertencia cada legajo. Ambos campos llegan por
-- la plantilla CSV que carga el profesor.

ALTER TABLE student_roster ADD COLUMN first_name VARCHAR(80);
ALTER TABLE student_roster ADD COLUMN last_name VARCHAR(80);
