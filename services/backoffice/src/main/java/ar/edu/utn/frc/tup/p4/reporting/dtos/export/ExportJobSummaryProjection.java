package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Projection interface for export job metadata without loading binary content.
 */
public interface ExportJobSummaryProjection {

    /**
     * Unique identifier of the export job.
     *
     * @return job UUID
     */
    UUID getId();

    /**
     * Requester identifier.
     *
     * @return user ID
     */
    String getRequesterId();

    /**
     * Requester role.
     *
     * @return role name
     */
    String getRequesterRole();

    /**
     * Optional course scope.
     *
     * @return course ID
     */
    String getCourseId();

    /**
     * Report type.
     *
     * @return export type
     */
    ExportType getExportType();

    /**
     * File format.
     *
     * @return format enum
     */
    ExportFormat getFormat();

    /**
     * Current execution status.
     *
     * @return status enum
     */
    ExportStatus getStatus();

    /**
     * Generated file name.
     *
     * @return file name
     */
    String getFileName();

    /**
     * Error message if job failed.
     *
     * @return error description
     */
    String getErrorMessage();

    /**
     * Relative download URL.
     *
     * @return download path
     */
    String getDownloadUrl();

    /**
     * Expiration timestamp.
     *
     * @return instant of expiration
     */
    OffsetDateTime getExpiresAt();

    /**
     * Creation timestamp.
     *
     * @return instant of creation
     */
    OffsetDateTime getCreatedAt();

    /**
     * Completion timestamp.
     *
     * @return instant of completion
     */
    OffsetDateTime getCompletedAt();
}
