-- V4__create_moderation_dictionary.sql

CREATE TABLE chat_moderation_dictionary (
    term_id UUID PRIMARY KEY,
    term VARCHAR(255) NOT NULL UNIQUE,
    category VARCHAR(50) NOT NULL, -- EXPLICIT, SUSPECT
    is_regex BOOLEAN NOT NULL DEFAULT FALSE,
    pattern_version VARCHAR(50) NOT NULL DEFAULT 'v1.0.0',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Seed del corpus base
INSERT INTO chat_moderation_dictionary (term_id, term, category, is_regex, created_at, updated_at) VALUES
    (gen_random_uuid(), 'puto', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'puta', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mierda', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'boludo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pelotudo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'idiota', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'mogolico', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'retrasado', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'trolazo', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'trola', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    
    -- Anglicismos y otros términos ofensivos comunes
    (gen_random_uuid(), 'bitch', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'fuck', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'asshole', 'EXPLICIT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),

    -- Términos sospechosos que requieren desambiguación de IA (contextual)
    (gen_random_uuid(), 'matar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'muerte', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'morir', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'pegar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'golpear', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'odiar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'odio', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    
    -- Integridad Académica (código, trampas)
    (gen_random_uuid(), 'trampa', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'copiar', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'copia', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hackear', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'hack', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'crack', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'resolucion', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (gen_random_uuid(), 'solucion', 'SUSPECT', false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
