package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Checks a dynamic report definition (US-15) against the allow-list before
 * anything is read: course id, metrics, dimensions and the metric x
 * dimension matrix of {@link MetricRules}. Every rejection answers 400.
 */
@Component
@NoArgsConstructor
public class ReportDefinitionValidator {

    /** Longest course id accepted: the size of the course id columns. */
    private static final int MAX_COURSE_ID_LENGTH = 64;

    /** Parameter name for field in error mappings. */
    private static final String FIELD_PARAM = "field";

    /**
     * Normalizes and validates a definition: null lists become empty, repeats
     * are dropped and the course id is trimmed. The matrix applies to every
     * requested metric, available or not; the period is not judged here.
     * @param config definition received; it is left untouched
     * @return a normalized copy that passed every rule
     * @throws InvalidReportDefinitionException when a rule is broken
     */
    public ReportConfigDto validate(ReportConfigDto config) {
        String courseId = normalizeCourseId(config.getCourseId());
        List<ReportMetric> metrics = normalize(config.getMetrics(), "metrics");
        List<ReportDimension> groupBy = normalize(config.getGroupBy(), "groupBy");
        List<RiskLevel> riskLevels = normalize(config.getRiskLevels(), "riskLevels");
        if (metrics.isEmpty()) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_METRIC_REQUIRED,
                    Map.of(FIELD_PARAM, "metrics"), "At least one metric is required");
        }
        for (ReportMetric metric : metrics) {
            checkMetric(metric, groupBy, riskLevels);
        }
        return ReportConfigDto.builder()
                .courseId(courseId)
                .metrics(metrics)
                .groupBy(groupBy)
                .riskLevels(riskLevels)
                .from(config.getFrom())
                .to(config.getTo())
                .build();
    }

    // Null means the whole platform; otherwise trimmed, not blank, not long.
    private static String normalizeCourseId(String courseId) {
        if (courseId == null) {
            return null;
        }
        String trimmed = courseId.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.VALIDATION_REQUIRED,
                    Map.of(FIELD_PARAM, "courseId"), "courseId must not be blank");
        }
        if (trimmed.length() > MAX_COURSE_ID_LENGTH) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.VALIDATION_TOO_LONG,
                    Map.of(FIELD_PARAM, "courseId", "max", MAX_COURSE_ID_LENGTH),
                    "courseId must have at most %d characters".formatted(MAX_COURSE_ID_LENGTH));
        }
        return trimmed;
    }

    // Read-only list with each value once, in its first position.
    private static <T> List<T> normalize(List<T> values, String field) {
        if (values == null) {
            return List.of();
        }
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of(FIELD_PARAM, field), "%s must not contain null values".formatted(field));
        }
        return values.stream().distinct().toList();
    }

    private static void checkMetric(ReportMetric metric, List<ReportDimension> groupBy, List<RiskLevel> riskLevels) {
        MetricRules.Rule rule = MetricRules.ruleOf(metric);
        for (ReportDimension dimension : groupBy) {
            if (!rule.allowedDimensions().contains(dimension)) {
                throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_GROUPING_NOT_ALLOWED,
                        Map.of("metric", metric.name(), "dimension", dimension.name()),
                        "Metric %s cannot be grouped by %s".formatted(metric, dimension));
            }
        }
        for (ReportDimension required : rule.requiredDimensions()) {
            if (!groupBy.contains(required)) {
                throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_GROUPING_REQUIRED,
                        Map.of("metric", metric.name(), "dimension", required.name()),
                        "Metric %s requires grouping by %s".formatted(metric, required));
            }
        }
        // Survey answers, final statuses and the attempt counts of a course
        // are figures of the cohort: they must never be crossed with
        // subgroups of students.
        boolean cohortCounts = rule.family() == MetricRules.Family.SURVEY
                || rule.family() == MetricRules.Family.ACADEMIC_OUTCOME
                || rule.family() == MetricRules.Family.ASSIGNMENTS;
        if (cohortCounts && !riskLevels.isEmpty()) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_FILTER_NOT_ALLOWED,
                    Map.of("metric", metric.name(), "filter", "riskLevels"),
                    "Metric %s cannot be filtered by risk level".formatted(metric));
        }
    }
}
