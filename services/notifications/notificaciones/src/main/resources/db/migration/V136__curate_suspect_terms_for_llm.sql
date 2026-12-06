-- Add a curated selection of French, German and Italian insults as SUSPECT so the lexical
-- filter routes them to the LLM. Existing English and Portuguese SUSPECT entries are untouched.
-- Multilingual insults are routed to the LLM rather than blocked locally. Terms are stored as
-- literals: LexicalFilterServiceImpl enforces word boundaries for exact dictionary matches.
-- Entries follow the lexical filter's canonical normalization (accent removal and non-alphanumeric
-- replacement), so both user input and dictionary terms compare in the same representation.
-- "cretino" is intentionally absent because V130 already contains it as Portuguese EXPLICIT;
-- the schema has no language column, so downgrading that existing local block would be unsafe.
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at)
VALUES
    -- French
    (gen_random_uuid(), $$connard$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$connasse$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$salaud$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$enfoire$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$encule$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$abruti$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$cretin$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$trou du cul$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$fils de pute$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$pauvre con$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- German
    (gen_random_uuid(), $$arschloch$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$vollidiot$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$drecksack$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$wichser$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$hurensohn$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$missgeburt$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$dummkopf$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$schwachkopf$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$mistkerl$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$schei kerl$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Italian
    (gen_random_uuid(), $$stronzo$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$coglione$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$deficiente$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$testa di cazzo$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$figlio di puttana$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$pezzo di merda$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$bastardo$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$imbecille$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), $$rompicoglioni$$, 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (term) DO NOTHING;
