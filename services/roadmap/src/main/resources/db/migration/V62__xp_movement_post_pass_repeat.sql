-- Issue #270 (punto 4): el cierre sobre un nodo ya aprobado se registra con
-- XP 0. Esta marca lo distingue de un intento desaprobado con XP 0, para que
-- su nota no cuente en el ranking por notas (T-45.11).
-- SQL común a PostgreSQL y H2.

ALTER TABLE xp_movement ADD COLUMN post_pass_repeat BOOLEAN DEFAULT FALSE NOT NULL;
