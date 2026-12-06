package com.utn.tpi.roadmap.services.recovery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Secciones cuya recuperación quedó sin decidir porque Courses no respondió la política de IA. Se
 * marcan al descartar el evento y un barrido las reintenta; no hay reintento de ninguna otra sección.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RecoveryProvisionPending {

    /** Acceso JDBC: la tabla no necesita entidad. */
    private final JdbcTemplate jdbc;

    /**
     * Sección pendiente y su organización.
     * @param sectionId sección
     * @param organizationId organización dueña
     */
    public record Entry(UUID sectionId, UUID organizationId) {
    }

    /**
     * Crea el almacén.
     * @param jdbcTemplate acceso JDBC
     */
    public RecoveryProvisionPending(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * Marca la sección como pendiente; marcarla de nuevo no cambia nada.
     * @param sectionId sección
     * @param organizationId organización dueña
     */
    public void mark(UUID sectionId, UUID organizationId) {
        jdbc.update("INSERT INTO recovery_provision_pending (section_id, organization_id) VALUES (?, ?) "
                + "ON CONFLICT (section_id) DO NOTHING", sectionId, organizationId);
    }

    /**
     * Quita la marca.
     * @param sectionId sección
     */
    public void clear(UUID sectionId) {
        jdbc.update("DELETE FROM recovery_provision_pending WHERE section_id = ?", sectionId);
    }

    /**
     * Las pendientes más antiguas.
     * @param limit cuántas como máximo
     * @return secciones pendientes, la más antigua primero
     */
    public List<Entry> oldest(int limit) {
        return jdbc.query("SELECT section_id, organization_id FROM recovery_provision_pending "
                        + "ORDER BY created_at, section_id LIMIT ?",
                (resultSet, rowNumber) -> new Entry(UUID.fromString(resultSet.getString(1)),
                        UUID.fromString(resultSet.getString(2))), limit);
    }
}
