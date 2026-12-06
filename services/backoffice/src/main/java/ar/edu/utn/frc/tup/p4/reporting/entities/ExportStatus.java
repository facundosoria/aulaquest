package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Status of an asynchronous export job.
 */
public enum ExportStatus {
    /** Job requested and queued for processing. */
    PENDING,
    /** Job is currently being processed. */
    PROCESSING,
    /** Export completed successfully and file is ready for download. */
    COMPLETED,
    /** Job failed during generation. */
    FAILED,
    /** Download link expired (after 24h). */
    EXPIRED
}
