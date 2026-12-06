package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Payload published to notifications.events when an export is ready for download.
 * Conforms to contratos-kafka v8 §4.3.A.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public final class ExportReadyEventPayload {

    /** Identifier of the target student/user for in-app routing. */
    @JsonProperty("student_id")
    private String studentId;

    /** Unique identifier of the completed export job. */
    @JsonProperty("export_id")
    private UUID exportId;

    /** Identifier of the user who requested the export. */
    @JsonProperty("requester_id")
    private String requesterId;

    /** Organization that owns the export job and download. */
    @JsonProperty("organization_id")
    private UUID organizationId;

    /** Course identifier if scoped. */
    @JsonProperty("course_id")
    private String courseId;

    /** Format of the generated export: CSV, PDF or XLSX. */
    @JsonProperty("export_type")
    @JsonAlias("format")
    private String exportType;

    /** Relative or absolute URL to download the report file. */
    @JsonProperty("file_url")
    @JsonAlias("download_url")
    private String fileUrl;

    /** Timestamp when the download URL expires. */
    @JsonProperty("expires_at")
    private OffsetDateTime expiresAt;
}
