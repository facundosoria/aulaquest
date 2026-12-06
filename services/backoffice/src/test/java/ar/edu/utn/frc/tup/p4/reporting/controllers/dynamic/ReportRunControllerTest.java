package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportRunService;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReportRunControllerTest {

    private static final String URL = "/api/backoffice/reports/run";

    /** Message the global handler gives to a body Jackson cannot read. */
    private static final String MALFORMED = "The request body is missing or malformed";

    @Mock
    private ReportRunService reportRunService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ReportRunController(reportRunService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private ResultActions run(String body) throws Exception {
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body)
                .accept(MediaType.APPLICATION_JSON));
    }

    private ReportRunRequestDto requestSentToTheService() {
        ArgumentCaptor<ReportRunRequestDto> request = ArgumentCaptor.forClass(ReportRunRequestDto.class);
        verify(reportRunService).run(request.capture());
        return request.getValue();
    }

    @Test
    @DisplayName("POST /reports/run - inline config: binds every snake_case field and answers 200")
    void run_inlineConfig_bindsTheRequestAndReturns200() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(ReportRunResponseDto.builder().page(2).size(10).build());
        String body = """
                {"config": {"course_id": "c-101", "metrics": ["APPROVAL_RATE", "ACTIVE_STUDENTS"],
                            "group_by": ["WEEK"], "risk_levels": ["RED"],
                            "from": "2026-09-01", "to": "2026-09-30"},
                 "page": 2, "size": 10}
                """;

        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.page").value(2));
        ReportRunRequestDto request = requestSentToTheService();
        assertNull(request.getTemplateId());
        assertEquals("c-101", request.getConfig().getCourseId());
        assertEquals(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS),
                request.getConfig().getMetrics());
        assertEquals(List.of(ReportDimension.WEEK), request.getConfig().getGroupBy());
        assertEquals(List.of(RiskLevel.RED), request.getConfig().getRiskLevels());
        assertEquals(LocalDate.of(2026, 9, 1), request.getConfig().getFrom());
        assertEquals(LocalDate.of(2026, 9, 30), request.getConfig().getTo());
        assertEquals(2, request.getPage());
        assertEquals(10, request.getSize());
    }

    @Test
    @DisplayName("POST /reports/run - template: the id reaches the service without a config")
    void run_template_bindsTheTemplateId() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(new ReportRunResponseDto());

        // WHEN
        ResultActions result = run("{\"template_id\": 42, \"page\": 0, \"size\": 50}");

        // THEN
        result.andExpect(status().isOk());
        ReportRunRequestDto request = requestSentToTheService();
        assertEquals(42L, request.getTemplateId());
        assertNull(request.getConfig());
    }

    @Test
    @DisplayName("POST /reports/run - the sort, the dimension filters and the ranges reach the service")
    void run_sortAndFilters_bindTheRequest() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(new ReportRunResponseDto());
        String body = """
                {"config": {"course_id": "c-101", "metrics": ["FAILURE_RATE", "ACTIVE_STUDENTS"],
                            "group_by": ["CHALLENGE"]},
                 "sort": ["FAILURE_RATE,desc", "CHALLENGE"],
                 "include": [{"dimension": "CHALLENGE", "values": ["ch-1", "ch-2"]}],
                 "exclude": [{"dimension": "CHALLENGE", "values": ["UNKNOWN"]}],
                 "ranges": [{"metric": "FAILURE_RATE", "min": 0, "min_exclusive": true},
                            {"metric": "ACTIVE_STUDENTS", "min": 5, "max": 100}],
                 "page": 0, "size": 10}
                """;

        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isOk());
        ReportRunRequestDto request = requestSentToTheService();
        assertEquals(List.of("FAILURE_RATE,desc", "CHALLENGE"), request.getSort());
        assertEquals(ReportDimension.CHALLENGE, request.getInclude().get(0).getDimension());
        assertEquals(List.of("ch-1", "ch-2"), request.getInclude().get(0).getValues());
        assertEquals(List.of("UNKNOWN"), request.getExclude().get(0).getValues());
        assertEquals(ReportMetric.FAILURE_RATE, request.getRanges().get(0).getMetric());
        assertEquals(true, request.getRanges().get(0).getMinExclusive());
        assertNull(request.getRanges().get(1).getMinExclusive());
        assertEquals(0, request.getRanges().get(1).getMax().compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    @DisplayName("POST /reports/run - include_any and order reach the service by their wire names")
    void run_includeAnyAndOrder_bindTheRequest() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(new ReportRunResponseDto());
        String body = """
                {"config": {"metrics": ["ACTIVE_STUDENTS"], "group_by": ["COURSE", "WEEK"]},
                 "include_any": [{"dimension": "COURSE", "values": ["c-1"]},
                                 {"dimension": "WEEK", "values": []}],
                 "order": {"dimension": "COURSE", "values": ["c-2", "c-1"]}}
                """;

        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isOk());
        ReportRunRequestDto request = requestSentToTheService();
        assertEquals(2, request.getIncludeAny().size());
        assertEquals(ReportDimension.COURSE, request.getIncludeAny().get(0).getDimension());
        assertEquals(List.of("c-1"), request.getIncludeAny().get(0).getValues());
        assertEquals(List.of(), request.getIncludeAny().get(1).getValues());
        assertEquals(ReportDimension.COURSE, request.getOrder().getDimension());
        assertEquals(List.of("c-2", "c-1"), request.getOrder().getValues());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"sort\": [\"ACTIVE_STUDENTS,up\"]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"sort\": [\"a\", \"b\", \"c\", \"d\", \"e\", \"f\"]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"include\": [{\"dimension\": \"WEEK\", \"values\": [\" \"]}]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"exclude\": [{\"values\": [\"x\"]}]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"ranges\": [{\"min\": 1}]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"sort\": [null]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"include\": [null]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"include_any\": [null]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"exclude\": [null]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"ranges\": [null]}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"include_any\": [{\"dimension\": \"WEEK\"}]}"
    })
    @DisplayName("POST /reports/run - a sort or a filter that breaks its rules: 400, service not called")
    void run_invalidSortOrFilter_returns400(String body) throws Exception {
        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(reportRunService);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"page\": 0, \"size\": 50}",
        "{\"template_id\": 1, \"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": []}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"course_id\": \"c-101\"}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": -1, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": 0, \"size\": 0}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": 0, \"size\": 1001}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"from\": \"2026-09-30\", \"to\": \"2026-09-01\"},"
                + " \"page\": 0, \"size\": 50}"
    })
    @DisplayName("POST /reports/run - body that breaks the request rules: 400 ErrorApi, service not called")
    void run_invalidBody_returns400(String body) throws Exception {
        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value(not(MALFORMED)))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
        verifyNoInteractions(reportRunService);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"config\": {\"metrics\": [\"SALARY_OF_TEACHER\"]}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"group_by\": [\"TEACHER\"]}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"group_by\": [\"STUDENT\"]}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"risk_levels\": [\"PURPLE\"]}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"from\": \"01/09/2026\"}, \"page\": 0, \"size\": 50}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": \"first\", \"size\": 50}",
        "{\"config\": "
    })
    @DisplayName("POST /reports/run - value outside the allow-list or malformed JSON: 400 ErrorApi")
    void run_unknownEnumOrMalformedJson_returns400(String body) throws Exception {
        // WHEN
        ResultActions result = run(body);

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(MALFORMED));
        verifyNoInteractions(reportRunService);
    }

    @Test
    @DisplayName("POST /reports/run - combination the engine rejects: 400 with its message")
    void run_invalidDefinition_returns400() throws Exception {
        // GIVEN
        when(reportRunService.run(any()))
                .thenThrow(new InvalidReportDefinitionException("Metric RISK_DISTRIBUTION requires grouping by RISK_LEVEL"));

        // WHEN
        ResultActions result = run("{\"config\": {\"metrics\": [\"RISK_DISTRIBUTION\"]}, \"page\": 0, \"size\": 50}");

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Metric RISK_DISTRIBUTION requires grouping by RISK_LEVEL"));
    }

    @Test
    @DisplayName("POST /reports/run - scope denied by the service: 403 ErrorApi without details")
    void run_scopeDenied_returns403() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenThrow(new AccessDeniedException("course c-999 is not yours"));

        // WHEN
        ResultActions result = run("{\"config\": {\"course_id\": \"c-999\", \"metrics\": [\"ACTIVE_STUDENTS\"]}, \"page\": 0, \"size\": 50}");

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied: insufficient permissions"));
    }

    @Test
    @DisplayName("POST /reports/run - template not found: 404 ErrorApi")
    void run_templateNotFound_returns404() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenThrow(new ResourceNotFoundException("Report template 42 was not found"));

        // WHEN
        ResultActions result = run("{\"template_id\": 42, \"page\": 0, \"size\": 50}");

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Report template 42 was not found"));
    }

    @Test
    @DisplayName("POST /reports/run - period over the maximum: 422 ErrorApi")
    void run_periodTooLong_returns422() throws Exception {
        // GIVEN
        when(reportRunService.run(any()))
                .thenThrow(new BusinessRuleViolationException("The period covers 273 days and the maximum is 180"));

        // WHEN
        ResultActions result = run("{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"], \"from\": \"2026-01-01\"}, \"page\": 0, \"size\": 50}");

        // THEN
        result.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value("The period covers 273 days and the maximum is 180"));
    }
}
