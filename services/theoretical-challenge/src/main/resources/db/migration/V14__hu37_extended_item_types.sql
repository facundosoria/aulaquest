-- V14: Tipos autocorregibles adicionales (HU37): respuesta corta, numerica,
-- palabra perdida y emparejamiento aleatorio.
--
-- Amplia el CHECK de V7 (ck_item_versions_type) para admitir los 4 tipos
-- nuevos sin tocar los 4 originales de HU12. RANDOM_MATCHING tambien entra
-- al CHECK aunque nunca se crea via POST /teoricos/items (HU37): el service
-- de generacion arma su payload/criterion y lo persiste como cualquier otra
-- version, solo que sin intervencion manual del profesor.

ALTER TABLE teoricos.item_versions
    DROP CONSTRAINT ck_item_versions_type;

ALTER TABLE teoricos.item_versions
    ADD CONSTRAINT ck_item_versions_type
        CHECK (type IN ('MULTIPLE_CHOICE', 'TRUE_FALSE', 'MATCHING', 'ORDERING',
                         'SHORT_ANSWER', 'NUMERIC', 'MISSING_WORD', 'RANDOM_MATCHING'));
