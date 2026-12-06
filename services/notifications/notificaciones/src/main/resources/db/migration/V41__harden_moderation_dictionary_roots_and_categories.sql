-- Migration: V41__harden_moderation_dictionary_roots_and_categories.sql
-- Description: Harden dictionary with root regexes, restore unequivocal insults and death wishes to EXPLICIT,
--              and organize identity, ableist, anatomical, and veiled threats into SUSPECT.

-- ============================================================================
-- 1. RESTORE UNEQUIVOCAL INSULTS AND SLURS TO EXPLICIT
--    These terms have no legitimate academic or benign colloquial use.
--    Must be blocked locally (Capa 1) with 0ms LLM overhead.
-- ============================================================================
UPDATE chat_moderation_dictionary
SET category = 'EXPLICIT', updated_at = CURRENT_TIMESTAMP
WHERE term IN (
    'putito',
    'putita',
    'putitos',
    'putitas',
    'maricon',
    'maricona',
    'maricones',
    'marica',
    'maricas',
    'trolo',
    'trola',
    'trolos',
    'trolas',
    'trolazo',
    'trolazos',
    'trolaza',
    'trolazas',
    'forro',
    'forra',
    'forros',
    'forras',
    'forrito',
    'forrita',
    'forritos',
    'forritas',
    'sorete',
    'soretes',
    'tarado',
    'tarada',
    'tarados',
    'taradas',
    'taradito',
    'taradita',
    'taraditos',
    'taraditas',
    'choto',
    'chota',
    'chotito',
    'chotita',
    'chotitos',
    'chotitas',
    'pajero',
    'pajera',
    'pajeros',
    'pajeras',
    'pajerito',
    'pajerita',
    'cagon',
    'cagona',
    'cagones',
    'zorra',
    'zorras',
    'zorrita',
    'zorritas',
    'zorron',
    'zorrona',
    'cagate',
    'cagáte',
    'pudrite',
    'pudríte',
    'villero',
    'villera',
    'villeros',
    'villeras',
    'conchudo',
    'conchuda',
    'conchudos',
    'conchudas',
    'cara de verga',
    'come verga',
    'comeverga',
    'kuka',
    'cuca',
    'estupidito',
    'estupidita',
    'trolita reventada'
);

-- ============================================================================
-- 2. ADD UNEQUIVOCAL INSULTS AND DEATH WISHES AS EXPLICIT
--    Direct slurs, death wishes, and severe directed insults blocked immediately.
-- ============================================================================
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'morite', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'morite ya', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'ojala te mueras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'ojalá te mueras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'matate', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'matate ya', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'andate a morir', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'andá a morir', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mueranse', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'muéranse', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'que te mueras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'que se mueran', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorra', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorrita', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorritas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorron', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'zorrona', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cagate', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cagáte', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pudrite', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pudríte', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'villero', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'villera', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'villeros', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'villeras', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'kuka', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cuca', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cara de verga', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'come verga', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'comeverga', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'trolita reventada', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupidito', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'estupidita', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchudo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchuda', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchudos', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchudas', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- ============================================================================
-- 3. ADD / UPDATE SUSPECT CATEGORIES (Require LLM Contextual Evaluation)
--    Identity, ableist, anatomical, and veiled threats.
-- ============================================================================

