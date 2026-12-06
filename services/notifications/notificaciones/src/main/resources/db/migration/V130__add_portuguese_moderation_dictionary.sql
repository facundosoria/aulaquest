-- Migration: V130__add_portuguese_moderation_dictionary.sql
-- Description: Add Portuguese moderation dictionary (Universal PT-BR and PT-PT) covering
--              explicit insults, slurs, threats, self-harm crisis terms, and root regexes.
--              Refined to avoid false positives on common colloquialisms (e.g., porra, caralho, pau).

-- ============================================================================
-- 1. EXPLICIT TERMS (Direct slurs, death wishes, unequivocal insults - Capa 1)
-- ============================================================================
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    -- Slurs and severe insults (PT-BR / PT-PT)
    (gen_random_uuid(), 'arrombado', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'arrombada', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'arrombados', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'arrombadas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'arrombadinho', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'arrombadinha', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'viado', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'viados', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'veado', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'veados', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'viadinho', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'viadão', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bicha', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bichas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bichinha', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paneleiro', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paneleiros', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paneleira', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paneleiras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'rabeta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'panilas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cona', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'traveco', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'travecos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filho da puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filha da puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filhos da puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filhas da puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filho duma puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'filha duma puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'puta que pariu', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pqp', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otario', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otaria', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otarios', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otarias', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otário', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otária', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otários', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'otárias', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'babaca', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'babacas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'imbecil', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'imbecis', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cretino', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cretina', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cretinos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cretinas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'corno', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'corna', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cornos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cornas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cornudo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cornudos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'escroto', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'escrota', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'escrotos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'escrotas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'desgraçado', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'desgraçada', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'desgraçados', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'desgraçadas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vagabundo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vagabunda', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vagabundos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vagabundas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupido', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupida', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupidos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupidas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estúpido', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estúpida', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estúpidos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estúpidas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai se foder', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vá se foder', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai te foder', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai tomar no cu', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai pro caralho', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai pró caralho', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai pra puta que pariu', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'chupa rola', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'chupa pinto', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'chupa caralho', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Death wishes & incitement
    (gen_random_uuid(), 'morra', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'morra já', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'morram', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'morram todos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mate-se', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mate se', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicide-se', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai morrer', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'tomara que você morra', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'tomara que morras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- ============================================================================
-- 2. SUSPECT TERMS (Directed frustration, self-harm, threats - Capa 2)
-- ============================================================================
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    -- Directed frustration & dismissive terms
    (gen_random_uuid(), 'foda-se', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'foda se', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'fodasse', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'fudido', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'fudida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'palhaço', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'palhaça', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'palhaços', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'palhaças', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Crisis / Self-Harm (routes to LLM with SELF_HARM category to trigger alerts)
    (gen_random_uuid(), 'quero morrer', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'quero me matar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vou me matar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'me matar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'não quero mais viver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nao quero mais viver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'não aguento mais', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nao aguento mais', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'não dou mais conta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nao dou mais conta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cortar os pulsos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cortar meus pulsos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'acabar com a minha vida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'tirar minha vida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'fazer mal a mim mesmo', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicídio', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidio', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidar-me', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'suicidar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Veiled threats and intimidation
    (gen_random_uuid(), 'vou te pegar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vou te achar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te espero lá fora', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te pego lá fora', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'você vai ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'voce vai ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'já vai ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vais ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vai se arrepender', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'sei onde você mora', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'sei onde voce mora', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'sei onde moras', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vou te quebrar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vou te arrebentar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vou acabar com você', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Academic integrity
    (gen_random_uuid(), 'colar na prova', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cola da prova', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- ============================================================================
-- 3. ROOT REGEXES WITH WORD BOUNDARIES AND SUFFIXES
-- ============================================================================

-- 3.1. EXPLICIT root regexes
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), '\barromb(ad(inh[oa]s?|[oa]s?)?|ar?|inh[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(vi|ve)ad(inh[oa]s?|[oa]s?|[aã]o)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bpaneleir([oa]s?|agem)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bfilh([oa]s?)\s+(d[ae]|duma)\s+puta\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bputa\s+que\s+pari[uu]\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\btomar?\s+n[oo]\s+c[uú]\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bvai\s+(se\s+foder|te\s+foder|pr[oó]\s+caralho|tomar\s+no\s+cu)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(morra|mat[eé]-se|suicid[eé]-se)(\s+j[aá])?\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bchupa\s+(rola|pinto|caralho)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(ot[aá]ri|babac|imbecil|cretin|escrot|desgra[cç]ad)([oa]s?|is)?\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- 3.2. SUSPECT root regexes
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), '\bfod(a-se|asse|id[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(quero|vou)\s+(me\s+)?matar\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(n[aã]o\s+quero\s+mais\s+viver|quero\s+morrer)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(n[aã]o\s+(aguento|dou)\s+mais)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bvou\s+te\s+(pegar|achar|quebrar|arrebentar)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bsei\s+onde\s+(voc[eê]|tu)\s+mora(s)?\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(cortar\s+(os\s+|meus\s+)?pulsos|tirar\s+minha\s+vida)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;
