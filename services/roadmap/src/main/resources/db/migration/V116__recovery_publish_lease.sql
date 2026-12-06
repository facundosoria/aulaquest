-- Reserva del reintento automático de publicación de recuperación. El worker
-- graba un id propio al reservar el job y, después de consultar al Motor, solo
-- escribe si el job sigue con ese mismo id. Cualquier otra escritura del job
-- (publicación manual, cancelación, regeneración) lo borra, así el worker no
-- cierra un job con lo que validó antes de ese cambio.
ALTER TABLE recovery_generation_job ADD COLUMN publish_lease_id UUID;
