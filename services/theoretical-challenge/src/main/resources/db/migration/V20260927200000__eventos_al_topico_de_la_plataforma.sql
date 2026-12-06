-- =============================================================================
-- Descartar los eventos que nunca salieron hacia Product-Domains
-- =============================================================================
-- El topico por defecto paso de Product-Domains a challenges.events, el que crea
-- la plataforma (tpi-system-compose, docs/kafka-contract.md). Cada fila del
-- outbox guarda su topico al escribirse, asi que las que todavia no salieron
-- apuntan a Product-Domains, que no existe.
--
-- No se mueven al topico nuevo: se escribieron antes de la integracion con el
-- motor (pruebas, Swagger), con intentos y desafios que el motor no conoce, y
-- el topico es compartido con el G05. No se pierde nada: hasta hoy el motor
-- nunca abrio un intento teorico nuestro, y el contenido lo confirma por
-- GET /challenges/{id}/content-exists. Quedan como FALLIDO, que el publicador
-- no reintenta, para que se vea que se descartaron. Las publicadas no cambian.
-- =============================================================================
UPDATE teoricos.outbox_event
SET status = 'FALLIDO'
WHERE topic_destino = 'Product-Domains'
  AND status = 'PENDIENTE';
