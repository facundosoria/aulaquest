package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Response DTO representing the status and details of an export job.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExportJobResponseDto {

    /** Unique identifier of the export job. */
    @JsonProperty("job_id")
    private UUID jobId;

    /** Current execution status of the job. */
    private ExportStatus status;

    /** Type of report exported. */
    @JsonProperty("export_type")
    private ExportType exportType;

    /** Format of the exported file. */
    private ExportFormat format;

    /** Course identifier if the job is scoped. */
    @JsonProperty("course_id")
    private String courseId;

    /** Relative URL to download the generated file when completed. */
    @JsonProperty("download_url")
    private String downloadUrl;

    /** Timestamp when the download link expires. */
    @JsonProperty("expires_at")
    private OffsetDateTime expiresAt;

    /** Timestamp when the job was requested. */
    @JsonProperty("created_at")
    private OffsetDateTime createdAt;

    /** Timestamp when the job completed execution. */
    @JsonProperty("completed_at")
    private OffsetDateTime completedAt;

    /** Error message if the job failed. */
    @JsonProperty("error_message")
    private String errorMessage;

    /** Stable machine-readable error code if the job failed. */
    @JsonProperty("error_code")
    private String errorCode;

    /** Error parameters for i18n interpolation if the job failed. */
    @JsonProperty("error_params")
    private Map<String, Object> errorParams;
}
