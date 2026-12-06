package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.UUID;

/**
 * Service for asynchronous background execution of report exports.
 */
public interface AsyncReportExportProcessor {

    /**
     * Executes the report export in a background thread, updates job status,
     * persists generated binary content and emits EXPORT_READY to outbox.
     *
     * @param jobId unique job identifier
     */
    void processExportAsync(UUID jobId);
}
