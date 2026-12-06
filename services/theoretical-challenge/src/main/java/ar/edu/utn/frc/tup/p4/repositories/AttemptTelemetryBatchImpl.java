package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Collections;
import java.util.List;

/**
 * HU113 CA2: JDBC evita registrar y recorrer 200 entidades en el contexto de persistencia por lote.
 * Conserva la misma transaccion, claves, restricciones e idempotencia protegida por el bloqueo del intento.
 */
public final class AttemptTelemetryBatchImpl implements AttemptTelemetryBatch {
    /** Acceso a la conexion de la transaccion JPA actual. */
    private final JdbcTemplate jdbc;

    /**
     * Construye la escritura por lotes.
     * @param template acceso JDBC administrado por Spring
     */
    public AttemptTelemetryBatchImpl(final JdbcTemplate template) {
        this.jdbc = template;
    }

    @Override
    public int insertBatch(final List<AttemptTelemetryEventEntity> fresh) {
        if (fresh.isEmpty()) {
            return 0;
        }
        // H-07: executeUpdate cuenta solo las filas nuevas; las secuencias ya guardadas no suman.
        final Integer inserted = jdbc.execute((ConnectionCallback<Integer>) connection -> {
            final boolean h2 = "H2".equals(connection.getMetaData().getDatabaseProductName());
            // Un solo INSERT evita viajes por sublotes del driver y un SELECT previo de 200 secuencias.
            final String tuple = "(?, ?, ?, ?, ?, ?, ?, " + (h2 ? "? FORMAT JSON" : "CAST(? AS jsonb)") + ")";
            final String values = String.join(", ", Collections.nCopies(fresh.size(), tuple));
            final String columns = "(id, attempt_id, seq, type, client_ts, server_ts, item_version_id, data)";
            final String sql = "INSERT INTO teoricos.attempt_telemetry_event " + columns
                    + (h2 ? " SELECT v.* FROM (VALUES " + values + ") v" + columns
                        + " WHERE NOT EXISTS (SELECT 1 FROM teoricos.attempt_telemetry_event old "
                        + "WHERE old.attempt_id = v.attempt_id AND old.seq = v.seq)"
                        : " VALUES " + values + " ON CONFLICT (attempt_id, seq) DO NOTHING");
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = 1;
                for (final AttemptTelemetryEventEntity event : fresh) {
                    index = bind(statement, event, index);
                }
                return statement.executeUpdate();
            }
        });
        return inserted == null ? 0 : inserted;
    }

    /**
     * Enlaza los mismos valores de la entidad sin conversion de zonas horarias ni texto SQL concatenado.
     * @param statement insercion parametrizada
     * @param event hecho validado
     * @param first primer parametro del evento
     * @return primer parametro libre del evento siguiente
     * @throws SQLException si falla el enlace de parametros
     */
    private static int bind(final PreparedStatement statement, final AttemptTelemetryEventEntity event,
                            final int first) throws SQLException {
        int index = first;
        statement.setObject(index++, event.getId());
        statement.setObject(index++, event.getAttemptId());
        statement.setLong(index++, event.getSequence());
        statement.setString(index++, event.getType().name());
        statement.setTimestamp(index++, Timestamp.from(event.getClientTs()));
        statement.setTimestamp(index++, Timestamp.from(event.getServerTimestamp()));
        statement.setObject(index++, event.getItemVersionId(), Types.BIGINT);
        statement.setString(index++, event.getData());
        return index;
    }
}
