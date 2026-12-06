package com.utn.tpi.roadmap.services.recovery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Organizaciones con publicaciones de recuperación pendientes. El planificador
 * corre sin request, así que no puede consultar la entidad con filtro de tenant.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RecoveryOrganizations {

    /** Consulta cruzada de organizaciones. */
    private final JdbcTemplate jdbc;

    /**
     * Crea la consulta.
     * @param template conexión a la base
     */
    public RecoveryOrganizations(JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Organizaciones con publicaciones vencidas.
     * @param now momento de corte
     * @return organizaciones con trabajo
     */
    public List<UUID> withPendingPublishes(Instant now) {
        return jdbc.query("SELECT DISTINCT organization_id FROM recovery_generation_job "
                        + "WHERE status = 'PUBLISHING' AND next_attempt_at IS NOT NULL AND next_attempt_at <= ? "
                        + "ORDER BY organization_id",
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)),
                Timestamp.from(now));
    }
}
