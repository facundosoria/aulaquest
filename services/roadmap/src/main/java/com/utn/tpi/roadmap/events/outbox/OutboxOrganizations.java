package com.utn.tpi.roadmap.events.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** Lists pending tenants without a Hibernate session. */
@Component
public class OutboxOrganizations {

    /** Cross-organization aggregate lookup. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the lookup.
     * @param template database connection
     */
    public OutboxOrganizations(JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Lists organizations with pending delivery work.
     * @return organizations with active rows
     */
    public List<UUID> pending() {
        return jdbc.query("SELECT DISTINCT organization_id FROM outbox_event "
                        + "WHERE status IN ('PENDING', 'PROCESSING') AND deleted_at IS NULL "
                        + "ORDER BY organization_id",
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)));
    }
}
