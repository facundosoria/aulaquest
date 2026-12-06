package ar.edu.utn.frc.tup.p4.reporting.entities;

import ar.edu.utn.frc.tup.p4.administration.entities.JsonValueConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Entity representing an asynchronous export job for reports.
 */
@Entity
@Table(name = "export_job", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ExportJob {

    /** Default link expiration time in hours. */
    public static final long EXPIRATION_HOURS = 24L;

    /** Maximum character length for requester ID. */
    private static final int REQUESTER_ID_LENGTH = 100;

    /** Maximum character length for requester role. */
    private static final int REQUESTER_ROLE_LENGTH = 50;

    /** Longest language code stored in {@code language}. */
    private static final int LANGUAGE_LENGTH = 5;

    /** Maximum character length for course ID. */
    private static final int COURSE_ID_LENGTH = 100;

    /** Maximum character length for export type. */
    private static final int EXPORT_TYPE_LENGTH = 50;

    /** Maximum character length for format. */
    private static final int FORMAT_LENGTH = 20;

    /** Maximum character length for status. */
    private static final int STATUS_LENGTH = 30;

    /** Maximum character length for file name and URLs. */
    private static final int STRING_LENGTH_255 = 255;

    /** Maximum character length for error messages. */
    private static final int ERROR_MESSAGE_LENGTH = 500;

    /** Unique identifier of the export job. */
    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    /** Identifier of the user requesting the export. */
    @Column(name = "requester_id", nullable = false, length = REQUESTER_ID_LENGTH)
    private String requesterId;

    /** Organization that owns this export and its generated file. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Role of the user requesting the export (ADMIN or PROFESSOR). */
    @Column(name = "requester_role", nullable = false, length = REQUESTER_ROLE_LENGTH)
    private String requesterRole;

    /** Course identifier if the report is scoped to a specific course/cohort. */
    @Column(name = "course_id", length = COURSE_ID_LENGTH)
    private String courseId;

    /** Type of the report being exported. */
    @Enumerated(EnumType.STRING)
    @Column(name = "export_type", nullable = false, length = EXPORT_TYPE_LENGTH)
    private ExportType exportType;

    /** File format of the export (e.g. CSV). */
    @Enumerated(EnumType.STRING)
    @Column(name = "format", nullable = false, length = FORMAT_LENGTH)
    private ExportFormat format = ExportFormat.CSV;

    /** Current execution status of the job. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ExportStatus status = ExportStatus.PENDING;

    /** Raw binary content of the generated file. */
    @Column(name = "file_content")
    private byte[] fileContent;

    /** Generated file name. */
    @Column(name = "file_name", length = STRING_LENGTH_255)
    private String fileName;

    /** Error details if the job failed. */
    @Column(name = "error_message", length = ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    /** Relative or absolute URL to download the generated file. */
    @Column(name = "download_url", length = STRING_LENGTH_255)
    private String downloadUrl;

    /** Timestamp when the download link expires. */
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    /** Timestamp when the job was created. */
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    /** Timestamp when the job finished execution. */
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    /** Language of the texts around the table of the file: es, en or pt. */
    @Column(name = "language", nullable = false, length = LANGUAGE_LENGTH)
    private String language = "es";

    /**
     * Filters of a PARAMETERS_AUDIT export, as their wire names in JSON; null
     * for every other type and for an audit export of the whole history.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "filters")
    private Object filters;

    /**
     * Definition of a DYNAMIC_METRICS export, as its wire names in JSON, with the
     * period already resolved; null for every other type.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "report_definition")
    private Object reportDefinition;

    /**
     * Initializes identifiers and timestamps before persisting.
     */
    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (expiresAt == null) {
            expiresAt = createdAt.plusHours(EXPIRATION_HOURS);
        }
        if (format == null) {
            format = ExportFormat.CSV;
        }
        if (status == null) {
            status = ExportStatus.PENDING;
        }
    }
}
