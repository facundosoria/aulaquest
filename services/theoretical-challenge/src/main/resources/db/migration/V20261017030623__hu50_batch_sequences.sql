-- HU50 (CI-72), issue #102: reservar ids antes de insertar permite guardar copias por lotes.
-- No cambia filas, claves ni referencias. La reserva coincide con PersistenceBatching.
-- ACCESS EXCLUSIVE bloquea lecturas y escrituras mientras se calcula el inicio de cada secuencia.
LOCK TABLE teoricos.items, teoricos.item_versions, teoricos.item_audit, teoricos.content_items
    IN ACCESS EXCLUSIVE MODE;

DO $$
DECLARE
    target_table TEXT;
    target_sequence TEXT;
    highest_id BIGINT;
    last_reserved BIGINT;
BEGIN
    FOREACH target_table IN ARRAY ARRAY['items', 'item_versions', 'item_audit', 'content_items']
    LOOP
        target_sequence := pg_get_serial_sequence(format('teoricos.%I', target_table), 'id');
        EXECUTE format('SELECT COALESCE(MAX(id), 0) FROM teoricos.%I', target_table) INTO highest_id;
        EXECUTE format('SELECT last_value FROM %s', target_sequence) INTO last_reserved;
        -- El limite superior del primer bloque debe dejar TODOS sus ids por encima de los usados.
        -- No se retrocede una secuencia adelantada por un rollback. RESTART es transaccional.
        EXECUTE format('ALTER SEQUENCE %s INCREMENT BY 50 RESTART WITH %s',
            target_sequence, GREATEST(highest_id, last_reserved) + 50);
    END LOOP;
END $$;
