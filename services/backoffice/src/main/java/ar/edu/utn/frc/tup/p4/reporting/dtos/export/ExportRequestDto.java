package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Request payload to trigger an asynchronous report export.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExportRequestDto {

    /** Type of report to be exported. */
    @NotNull(message = "export_type is mandatory")
    @JsonProperty("export_type")
    private ExportType exportType;

    /** Desired file format (defaults to CSV if null). */
    private ExportFormat format;

    /** Optional course identifier for scoped exports. */
    @JsonProperty("course_id")
    private String courseId;

    /** Language of the texts around the table: es, en or pt (default es). */
    @Pattern(regexp = "es|en|pt", message = "language must be es, en or pt")
    private String language;

    /** Optional filters of a PARAMETERS_AUDIT export; refused for any other type. */
    private AuditExportFiltersDto filters;

    /** Saved template (DYNAMIC_METRICS only); excludes config. */
    @JsonProperty("template_id")
    private Long templateId;

    /** Inline definition (DYNAMIC_METRICS only); excludes template_id. */
    @Valid
    private ReportConfigDto config;

    /**
     * Organization of an ORGANIZATION_SUMMARY. A platform session names it;
     * an organization session may omit or repeat its own (else 403).
     */
    @JsonProperty("organization_id")
    private UUID organizationId;

    /**
     * Period and courses of an ORGANIZATION_SUMMARY export; refused for any
     * other type.
     */
    @JsonProperty("organization_summary")
    @Valid
    private OrganizationSummaryFiltersDto organizationSummary;
}
