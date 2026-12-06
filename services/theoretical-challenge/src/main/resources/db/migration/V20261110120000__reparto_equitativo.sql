-- V20261110120000: reparto equitativo de la bolsa de preguntas.
--
-- 1) content_draw_rules.distribution_mode: RANDOM sortea al azar, como hasta ahora; BALANCED da a cada
--    entrada las preguntas menos recibidas del desafio. Las reglas existentes quedan en RANDOM y no cambian.
--    Los valores los controla el enum DistributionMode, sin CHECK, para no reescribirlo si se agrega otro.
-- 2) content_items.distribution_offset: lo que se suma a lo recibido de la pregunta para el reparto. Una
--    pregunta que entra a una regla equitativa ya usada arranca con el menor conteo de las que estaban; las
--    que siguen conservan el suyo. Puede ser negativo (una pregunta que vuelve con mas historia que el resto).
--
-- No hace falta indice: attempt_drawn_items(content_item_id) ya lo tiene (V20261031200000).

ALTER TABLE teoricos.content_draw_rules
    ADD COLUMN distribution_mode VARCHAR(16) NOT NULL DEFAULT 'RANDOM';

ALTER TABLE teoricos.content_items
    ADD COLUMN distribution_offset INT NOT NULL DEFAULT 0;
