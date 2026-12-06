-- V20260925140000: Retirar las filas de TEORICO_CORREGIDO que nunca salieron.
--
-- TEORICO_CORREGIDO pasa a ser CHALLENGE_CORRECTED, con el sobre y el payload del
-- G05 (el motor lee a los dos correctores igual). Las filas viejas tienen el
-- payload anterior, sin sobre: si el publicador las mandara, el motor recibiria un
-- mensaje que no sabe leer. Nunca se publicaron (no habia publicador), asi que
-- quedan FALLIDO y se conservan como registro; no se borran ni se reescriben.
UPDATE teoricos.outbox_event
SET status = 'FALLIDO'
WHERE event_type = 'TEORICO_CORREGIDO'
  AND status = 'PENDIENTE';
