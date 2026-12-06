package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ExecutableMetrics;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportTemplateLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportDefinitionValidator;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("DynamicExportDefinitionCodec")
class DynamicExportDefinitionCodecTest {

    private static final String REQUESTER = "user-1";
    private static final long TEMPLATE_ID = 12L;
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 10, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 10, 28);
    private static final ReportPlan.Period PERIOD = new ReportPlan.Period(FIRST_DAY, LAST_DAY,
            Instant.parse("2026-10-01T03:00:00Z"), Instant.parse("2026-10-29T03:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));

    @Mock
    private ReportPeriodResolver periodResolver;

    @Mock
    private ReportTemplateLookup templateLookup;

    @Mock
    private ExecutableMetrics executableMetrics;

    private DynamicExportDefinitionCodec codec;

    @BeforeEach
    void setUp() {
        codec = new DynamicExportDefinitionCodec(new ReportDefinitionValidator(), periodResolver, templateLookup,
                executableMetrics, new ObjectMapper().registerModule(new JavaTimeModule()));
    }

    private static ReportConfigDto config(final String courseId, final List<ReportMetric> metrics) {
        return ReportConfigDto.builder().courseId(courseId).metrics(metrics).build();
    }

    private static ExportRequestDto inline(final ReportConfigDto config) {
        return ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).config(config).build();
    }

    private void periodAndMetricsAvailable() {
        when(periodResolver.resolve(any(), any())).thenReturn(PERIOD);
        when(executableMetrics.of(anyList())).thenReturn(List.of(ReportMetric.APPROVAL_RATE));
    }

    @Test
    @DisplayName("resolve for another export type without a definition returns null")
    void resolve_otherTypeWithoutDefinition_returnsNull() {
        // GIVEN
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.TEACHER_PANEL).build();

        // WHEN
        ReportConfigDto definition = codec.resolve(ExportType.TEACHER_PANEL, request, REQUESTER);

        // THEN
        assertNull(definition);
    }

    @Test
    @DisplayName("resolve for another export type refuses an inline config with a 400 and its own code")
    void resolve_otherTypeWithConfig_throwsDefinitionNotAllowed() {
        // GIVEN
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.TEACHER_PANEL)
                .config(config("C-1", List.of(ReportMetric.APPROVAL_RATE))).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.TEACHER_PANEL, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_EXPORT_DEFINITION_NOT_ALLOWED);
        assertThat(thrown.getErrorCode().getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(thrown.getParams()).containsEntry("fields", List.of("template_id", "config"));
    }

    @Test
    @DisplayName("resolve for another export type refuses a template id with a 400 and its own code")
    void resolve_otherTypeWithTemplateId_throwsDefinitionNotAllowed() {
        // GIVEN
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.COHORT_SUMMARY)
                .templateId(TEMPLATE_ID).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.COHORT_SUMMARY, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_EXPORT_DEFINITION_NOT_ALLOWED);
        assertThat(thrown.getErrorCode().getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("resolve with both a template id and a config is ambiguous")
    void resolve_bothSources_throwsSourceAmbiguous() {
        // GIVEN
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .templateId(TEMPLATE_ID).config(config("C-1", List.of(ReportMetric.APPROVAL_RATE))).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_SOURCE_AMBIGUOUS);
    }

    @Test
    @DisplayName("resolve with neither a template id nor a config is ambiguous")
    void resolve_noSource_throwsSourceAmbiguous() {
        // GIVEN
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_SOURCE_AMBIGUOUS);
    }

    @Test
    @DisplayName("resolve freezes the resolved period into the definition and trims the course")
    void resolve_inlineConfigWithoutDates_freezesTheResolvedPeriod() {
        // GIVEN
        periodAndMetricsAvailable();
        ReportConfigDto config = ReportConfigDto.builder().courseId(" C-1 ")
                .metrics(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.APPROVAL_RATE))
                .groupBy(List.of(ReportDimension.WEEK)).build();

        // WHEN
        ReportConfigDto definition = codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER);

        // THEN
        assertThat(definition.getCourseId()).isEqualTo("C-1");
        assertThat(definition.getMetrics()).containsExactly(ReportMetric.APPROVAL_RATE);
        assertThat(definition.getGroupBy()).containsExactly(ReportDimension.WEEK);
        assertThat(definition.getFrom()).isEqualTo(FIRST_DAY);
        assertThat(definition.getTo()).isEqualTo(LAST_DAY);
        verify(periodResolver).resolve(null, null);
    }

    @Test
    @DisplayName("resolve keeps the dates the request sent when the resolver accepts them")
    void resolve_inlineConfigWithDates_passesThemToTheResolver() {
        // GIVEN
        periodAndMetricsAvailable();
        ReportConfigDto config = ReportConfigDto.builder().courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE)).from(FIRST_DAY).to(LAST_DAY).build();

        // WHEN
        codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER);

        // THEN
        verify(periodResolver).resolve(FIRST_DAY, LAST_DAY);
    }

    @Test
    @DisplayName("resolve judges the definition before the period: a rule broken stops there")
    void resolve_groupingRequiredMissing_throwsBeforeResolvingThePeriod() {
        // GIVEN
        ReportConfigDto config = config("C-1", List.of(ReportMetric.RISK_DISTRIBUTION));

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_GROUPING_REQUIRED);
        verify(periodResolver, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("resolve refuses a definition none of whose metrics can be computed")
    void resolve_noExecutableMetric_throwsMetricRequired() {
        // GIVEN
        when(periodResolver.resolve(any(), any())).thenReturn(PERIOD);
        when(executableMetrics.of(anyList())).thenReturn(List.of());
        ReportConfigDto config = config("C-1", List.of(ReportMetric.CSAT_SATISFIED_PCT));

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER));

        // THEN: the answer names the metrics that cannot be computed, not only the field
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_METRIC_REQUIRED);
        assertThat(thrown.getParams()).containsEntry("field", "metrics")
                .containsEntry(ExportDataPrecheck.UNAVAILABLE_METRICS_PARAM, List.of("CSAT_SATISFIED_PCT"));
    }

    @Test
    @DisplayName("resolve answers a 400, not a failure, for a definition without a metrics list")
    void resolve_nullMetrics_throwsMetricRequiredWithoutNames() {
        // GIVEN
        ReportConfigDto config = config("C-1", null);

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_METRIC_REQUIRED);
        assertThat(thrown.getParams()).isEqualTo(Map.of("field", "metrics"));
    }

    @Test
    @DisplayName("resolve answers a 400, not a failure, for a metrics list with a null in it")
    void resolve_nullInsideMetrics_throwsInvalidValue() {
        // GIVEN
        ReportConfigDto config = config("C-1", Arrays.asList(ReportMetric.APPROVAL_RATE, null));

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, inline(config), REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(thrown.getParams()).isEqualTo(Map.of("field", "metrics"));
    }

    @Test
    @DisplayName("noneComputableParams gives only the field when the definition has no metrics list")
    void noneComputableParams_nullMetrics_givesOnlyTheField() {
        // GIVEN
        ReportConfigDto definition = config("C-1", null);

        // WHEN
        Map<String, Object> params = DynamicExportDefinitionCodec.noneComputableParams(definition);

        // THEN
        assertThat(params).isEqualTo(Map.of("field", "metrics"));
    }

    @Test
    @DisplayName("noneComputableParams skips a null metric and names each of the others once")
    void noneComputableParams_nullAndRepeatedMetrics_namesEachOnce() {
        // GIVEN
        ReportConfigDto definition = config("C-1", Arrays.asList(ReportMetric.AI_TUTOR_USAGE, null,
                ReportMetric.AI_TUTOR_USAGE, ReportMetric.LATE_SUBMISSIONS));

        // WHEN
        Map<String, Object> params = DynamicExportDefinitionCodec.noneComputableParams(definition);

        // THEN
        assertThat(params).containsEntry("field", "metrics")
                .containsEntry(ExportDataPrecheck.UNAVAILABLE_METRICS_PARAM,
                        List.of("AI_TUTOR_USAGE", "LATE_SUBMISSIONS"));
    }

    @Test
    @DisplayName("noneComputableParams gives only the field when the list holds nothing but nulls")
    void noneComputableParams_onlyNulls_givesOnlyTheField() {
        // GIVEN
        ReportConfigDto definition = config("C-1", Arrays.asList(null, null));

        // WHEN
        Map<String, Object> params = DynamicExportDefinitionCodec.noneComputableParams(definition);

        // THEN
        assertThat(params).isEqualTo(Map.of("field", "metrics"));
    }

    @Test
    @DisplayName("resolve accepts a course_id in the request that repeats the one of the definition")
    void resolve_requestCourseRepeatsDefinitionCourse_isAccepted() {
        // GIVEN
        periodAndMetricsAvailable();
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .courseId(" C-1 ").config(config("C-1", List.of(ReportMetric.APPROVAL_RATE))).build();

        // WHEN
        ReportConfigDto definition = codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER);

        // THEN
        assertThat(definition.getCourseId()).isEqualTo("C-1");
    }

    @Test
    @DisplayName("resolve refuses a course_id in the request that differs from the definition")
    void resolve_requestCourseDiffers_throwsCourseMismatch() {
        // GIVEN
        when(periodResolver.resolve(any(), any())).thenReturn(PERIOD);
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .courseId("C-2").config(config("C-1", List.of(ReportMetric.APPROVAL_RATE))).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_EXPORT_COURSE_MISMATCH);
        assertThat(thrown.getErrorCode().getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(thrown.getParams()).containsEntry("field", "course_id");
    }

    @Test
    @DisplayName("resolve refuses a course_id in the request when the definition is for the whole platform")
    void resolve_requestCourseWithPlatformDefinition_throwsCourseMismatch() {
        // GIVEN
        when(periodResolver.resolve(any(), any())).thenReturn(PERIOD);
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .courseId("C-1").config(config(null, List.of(ReportMetric.APPROVAL_RATE))).build();

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_EXPORT_COURSE_MISMATCH);
    }

    @Test
    @DisplayName("resolve reads a template of the requester and freezes its period")
    void resolve_ownedTemplate_usesTheSavedDefinition() {
        // GIVEN
        periodAndMetricsAvailable();
        when(templateLookup.findOwnedConfig(TEMPLATE_ID, REQUESTER))
                .thenReturn(Optional.of(config("C-1", List.of(ReportMetric.APPROVAL_RATE))));
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .templateId(TEMPLATE_ID).build();

        // WHEN
        ReportConfigDto definition = codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER);

        // THEN
        assertThat(definition.getCourseId()).isEqualTo("C-1");
        assertThat(definition.getMetrics()).containsExactly(ReportMetric.APPROVAL_RATE);
        assertThat(definition.getFrom()).isEqualTo(FIRST_DAY);
        assertThat(definition.getTo()).isEqualTo(LAST_DAY);
    }

    @Test
    @DisplayName("resolve answers 404 for a template that is missing or belongs to someone else")
    void resolve_templateNotOwned_throwsNotFound() {
        // GIVEN
        when(templateLookup.findOwnedConfig(TEMPLATE_ID, REQUESTER)).thenReturn(Optional.empty());
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .templateId(TEMPLATE_ID).build();

        // WHEN
        ResourceNotFoundException thrown = assertThrows(ResourceNotFoundException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_NOT_FOUND);
    }

    @Test
    @DisplayName("resolve answers 422 for a saved template that no longer passes the rules")
    void resolve_staleTemplate_throwsUnprocessable() {
        // GIVEN
        when(templateLookup.findOwnedConfig(TEMPLATE_ID, REQUESTER))
                .thenReturn(Optional.of(config("C-1", List.of())));
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .templateId(TEMPLATE_ID).build();

        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> codec.resolve(ExportType.DYNAMIC_METRICS, request, REQUESTER));

        // THEN
        assertThat(thrown.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_STALE);
        assertThat(thrown.getStatusCode().value()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT.value());
    }

    @Test
    @DisplayName("toColumn keeps the definition by its wire names, with ISO-8601 days")
    void toColumn_definition_usesWireNamesAndIsoDays() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS))
                .groupBy(List.of(ReportDimension.WEEK, ReportDimension.RISK_LEVEL))
                .riskLevels(List.of(RiskLevel.RED)).from(FIRST_DAY).to(LAST_DAY).build();

        // WHEN
        Object column = codec.toColumn(definition);

        // THEN
        assertThat(column).isEqualTo(Map.of(
                "course_id", "C-1",
                "metrics", List.of("APPROVAL_RATE", "ACTIVE_STUDENTS"),
                "group_by", List.of("WEEK", "RISK_LEVEL"),
                "risk_levels", List.of("RED"),
                "from", "2026-10-01",
                "to", "2026-10-28"));
    }

    @Test
    @DisplayName("toColumn leaves the course out for a platform definition")
    void toColumn_platformDefinition_leavesOutTheCourse() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().metrics(List.of(ReportMetric.ACTIVE_STUDENTS))
                .from(FIRST_DAY).to(LAST_DAY).build();

        // WHEN
        Object column = codec.toColumn(definition);

        // THEN
        assertThat(column).isEqualTo(Map.of(
                "metrics", List.of("ACTIVE_STUDENTS"),
                "group_by", List.of(),
                "risk_levels", List.of(),
                "from", "2026-10-01",
                "to", "2026-10-28"));
    }

    @Test
    @DisplayName("toColumn without a definition leaves the column empty")
    void toColumn_null_returnsNull() {
        // GIVEN / WHEN / THEN
        assertNull(codec.toColumn(null));
    }

    @Test
    @DisplayName("toDefinition reads back what toColumn stored")
    void toDefinition_columnOfToColumn_roundTrips() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE))
                .groupBy(List.of(ReportDimension.WEEK, ReportDimension.COURSE))
                .riskLevels(List.of(RiskLevel.YELLOW, RiskLevel.RED)).from(FIRST_DAY).to(LAST_DAY).build();

        // WHEN
        ReportConfigDto read = codec.toDefinition(codec.toColumn(definition));

        // THEN
        assertThat(read.getCourseId()).isEqualTo("C-1");
        assertThat(read.getMetrics()).containsExactly(ReportMetric.APPROVAL_RATE);
        assertThat(read.getGroupBy()).containsExactly(ReportDimension.WEEK, ReportDimension.COURSE);
        assertThat(read.getRiskLevels()).containsExactly(RiskLevel.YELLOW, RiskLevel.RED);
        assertThat(read.getFrom()).isEqualTo(FIRST_DAY);
        assertThat(read.getTo()).isEqualTo(LAST_DAY);
    }

    @Test
    @DisplayName("toDefinition reads the JSON a job column holds, without course or risk levels")
    void toDefinition_jsonColumn_readsPlatformDefinition() throws Exception {
        // GIVEN
        Object column = new ObjectMapper().readValue(
                "{\"metrics\":[\"ACTIVE_STUDENTS\"],\"group_by\":[],\"from\":\"2026-10-01\",\"to\":\"2026-10-28\"}",
                Object.class);

        // WHEN
        ReportConfigDto read = codec.toDefinition(column);

        // THEN
        assertNull(read.getCourseId());
        assertThat(read.getMetrics()).containsExactly(ReportMetric.ACTIVE_STUDENTS);
        assertThat(read.getGroupBy()).isEmpty();
        assertThat(read.getRiskLevels()).isEmpty();
        assertThat(read.getFrom()).isEqualTo(FIRST_DAY);
        assertThat(read.getTo()).isEqualTo(LAST_DAY);
    }

    @Test
    @DisplayName("toDefinition fails when the job has no definition")
    void toDefinition_null_throwsIllegalState() {
        // GIVEN / WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> codec.toDefinition(null));

        // THEN
        assertThat(thrown.getMessage()).contains("no report definition");
    }
}
