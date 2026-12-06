-- Migration: V40__update_moderation_dictionary.sql
-- Description: Move technical frustration exclamations from EXPLICIT to SUSPECT and add self-harm terms to SUSPECT (G02-3).

-- 1. Move technical frustration exclamations and dual-meaning insults to SUSPECT
-- Avoids immediate local block for phrases like "esta mierda no compila" or "la puta madre, no me sale".
UPDATE chat_moderation_dictionary
SET category = 'SUSPECT', updated_at = CURRENT_TIMESTAMP
WHERE term IN (
    'mierda',
    'mierdas',
    'lpm',
    'hdp',
    'puto',
    'puta',
    'putos',
    'putas',
    'putito',
    'putita',
    'putitos',
    'putitas',
    'concha',
    'conchudo',
    'conchuda',
    'conchudos',
    'conchudas'
);

-- 2. Add compound frustration phrases to SUSPECT
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'la puta madre', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'la concha de la lora', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'la concha de tu madre', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'la concha de su madre', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hijo de puta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hija de puta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hijos de puta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hijas de puta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = 'SUSPECT', updated_at = CURRENT_TIMESTAMP;

-- 3. Add self-harm and crisis terms to SUSPECT
-- Escalates to LLM with HIGH severity and SELF_HARM category to trigger teacher alert.
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'me quiero morir', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no quiero vivir', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'me quiero matar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'matarme', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidarme', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidarse', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidio', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cortarme', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no doy mas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no doy más', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'quitarme la vida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'acabar con mi vida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no aguanto mas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no aguanto más', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hacerme daño', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'lastimarme', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicid', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = 'SUSPECT', updated_at = CURRENT_TIMESTAMP;
