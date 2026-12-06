-- Codigos de invitacion de cohortes archivadas.
--
-- Una cohorte archivada ya no puede usar su codigo, pero hasta ahora lo conservaba y,
-- como sigue con is_active = TRUE, el indice unico uq_course_cohort_invitation_code_active
-- impedia que otra cohorte lo reutilizara (por ejemplo un codigo elegido a mano como
-- PIV-2026). Desde ahora archivar libera el codigo; esto limpia las ya archivadas.
UPDATE course_cohort SET invitation_code = NULL WHERE status = 'ARCHIVED' AND invitation_code IS NOT NULL;