-- 3.1. Identity, gender, and collective terms (can be legitimate descriptors or slurs)
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'travesti', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'travestis', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'trans', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'gay', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'gays', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'homosexual', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'homosexuales', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'lesbiana', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'lesbianas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'torta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'tortas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'gorda torta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'negro', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'negra', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'negros', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'negras', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'judio', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'judia', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'judios', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'judias', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bolita', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paragua', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'boliviano', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'boliviana', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bolivianos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bolivianas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paraguayo', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paraguaya', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paraguayos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'paraguayas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nazi', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nazis', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nashi', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'nashis', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pedazo de nazi', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pedazo de nashi', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- 3.2. Ableist / Mental health terms (academic delay vs insult)
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'retrasado', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'retrasada', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'retrasados', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'retrasadas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mogolico', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mogolica', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mogolicos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mogolicas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'autista', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'autistas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'down', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'sos re down', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 're down', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'bipolar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'enfermo mental', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'enferma mental', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- 3.3. Anatomical and sexual terms (anatomical discussion vs harassment)
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'pija', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pijas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'verga', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vergas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pene', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'penes', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vagina', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vaginas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'ano', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'anos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'teta', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'tetas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'senos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'culo', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'culos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pete', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'petes', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'coño', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'coños', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pito', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pitos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'concha', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchita', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'conchitas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- 3.4. Veiled threats and intimidation phrases
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), 'te voy a buscar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te voy a encontrar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te espero afuera', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'vas a ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'ya vas a ver', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te vas a arrepentir', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cuidate', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cuidate a la salida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cuidate cuando salgas', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'cuidate la espalda', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'a la salida', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no te hagas el vivo', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no te hagas la viva', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no se hagan los vivos', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'se donde vivis', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'sé dónde vivís', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te tengo vigilado', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te tenemos vigilado', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no sabes con quien te metiste', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'no sabés con quién te metiste', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'atente a las consecuencias', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'atenete a las consecuencias', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te voy a romper', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'te voy a hacer mierda', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- ============================================================================
-- 4. ROOT REGEXES WITH WORD BOUNDARIES AND SUFFIXES
--    Enables complete inflection coverage without individual enumerations.
--    Longer suffixes precede shorter prefixes in alternations.
-- ============================================================================

-- 4.1. EXPLICIT root regexes (unequivocal insults & death wishes)
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), '\bput(az[oa]s?|ead[oa]s?|e[ao]r?|it[oa]s?|os?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bmaric([oó]n(a|as|es)?|onit[oa]s?|as?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\btrol(az[oa]s?|it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bforr(ead[oa]s?|e[ao]r?|it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\btarad(it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bchot(az[oa]s?|it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bpajer(it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bzorr(it[oa]s?|[oa]s?|on(a|as)?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bconchud([oa]s?|it[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bestupid(it[oa]s?|[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bviller([oa]s?|it[oa]s?)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(kuka|cuca)s?\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(cara|come)\s+(de\s+)?verga\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bcomevergas?\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\btrolita\s+reventada\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(cag[aá]te|pudr[ií]te)\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(morite|matate|mu[eé]ranse)(\s+ya)?\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bojal[aá]\s+(te\s+)?mueras\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(andate|andá)\s+a\s+morir\b', 'EXPLICIT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;

-- 4.2. SUSPECT root regexes (colloquial, dual-meaning, ableist, veiled threats)
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    (gen_random_uuid(), '\bpelotud(ec[eé]s|ead[oa]s?|it[oa]s?|e[ao]r?|[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bbolud(ec[eé]s|ead[oa]s?|it[oa]s?|e[ao]r?|[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bconch(it[oa]s?|[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bmierda?s?\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bmog[oó]lic([oa]s?|it[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bretrasad([oa]s?|it[oa]s?)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(sos\s+re\s+)?down\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(gorda\s+)?tortas?\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(pedazo\s+de\s+)?na[sz]his?\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(cuidate\s+)?a\s+la\s+salida\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(no\s+te\s+hagas\s+el\s+vivo|no\s+se\s+hagan\s+los\s+vivos)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bte\s+voy\s+a\s+(buscar|encontrar|romper|hacer\s+mierda)\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bte\s+espero\s+afuera\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\b(ya\s+)?vas\s+a\s+ver\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bte\s+vas\s+a\s+arrepentir\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), '\bs[eé]\s+d[oó]nde\s+viv[ií]s\b', 'SUSPECT', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO UPDATE SET category = EXCLUDED.category, is_regex = EXCLUDED.is_regex, updated_at = CURRENT_TIMESTAMP;
