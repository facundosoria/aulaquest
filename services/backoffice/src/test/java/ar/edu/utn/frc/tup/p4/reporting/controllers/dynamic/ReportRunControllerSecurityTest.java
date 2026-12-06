package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the endpoint through the real Gateway filter, SecurityConfig, ErrorApi
 * handlers and the JSON mapper of the application (H2 context, no Docker), as
 * AuthorizationMatrixIntegrationTest does; only the service is mocked.
 */
@Tag("security")
@SpringBootTest(properties = "app.api.private-path=/api/backoffice")
class ReportRunControllerSecurityTest {

    private static final String URL = "/api/backoffice/reports/run";

    /** Gateway prefix of the reporting endpoints, served as an alias. */
    private static final String ALIAS_URL = "/api/reports/run";

    private static final String BODY = "{\"config\": {\"course_id\": \"c-101\", \"metrics\": [\"ACTIVE_STUDENTS\"]},"
            + " \"page\": 0, \"size\": 50}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private ReportRunService reportRunService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", "839ebd60-e192-525e-bbe0-246d3034e8c2")
                .header("X-User-Roles", role);
    }

    private static MockHttpServletRequestBuilder runRequest() {
        return post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY);
    }

    private static ReportRunResponseDto sampleResponse() {
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        values.put(ReportMetric.APPROVAL_RATE, new BigDecimal("71.43"));
        values.put(ReportMetric.FAILURE_RATE, new BigDecimal("28.50"));
        values.put(ReportMetric.ACTIVE_STUDENTS, BigDecimal.valueOf(12));
        values.put(ReportMetric.AVG_RESOLUTION_TIME, null);
        DataFreshnessDto freshness = DataFreshnessDto.builder()
                .asOf(OffsetDateTime.parse("2026-10-02T14:03:00Z")).stale(false).thresholdMinutes(15)
                .sources(List.of(SourceFreshnessDto.builder().sourceTeam("T03").status(FreshnessStatus.FRESH)
                        .minutesSinceLastEvent(4L).build()))
                .build();
        return ReportRunResponseDto.builder()
                .metrics(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.FAILURE_RATE, ReportMetric.ACTIVE_STUDENTS,
                        ReportMetric.AVG_RESOLUTION_TIME))
                .groupBy(List.of(ReportDimension.WEEK))
                .rows(List.of(ReportRowDto.builder().dimensions(Map.of(ReportDimension.WEEK, "2026-08-31"))
                        .values(values).build()))
                .unavailableMetrics(List.of(ReportMetric.PROMOTION_RATE))
                .page(0).size(50).totalElements(1L).freshness(freshness)
                .build();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "PROFESSOR", "GESTOR"})
    @DisplayName("POST /reports/run - report roles pass the role check and reach the service")
    void run_allowedRole_returns200(String role) throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(new ReportRunResponseDto());

        // WHEN
        ResultActions result = mockMvc.perform(asUser(runRequest(), role));

        // THEN
        result.andExpect(status().isOk());
        verify(reportRunService).run(any());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"STUDENT"})
    @DisplayName("POST /reports/run - STUDENT is denied with 403 ErrorApi")
    void run_otherRole_returns403(String role) throws Exception {
        // WHEN
        ResultActions result = mockMvc.perform(asUser(runRequest(), role));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
        verifyNoInteractions(reportRunService);
    }

    @Test
    @DisplayName("POST /reports/run - service token with role MS: 403, reports are for people")
    void run_serviceToken_returns403() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runRequest().header("X-Principal-Type", "service")
                .header("X-Service-Id", "challenge-service").header("X-Service-Scopes", "MS,READ_PARAMS");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(reportRunService);
    }

    @Test
    @DisplayName("POST /reports/run - no Gateway identity: 401 ErrorApi, service not called")
    void run_anonymous_returns401() throws Exception {
        // WHEN
        ResultActions result = mockMvc.perform(runRequest());

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").isNotEmpty());
        verifyNoInteractions(reportRunService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "PROFESSOR", "GESTOR"})
    @DisplayName("POST /api/reports/run - the alias of the reporting prefix runs the same report")
    void run_aliasPath_returns200(String role) throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(new ReportRunResponseDto());
        MockHttpServletRequestBuilder request = asUser(post(ALIAS_URL).contentType(MediaType.APPLICATION_JSON)
                .content(BODY), role);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk());
        verify(reportRunService).run(any());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"STUDENT"})
    @DisplayName("POST /api/reports/run - STUDENT is denied by the role check")
    void run_aliasPathOtherRole_returns403(String role) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(post(ALIAS_URL).contentType(MediaType.APPLICATION_JSON)
                .content(BODY), role);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(reportRunService);
    }

    @Test
    @DisplayName("POST /api/reports/run - the alias is not public: no Gateway identity answers 401")
    void run_aliasPathAnonymous_returns401() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = post(ALIAS_URL).contentType(MediaType.APPLICATION_JSON).content(BODY);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(reportRunService);
    }

    @Test
    @DisplayName("POST /reports/run - unknown metric and dimension through the real chain: 400 ErrorApi")
    void run_unknownMetric_returns400() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"config\": {\"metrics\": [\"DROP TABLE\"], \"group_by\": [\"TEACHER\"]},"
                        + " \"page\": 0, \"size\": 50}"), "ADMIN");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(reportRunService);
    }

    // The body goes through the real mapper of Spring MVC (Jackson 3): the
    // request is built with its no-args constructor, so an omitted page or
    // size takes the documented default instead of failing.
    @Test
    @DisplayName("POST /reports/run - body without page and size: 200 with the defaults, page 0 and size 50")
    void run_withoutPageAndSize_usesTheDefaults() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(sampleResponse());
        MockHttpServletRequestBuilder request = asUser(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS\"]}}"), "ADMIN");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk());
        ArgumentCaptor<ReportRunRequestDto> sent = ArgumentCaptor.forClass(ReportRunRequestDto.class);
        verify(reportRunService).run(sent.capture());
        assertEquals(0, sent.getValue().getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, sent.getValue().getSize());
    }

    @Test
    @DisplayName("POST /reports/run - wire format of the application mapper: snake_case, enum names, numbers, nulls")
    void run_response_isSerializedWithTheApplicationMapper() throws Exception {
        // GIVEN
        when(reportRunService.run(any())).thenReturn(sampleResponse());

        // WHEN
        ResultActions result = mockMvc.perform(asUser(runRequest(), "PROFESSOR"));

        // THEN
        String json = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(json.contains("\"metrics\":[\"APPROVAL_RATE\",\"FAILURE_RATE\",\"ACTIVE_STUDENTS\","
                + "\"AVG_RESOLUTION_TIME\"]"), json);
        assertTrue(json.contains("\"group_by\":[\"WEEK\"]"), json);
        assertTrue(json.contains("\"dimensions\":{\"WEEK\":\"2026-08-31\"}"), json);
        assertTrue(json.contains("\"APPROVAL_RATE\":71.43"), json);
        assertTrue(json.contains("\"FAILURE_RATE\":28.50"), json);
        assertTrue(json.contains("\"ACTIVE_STUDENTS\":12"), json);
        assertTrue(json.contains("\"AVG_RESOLUTION_TIME\":null"), json);
        assertTrue(json.contains("\"unavailable_metrics\":[\"PROMOTION_RATE\"]"), json);
        assertTrue(json.contains("\"total_elements\":1"), json);
        assertTrue(json.contains("\"threshold_minutes\":15"), json);
        assertTrue(json.contains("\"source_team\":\"T03\""), json);
        assertTrue(json.contains("\"status\":\"FRESH\""), json);
        assertTrue(json.contains("\"minutes_since_last_event\":4"), json);
        assertTrue(json.contains("\"last_event_at\":null"), json);
        assertTrue(json.contains("\"as_of\":\"2026-10-02T14:03:00Z\""), json);
    }
}
