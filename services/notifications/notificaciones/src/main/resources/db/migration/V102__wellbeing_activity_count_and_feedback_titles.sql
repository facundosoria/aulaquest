-- Migration: V102__wellbeing_activity_count_and_feedback_titles.sql
-- Description: Counts the challenge events of each active week and adds the short title shown above
-- the feedback copy in the wellbeing screen.

ALTER TABLE wellbeing_weekly_activity ADD COLUMN activity_count INTEGER NOT NULL DEFAULT 0;

UPDATE wellbeing_weekly_activity
SET activity_count = 1
WHERE active = TRUE
  AND activity_count = 0;

ALTER TABLE wellbeing_message_templates ADD COLUMN title VARCHAR(120);

UPDATE wellbeing_message_templates SET title = 'Tu avance está en buen ritmo'
WHERE template_key = 'BIEN.AVANCE';
UPDATE wellbeing_message_templates SET title = 'Podés ordenar mejor tu avance'
WHERE template_key = 'MAL.AVANCE';
UPDATE wellbeing_message_templates SET title = 'Tu experiencia te posiciona bien'
WHERE template_key = 'BIEN.XP';
UPDATE wellbeing_message_templates SET title = 'Podés sumar más experiencia'
WHERE template_key = 'MAL.XP';
UPDATE wellbeing_message_templates SET title = 'Tu constancia está marcando la diferencia'
WHERE template_key = 'BIEN.VIDAS_CONSTANCIA';
UPDATE wellbeing_message_templates SET title = 'Cuidá tus vidas para seguir'
WHERE template_key = 'MAL.VIDAS';
UPDATE wellbeing_message_templates SET title = 'Tu constancia puede mejorar'
WHERE template_key = 'MAL.CONSTANCIA';
UPDATE wellbeing_message_templates SET title = 'Estás aprovechando bien el Tutor IA'
WHERE template_key = 'BIEN.IA';
UPDATE wellbeing_message_templates SET title = 'Podés sacarle más provecho al Tutor IA'
WHERE template_key = 'MAL.IA';
