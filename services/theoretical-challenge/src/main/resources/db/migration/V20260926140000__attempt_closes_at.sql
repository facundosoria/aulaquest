-- V20260926140000: plazo del intento que manda el motor al abrirlo (review del PR #27).
--
-- Opcional: sin plazo, el intento se cierra por la entrega o por ATTEMPT_EXPIRED (HU66).
-- Con plazo, despues de closes_at el borrador ya no se guarda (H-23).
ALTER TABLE teoricos.draft_attempt ADD COLUMN closes_at TIMESTAMPTZ;
