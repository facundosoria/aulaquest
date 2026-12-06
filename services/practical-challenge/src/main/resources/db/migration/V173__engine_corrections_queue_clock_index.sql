-- V173 índice del reloj de cola: findByStatusQueuedBefore filtra y ordena por
-- coalesce(queued_at, creation_datetime), por lo que el índice de V6 sobre
-- (status, creation_datetime) no puede atender a las correcciones reencoladas.
-- Con 74 filas Postgres sigue eligiendo seq scan; esto deja el plan listo para
-- cuando la tabla crezca. La expresión es exactamente la de la consulta del sweeper.

CREATE INDEX IF NOT EXISTS idx_engine_corrections_status_queue_clock
    ON engine_corrections (status, coalesce(queued_at, creation_datetime));
