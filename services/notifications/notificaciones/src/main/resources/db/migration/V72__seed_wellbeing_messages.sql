-- Migration: V51__seed_wellbeing_messages.sql
-- Description: Profile messages for the wellbeing score, the promotion threshold, and a place to
-- keep the visible course name when a courses event carries one.
--
-- promotion_percentile_min = 80 means the student beats 80% of the course ("cerca de los primeros
-- puestos" in the design). It lives in wellbeing_config so it can change without a release.
-- The name columns stay empty until Cursos sends display_name (or course_name, subject_name, name,
-- materia). Texts that still have no name say "tu curso".

ALTER TABLE course_projection ADD COLUMN display_name VARCHAR(200);
ALTER TABLE course_projection ADD COLUMN display_name_at TIMESTAMP WITH TIME ZONE;

UPDATE wellbeing_config
SET promotion_percentile_min = 80,
    updated_by = 'system',
    updated_at = TIMESTAMPTZ '2026-10-19T00:00:00Z'
WHERE id = 1
  AND promotion_percentile_min IS NULL;

INSERT INTO wellbeing_message_templates (template_key, variant, body, requires, active) VALUES
    ('TRISTE.AVANCE', 1,
     'En {curso} te faltan desafíos obligatorios. Entrá a desafíos y completá el que sigue.', '[]', TRUE),
    ('TRISTE.AVANCE', 2,
     'Tu avance en {curso} está bajo. Retomá los obligatorios que ya tenés desbloqueados.', '[]', TRUE),
    ('NEUTRO.AVANCE', 1,
     'En {curso} el avance es lo que más te frena. Seguí con los desafíos obligatorios.', '[]', TRUE),
    ('NEUTRO.AVANCE', 2,
     'Todavía te quedan obligatorios en {curso}. Entrá a desafíos y cerrá el próximo.', '[]', TRUE),
    ('FELIZ.AVANCE', 1,
     'Vas bien en {curso}, y el avance es tu punto más flojo. Sumá un obligatorio más.', '[]', TRUE),
    ('FELIZ.AVANCE', 2,
     'En {curso} estás feliz. Un obligatorio más te deja aún mejor: entrá a desafíos.', '[]', TRUE),

    ('TRISTE.XP', 1,
     'En {curso} tu experiencia de estas semanas está por debajo del curso. Hacé un desafío para sumar XP.',
     '[]', TRUE),
    ('TRISTE.XP', 2,
     'Tu XP reciente en {curso} es la más baja. Entrá a desafíos y ganá experiencia esta semana.', '[]', TRUE),
    ('NEUTRO.XP', 1,
     'En {curso} la experiencia reciente es lo que más te frena. Sumá XP con un desafío esta semana.',
     '[]', TRUE),
    ('NEUTRO.XP', 2,
     'Tu XP en {curso} quedó atrás de la del curso. Entrá a desafíos y recuperá ritmo.', '[]', TRUE),
    ('FELIZ.XP', 1,
     'En {curso} estás feliz, y la XP reciente es tu punto más flojo. Un desafío esta semana la levanta.',
     '[]', TRUE),
    ('FELIZ.XP', 2,
     'Vas muy bien en {curso}. Si querés sostenerlo, sumá un poco más de XP en desafíos.', '[]', TRUE),

    ('TRISTE.VIDAS', 1,
     'En {curso} no te quedan vidas. Entrá a desafíos y recuperá una antes de seguir.', '["sin_vidas"]', TRUE),
    ('TRISTE.VIDAS', 2,
     'En {curso} te quedan pocas vidas. Entrá a desafíos con cuidado y recuperá el ritmo.', '[]', TRUE),
    ('TRISTE.VIDAS', 3,
     'Las vidas son tu punto flojo en {curso}. Resolvé un desafío para no perder más.', '[]', TRUE),
    ('NEUTRO.VIDAS', 1,
     'En {curso} no te quedan vidas. Recuperá una en desafíos antes de seguir.', '["sin_vidas"]', TRUE),
    ('NEUTRO.VIDAS', 2,
     'En {curso} las vidas son lo que más te baja. Cuidalas y seguí con un desafío.', '[]', TRUE),
    ('NEUTRO.VIDAS', 3,
     'Te quedan pocas vidas en {curso}. Entrá a desafíos y resolvé uno con calma.', '[]', TRUE),
    ('FELIZ.VIDAS', 1,
     'En {curso} no te quedan vidas. Recuperá una en desafíos para no perder el ritmo.', '["sin_vidas"]', TRUE),
    ('FELIZ.VIDAS', 2,
     'Estás feliz en {curso}, y las vidas son tu punto más flojo. Cuidalas en el próximo desafío.',
     '[]', TRUE),
    ('FELIZ.VIDAS', 3,
     'En {curso} vas bien. Si perdiste vidas, un desafío bien resuelto te las sostiene.', '[]', TRUE),

    ('TRISTE.CONSTANCIA', 1,
     'En {curso} venís con poca constancia. Esta semana intentá o entregá un desafío, aunque no salga.',
     '[]', TRUE),
    ('TRISTE.CONSTANCIA', 2,
     'Hace varias semanas que no hay actividad en {curso}. Entrá a desafíos y retomá.', '[]', TRUE),
    ('NEUTRO.CONSTANCIA', 1,
     'En {curso} la constancia es lo más flojo. Esta semana alcanza con intentar un desafío.', '[]', TRUE),
    ('NEUTRO.CONSTANCIA', 2,
     'Tu actividad semanal en {curso} se cortó. Entrá a desafíos y marcá la semana.', '[]', TRUE),
    ('FELIZ.CONSTANCIA', 1,
     'Estás feliz en {curso}, y la constancia es tu punto más flojo. No dejes pasar esta semana.',
     '[]', TRUE),
    ('FELIZ.CONSTANCIA', 2,
     'En {curso} el ritmo semanal aflojó. Un intento en desafíos alcanza para sostenerlo.', '[]', TRUE),

    ('TRISTE.IA', 1,
     'En {curso} el uso del tutor es lo más flojo. Hacé una pregunta clara e intentá antes de pedir la solución.',
     '[]', TRUE),
    ('TRISTE.IA', 2,
     'El tutor de {curso} te sirve más si contás qué probaste. Entrá al tutor y replanteá la pregunta.',
     '[]', TRUE),
    ('NEUTRO.IA', 1,
     'En {curso} el tutor es tu punto más flojo. Intentá solo un rato y después preguntale con lo que ya hiciste.',
     '[]', TRUE),
    ('NEUTRO.IA', 2,
     'Podés aprovechar mejor el tutor en {curso}. Entrá y contale qué intentaste.', '[]', TRUE),
    ('FELIZ.IA', 1,
     'Estás feliz en {curso}, y el uso del tutor es lo más flojo. Una pregunta clara lo levanta.', '[]', TRUE),
    ('FELIZ.IA', 2,
     'En {curso} vas bien. Si usás el tutor, contale tu intento antes de pedir la respuesta.', '[]', TRUE),

    ('TRISTE.GENERAL', 1,
     'En {curso} el estado está bajo y las métricas están parejas. Entrá a tu perfil y elegí un desafío para retomar.',
     '[]', TRUE),
    ('TRISTE.GENERAL', 2,
     'Necesitás un empujón en {curso}. Mirá tu perfil y hacé una acción concreta esta semana.', '[]', TRUE),
    ('NEUTRO.GENERAL', 1,
     'En {curso} venís parejo. Seguí con el ritmo y revisá tu perfil si querés mejorar un punto.', '[]', TRUE),
    ('NEUTRO.GENERAL', 2,
     'Tu estado en {curso} es neutro y no hay una métrica que se caiga sola. Mantené la actividad de la semana.',
     '[]', TRUE),
    ('FELIZ.GENERAL', 1,
     'En {curso} estás entre los primeros y no perdiste vidas. Seguí así: estás cerca de la promoción.',
     '["promocion_aplica"]', TRUE),
    ('FELIZ.GENERAL', 2,
     'En {curso} estás feliz y parejo. Seguí con ese ritmo.', '[]', TRUE),
    ('FELIZ.GENERAL', 3,
     'Muy bien en {curso}. Tus métricas están cerca. No aflojes esta semana.', '[]', TRUE);
