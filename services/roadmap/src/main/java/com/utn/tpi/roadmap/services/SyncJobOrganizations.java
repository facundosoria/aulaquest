package com.utn.tpi.roadmap.services;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Lists the organizations that own sync job work without opening a Hibernate session: the
 * scheduler runs without a request organization, so it cannot query the tenant-scoped entity.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SyncJobOrganizations {

    /** Cross-organization aggregate lookup. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the lookup.
     *
     * @param template database connection
     */
    public SyncJobOrganizations(JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Lists organizations with jobs waiting or running.
     *
     * @return organizations with active jobs
     */
    public List<UUID> withActiveJobs() {
        return query("SELECT DISTINCT organization_id FROM roadmap_sync_job "
                + "WHERE status IN ('QUEUED', 'RUNNING') ORDER BY organization_id");
    }

    /**
     * Lists organizations with a running job leased by the worker.
     *
     * @param worker worker id
     * @return organizations whose lease the worker can renew
     */
    public List<UUID> withRunningJobs(String worker) {
        return query("SELECT DISTINCT organization_id FROM roadmap_sync_job "
                + "WHERE status = 'RUNNING' AND locked_by = ? ORDER BY organization_id", worker);
    }

    /**
     * Lists organizations with terminal jobs to clean up.
     *
     * @return organizations with finished jobs
     */
    public List<UUID> withFinishedJobs() {
        return query("SELECT DISTINCT organization_id FROM roadmap_sync_job "
                + "WHERE status IN ('DONE', 'FAILED') ORDER BY organization_id");
    }

    private List<UUID> query(String sql, Object... args) {
        return jdbc.query(sql,
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)), args);
    }
}
