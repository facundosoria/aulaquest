package com.utn.tpi.roadmap.graph.sync;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Marcas de roadmaps con cambios sin copiar a Neo4j ({@code graph_sync_pending},
 * V50). Las escribe {@link GraphChangeListener} dentro de la transacción del
 * cambio; acá se leen, se borran y se anotan los intentos fallidos.
 */
@Component
public class GraphSyncMarks {

    // Single-statement writes are atomic through JDBC without a Hibernate session.

    // Va por JDBC y no por una entidad: el listener escribe la marca durante
    // el flush de Hibernate, y una entidad dispararía sus propios eventos.

    // Alta de la marca sin chocar con otra transacción que marque el mismo
    // roadmap: en Postgres, ON CONFLICT; H2 no lo admite con columna y usa
    // MERGE ... KEY. Si ya existía, el UPDATE siguiente le pone la fecha y sube
    // la generación. generation no va en el alta: arranca en 1 por el DEFAULT y
    // el MERGE de H2 no la pisa al encontrar la fila.
    /** Alta de la marca en Postgres. */
    static final String INSERT_POSTGRES_SQL = "INSERT INTO graph_sync_pending (roadmap_id, marked_at, attempts) "
            + "VALUES (:roadmapId, :markedAt, 0) ON CONFLICT (roadmap_id) DO NOTHING";

    /** Alta de la marca en H2 (tests y perfil dev). */
    static final String INSERT_H2_SQL = "MERGE INTO graph_sync_pending (roadmap_id, marked_at, attempts) "
            + "KEY (roadmap_id) VALUES (:roadmapId, :markedAt, 0)";

    /**
     * Vuelve a marcar: la generación nueva le avisa al proyector que hubo otro
     * cambio. La incrementa la base con el lock de la fila (V102), así que dos
     * marcas nunca comparten generación aunque vengan de instancias distintas.
     */
    static final String TOUCH_SQL = "UPDATE graph_sync_pending SET marked_at = :markedAt, "
            + "generation = generation + 1 WHERE roadmap_id = :roadmapId";

    /** Fila de graph_sync_pending a marca. */
    private static final RowMapper<PendingMark> MARK_ROW = (row, index) -> new PendingMark(
            row.getObject("roadmap_id", UUID.class), row.getTimestamp("marked_at").toInstant(),
            row.getInt("attempts"), row.getLong("generation"));

    /** Columnas de una marca leída. */
    private static final String MARK_COLUMNS = "SELECT roadmap_id, marked_at, attempts, generation "
            + "FROM graph_sync_pending ";

    /** Largo de la columna last_error. */
    private static final int ERROR_MAX_LENGTH = 500;

    /** Acceso JDBC a la misma base de la aplicación. */
    private final NamedParameterJdbcTemplate jdbc;

    /** Alta de la marca para el motor de esta base. */
    private final String markInsertSql;

    /**
     * Almacén de marcas sobre la base de la aplicación.
     *
     * @param jdbcTemplate acceso JDBC a esa base
     */
    public GraphSyncMarks(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
        this.markInsertSql = insertSqlFor(jdbcTemplate.getJdbcTemplate().execute(
                (java.sql.Connection connection) -> connection.getMetaData().getDatabaseProductName()));
    }

    /**
     * Sentencia de alta de la marca para un motor.
     *
     * @param databaseProductName nombre que informa el driver JDBC
     * @return MERGE para H2; ON CONFLICT para Postgres y el resto
     */
    static String insertSqlFor(String databaseProductName) {
        return "H2".equalsIgnoreCase(databaseProductName) ? INSERT_H2_SQL : INSERT_POSTGRES_SQL;
    }

    /** @return la sentencia de alta de la marca que usa esta base */
    String insertSql() {
        return markInsertSql;
    }

    /**
     * Momento de una marca, con la precisión que guarda la columna.
     *
     * @return ahora, truncado a microsegundos
     */
    static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Marca roadmaps desde fuera de una edición (reconciliación o pruebas).
     *
     * @param roadmapIds roadmaps a volver a copiar
     */
    @Transactional
    public void mark(Collection<UUID> roadmapIds) {
        Timestamp markedAt = Timestamp.from(now());
        roadmapIds.forEach(roadmapId -> {
            MapSqlParameterSource params = new MapSqlParameterSource("roadmapId", roadmapId)
                    .addValue("markedAt", markedAt);
            jdbc.update(markInsertSql, params);
            jdbc.update(TOUCH_SQL, params);
        });
    }

    /**
     * Marcas pendientes, primero las más viejas.
     *
     * @param limit cuántas como máximo
     * @return roadmap y momento de cada marca
     */
    public List<PendingMark> pending(int limit) {
        return jdbc.query(MARK_COLUMNS + "ORDER BY marked_at LIMIT :limit",
                new MapSqlParameterSource("limit", limit), MARK_ROW);
    }

    /**
     * Marca vigente de un roadmap, si tiene.
     *
     * @param roadmapId roadmap
     * @return la marca o vacía si no hay cambios pendientes
     */
    public Optional<PendingMark> of(UUID roadmapId) {
        return jdbc.query(MARK_COLUMNS + "WHERE roadmap_id = :id",
                new MapSqlParameterSource("id", roadmapId), MARK_ROW).stream().findFirst();
    }


    /**
     * Borra la marca solo si nadie volvió a marcar mientras se copiaba: compara
     * la generación, no la fecha, porque dos marcas pueden compartir instante.
     *
     * @param mark marca que se tomó antes de copiar
     * @return true si la borró; false si hubo un cambio más nuevo
     */
    public boolean clear(PendingMark mark) {
        return jdbc.update("DELETE FROM graph_sync_pending WHERE roadmap_id = :id AND generation = :generation",
                new MapSqlParameterSource("id", mark.roadmapId())
                        .addValue("generation", mark.generation())) > 0;
    }

    /**
     * Anota una copia fallida; la marca queda para el próximo intento.
     *
     * @param roadmapId roadmap que no se pudo copiar
     * @param error motivo, recortado al largo de la columna
     */
    public void recordFailure(UUID roadmapId, String error) {
        String message = error == null ? "sin detalle" : error;
        jdbc.update("UPDATE graph_sync_pending SET attempts = attempts + 1, last_error = :error "
                        + "WHERE roadmap_id = :id",
                new MapSqlParameterSource("id", roadmapId)
                        .addValue("error", message.length() > ERROR_MAX_LENGTH
                                ? message.substring(0, ERROR_MAX_LENGTH) : message));
    }

    /**
     * Cantidad de roadmaps con cambios pendientes de copiar.
     *
     * @return cantidad de marcas
     */
    public long count() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM graph_sync_pending",
                new MapSqlParameterSource(), Long.class);
        return count == null ? 0L : count;
    }

    /**
     * Momento de la marca más antigua.
     *
     * @return instante de la marca más vieja, o vacío si no hay marcas
     */
    public Optional<Instant> oldestMarkedAt() {
        Timestamp oldest = jdbc.queryForObject("SELECT MIN(marked_at) FROM graph_sync_pending",
                new MapSqlParameterSource(), Timestamp.class);
        return Optional.ofNullable(oldest).map(Timestamp::toInstant);
    }

    /**
     * Una marca leída de la tabla.
     *
     * @param roadmapId roadmap con cambios sin copiar
     * @param markedAt último cambio marcado
     * @param attempts copias fallidas hasta ahora
     * @param generation número de la marca; sube con cada cambio nuevo del roadmap
     */
    public record PendingMark(UUID roadmapId, Instant markedAt, int attempts, long generation) {
    }
}
