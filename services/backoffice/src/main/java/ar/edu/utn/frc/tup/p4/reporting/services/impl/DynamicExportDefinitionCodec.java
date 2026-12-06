package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ExecutableMetrics;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportTemplateLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportDefinitionValidator;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves the definition of a DYNAMIC_METRICS export, keeps it in the job and
 * reads it back. The rules are the ones of POST /reports/run: the same
 * validator and the same period limits, so a request that would not run as a
 * report is refused when the export is asked for, and not by a failed job.
 * The definition is stored with its wire names and with the period already
 * resolved, so the job reads the days the request meant even if it runs later.
 */
@Component
@RequiredArgsConstructor
public class DynamicExportDefinitionCodec {

    /** Message of the 400 for a request that carries both sources or none. */
    private static final String SOURCE_MESSAGE = "Exactly one of template_id or config is required";

    /** Parameter name for the template identifier in error mappings. */
    private static final String TEMPLATE_ID_PARAM = "templateId";

    /** Checks the definition against the allow-list (400). */
    private final ReportDefinitionValidator validator;

    /** Fills and limits the period of the report (400 and 422). */
    private final ReportPeriodResolver periodResolver;

    /** Template store: only the owner of a template can export it. */
    private final ReportTemplateLookup templateLookup;

    /** Tells which metrics can be computed today. */
    private final ExecutableMetrics executableMetrics;

    /** Mapper of the application, which reads the ISO-8601 days back. */
    private final ObjectMapper objectMapper;

    /**
     * Resolves the definition of a DYNAMIC_METRICS export; null for other types.
     * @param type type of the export
     * @param request request of the export
     * @param requesterId user who asks for it, the owner of the template
     * @return the definition with its period resolved, or null
     * @throws InvalidReportDefinitionException when a rule of the report breaks
     */
    public ReportConfigDto resolve(final ExportType type, final ExportRequestDto request, final String requesterId) {
        if (type != ExportType.DYNAMIC_METRICS) {
            checkAbsent(request);
            return null;
        }
        final Long templateId = request.getTemplateId();
        final ReportConfigDto inline = request.getConfig();
        if ((templateId == null) == (inline == null)) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_SOURCE_AMBIGUOUS,
                    Map.of("fields", List.of(TEMPLATE_ID_PARAM, "config")), SOURCE_MESSAGE);
        }
        final ReportConfigDto definition = inline != null ? freeze(inline) : freezeSaved(templateId, requesterId);
        checkCourse(request.getCourseId(), definition.getCourseId());
        if (executableMetrics.of(definition.getMetrics()).isEmpty()) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_METRIC_REQUIRED,
                    noneComputableParams(definition), "None of the requested metrics can be computed yet");
        }
        return definition;
    }

    /**
     * Turns the definition into the value of the job column.
     *
     * @param definition definition with its period resolved, or null
     * @return the definition by its wire names; null without one
     */
    public Object toColumn(final ReportConfigDto definition) {
        if (definition == null) {
            return null;
        }
        final Map<String, Object> column = new LinkedHashMap<>();
        if (definition.getCourseId() != null) {
            column.put("course_id", definition.getCourseId());
        }
        column.put("metrics", namesOf(definition.getMetrics()));
        column.put("group_by", namesOf(definition.getGroupBy()));
        column.put("risk_levels", namesOf(definition.getRiskLevels()));
        column.put("from", String.valueOf(definition.getFrom()));
        column.put("to", String.valueOf(definition.getTo()));
        return column;
    }

    /**
     * Reads the definition a job stored.
     *
     * @param column value of the job column
     * @return the definition, with its period resolved
     * @throws IllegalStateException when the job has no definition
     */
    public ReportConfigDto toDefinition(final Object column) {
        if (column == null) {
            throw new IllegalStateException("The export job has no report definition");
        }
        return objectMapper.convertValue(column, ReportConfigDto.class);
    }

    // The definition is judged like a report: allow-list first, then the period.
    private ReportConfigDto freeze(final ReportConfigDto config) {
        final ReportConfigDto normalized = validator.validate(config);
        final ReportPlan.Period period = periodResolver.resolve(normalized.getFrom(), normalized.getTo());
        return ReportConfigDto.builder()
                .courseId(normalized.getCourseId())
                .metrics(normalized.getMetrics())
                .groupBy(normalized.getGroupBy())
                .riskLevels(normalized.getRiskLevels())
                .from(period.from())
                .to(period.to())
                .build();
    }

    // A missing template and one of another owner answer the same 404.
    private ReportConfigDto freezeSaved(final long templateId, final String requesterId) {
        final ReportConfigDto saved = templateLookup.findOwnedConfig(templateId, requesterId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_NOT_FOUND,
                        Map.of(TEMPLATE_ID_PARAM, templateId),
                        "Report template %d was not found".formatted(templateId)));
        try {
            return freeze(saved);
        } catch (InvalidReportDefinitionException invalid) {
            // The caller sent a valid request; what broke is the stored state.
            throw new BackofficeException(HttpStatus.UNPROCESSABLE_CONTENT,
                    BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_STALE,
                    Map.of(TEMPLATE_ID_PARAM, templateId),
                    "The saved template is no longer a valid report: " + invalid.getReason(), invalid);
        }
    }

    /**
     * Params of the 400 when no requested metric can be computed: the field and
     * the metrics asked for, so the screen names them. It does not rely on the
     * validator's clean list: a client mistake must never become a 500.
     * @param definition definition of the export
     * @return the field and the names of the requested metrics, when there are any
     */
    static Map<String, Object> noneComputableParams(final ReportConfigDto definition) {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("field", "metrics");
        final List<String> names = definition.getMetrics() == null ? List.of() : definition.getMetrics().stream()
                .filter(Objects::nonNull)
                .map(Enum::name)
                .distinct()
                .toList();
        if (!names.isEmpty()) {
            params.put(ExportDataPrecheck.UNAVAILABLE_METRICS_PARAM, names);
        }
        return params;
    }

    // The course lives in the definition; the request may only repeat it.
    private static void checkCourse(final String requestedCourseId, final String definitionCourseId) {
        if (StringUtils.hasText(requestedCourseId) && !requestedCourseId.trim().equals(definitionCourseId)) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_EXPORT_COURSE_MISMATCH,
                    Map.of("field", "course_id"), "course_id must match the course of the report definition");
        }
    }

    // Only the dynamic metrics export runs a report, so only it takes a definition.
    private static void checkAbsent(final ExportRequestDto request) {
        if (request.getTemplateId() != null || request.getConfig() != null) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_EXPORT_DEFINITION_NOT_ALLOWED,
                    Map.of("fields", List.of("template_id", "config")),
                    "config and template_id are accepted only for DYNAMIC_METRICS exports");
        }
    }

    private static <E extends Enum<E>> List<String> namesOf(final List<E> values) {
        return values.stream().map(Enum::name).toList();
    }
}
