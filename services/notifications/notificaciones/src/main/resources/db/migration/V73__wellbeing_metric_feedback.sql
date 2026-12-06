-- Migration: V52__wellbeing_metric_feedback.sql
-- Description: Static praise and suggestion copy for each wellbeing metric.
--
-- A metric at or above app.bienestar.metric-good-min (default 70) uses BIEN.<COMPONENTE>.
-- A metric below that cut uses MAL.<COMPONENTE>. Lives and constancy stay one row: the combined
-- note chooses the list, and a low note uses MAL.VIDAS or MAL.CONSTANCIA for the weaker half.
-- MAL.AVANCE variant 1 applies only when optional challenges are available.

ALTER TABLE wellbeing_message_templates ADD COLUMN action_type VARCHAR(40);
ALTER TABLE wellbeing_message_templates ADD COLUMN action_label VARCHAR(80);

INSERT INTO wellbeing_message_templates
    (template_key, variant, body, requires, active, action_type, action_label)
VALUES
    ('BIEN.AVANCE', 1,
     '¡Excelente ritmo de avance! Estás completando los desafíos obligatorios al día y respetando la ruta de aprendizaje.',
     '[]', TRUE, NULL, NULL),
    ('MAL.AVANCE', 1,
     'Tenés desafíos obligatorios pendientes y opcionales acumulados. Te sugerimos pausar los opcionales y concentrarte en completar los obligatorios de la sección actual.',
     '["hay_opcionales"]', TRUE, 'ir_a_desafios', 'Ver Desafíos Disponibles'),
    ('MAL.AVANCE', 2,
     'Tenés desafíos obligatorios pendientes. Te sugerimos concentrarte en completar los obligatorios de la sección actual.',
     '[]', TRUE, 'ir_a_desafios', 'Ver Desafíos Disponibles'),

    ('BIEN.XP', 1,
     '¡Muy bien en XP! Tu rendimiento te posiciona competitivamente frente a tus compañeros de comisión.',
     '[]', TRUE, NULL, NULL),
    ('MAL.XP', 1,
     'Tu experiencia reciente está por debajo del ritmo del curso. Intentá sumar más puntos resolviendo desafíos.',
     '[]', TRUE, 'ir_a_desafios', 'Ver Desafíos Disponibles'),

    ('BIEN.VIDAS_CONSTANCIA', 1,
     '¡Impecable consistencia! Demostrás mucha disciplina ingresando regularmente y conservando tus vidas a salvo.',
     '[]', TRUE, NULL, NULL),
    ('MAL.VIDAS', 1,
     'Tus vidas están al límite. Recordá usar el desafío de recuperación para volver al ruedo.',
     '[]', TRUE, 'ir_a_desafios', 'Ver Desafíos Disponibles'),
    ('MAL.CONSTANCIA', 1,
     'Registramos baja actividad en las últimas semanas. Ingresá de forma regular para mantener activa tu racha.',
     '[]', TRUE, 'ir_a_desafios', 'Ver Desafíos Disponibles'),

    ('BIEN.IA', 1,
     '¡Excelente manejo del tutor de IA! Hacés preguntas claras que potencian verdaderamente tu aprendizaje autónomo.',
     '[]', TRUE, NULL, NULL),
    ('MAL.IA', 1,
     'Tus últimas interacciones con el tutor de IA no fueron del todo óptimas. Recordá contar qué intentaste antes de pedir ayuda.',
     '[]', TRUE, 'ir_al_tutor', 'Abrir Tutor de IA');
