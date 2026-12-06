package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDateTime;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the calibration status of the active evaluator model
 * (HU07, 07-T4, Taiga #4548): a request with the Gateway headers goes through
 * security, the controller, the service, the real T07 client and the real
 * parameters registry, against the WireMock of
 * {@link T07WireMockIntegrationTestBase}. The T07 bodies follow its code
 * (DeploymentResponse and the Page of CalibrationRunResponse of tpi-llm) and
 * its {@code non_null} serialization: a field without value is left out, never
 * sent as null. PAR-14 is read from the H2 registry through JsonValueConverter.
 */
class LlmActiveCalibrationWireMockIntegrationTest extends T07WireMockIntegrationTestBase {

    private static final String FACADE_PATH = "/api/backoffice/llm/models/active/calibration";
    private static final String T07_ACTIVE_MODEL_URL = "/api/llm/admin/evaluator-models/active";
    private static final String T07_RUNS_URL = "/api/llm/admin/institutional-calibration/runs";
    private static final String TOLERANCE_KEY = "PAR-14";
    private static final String ACTIVE_DEPLOYMENT = "5f0c2d1e-0000-4000-8000-000000000001";
    private static final String OTHER_DEPLOYMENT = "5f0c2d1e-0000-4000-8000-000000000002";

    /** The active evaluator model as T07 answers it (DeploymentResponse, snake_case, nulls left out). */
    private static final String T07_ACTIVE_MODEL = """
            {"id":"5f0c2d1e-0000-4000-8000-000000000001","credential_id":"c-1","provider_key":"anthropic",
             "credential_name":"main","model_id":"claude-sonnet","state":"ACTIVE",
             "created_at":"2026-10-01T10:00:00Z","capabilities":{}}
            """;

    @Autowired
    private GlobalParameterRepository globalParameterRepository;

    @BeforeEach
    void seedTolerance() {
        saveTolerance(Map.of("average", 5, "dimension", 10));
    }

    @AfterEach
    void removeTolerance() {
        globalParameterRepository.findByParamKey(TOLERANCE_KEY).ifPresent(globalParameterRepository::delete);
    }

    /**
     * Stores PAR-14 in the H2 registry (Flyway does not run on H2), updating
     * the row when it is already there.
     *
     * @param value the PAR-14 value as it is stored in the registry
     */
    private void saveTolerance(Map<String, Object> value) {
        GlobalParameter tolerance = globalParameterRepository.findByParamKey(TOLERANCE_KEY)
                .orElseGet(() -> GlobalParameter.builder()
                        .paramKey(TOLERANCE_KEY)
                        .name("Calibration tolerance")
                        .status("CONFIRMED")
                        .valueType("OBJECT")
                        .updatedBy("it-4548")
                        .build());
        tolerance.setValue(value);
        tolerance.setUpdatedAt(LocalDateTime.now());
        globalParameterRepository.saveAndFlush(tolerance);
    }

    /**
     * Builds one finished institutional run as T07 answers it
     * (CalibrationRunResponse), with only the fields it would send.
     *
     * @param id           run id
     * @param deploymentId deployment the run was executed against
     * @param state        state of T07
     * @param fields       the extra fields of the run (measures, failure, expiration)
     * @return the run as JSON
     */
    private static String run(String id, String deploymentId, String state, String fields) {
        return "{\"id\":\"" + id + "\",\"stage\":\"PLATFORM\",\"state\":\"" + state + "\","
                + "\"progress\":100,\"model_deployment_id\":\"" + deploymentId + "\"," + fields + ","
                + "\"created_at\":\"2026-10-06T12:00:00Z\",\"finished_at\":\"2026-10-06T12:05:00Z\"}";
    }

    private static String measured(double maeFinal, int maxIndividualError) {
        return "\"mae_final\":" + maeFinal + ",\"max_individual_error\":" + maxIndividualError;
    }

    private static void t07Answers(String activeModel, String... runs) {
        GATEWAY.stubFor(get(urlEqualTo(T07_ACTIVE_MODEL_URL)).willReturn(okJson(activeModel)));
        GATEWAY.stubFor(get(urlEqualTo(T07_RUNS_URL))
                .willReturn(okJson("{\"items\":[" + String.join(",", runs) + "]}")));
    }

    private ResultActions getCalibrationAsAdmin() throws Exception {
        return mockMvc.perform(asAdmin(MockMvcRequestBuilders.get(FACADE_PATH))
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString()));
    }

    @Test
    @DisplayName("The ADMIN gets the active model, its latest run and the PAR-14 of the registry in snake_case")
    void getActiveModelCalibration_activeModelWithRuns_returnsModelLatestRunAndTolerance() throws Exception {
        // GIVEN T07 lists the newest run first; the second one is older
        t07Answers(T07_ACTIVE_MODEL,
                run("run-new", ACTIVE_DEPLOYMENT, "PASSED", measured(3.25, 8)),
                run("run-old", ACTIVE_DEPLOYMENT, "FAILED", measured(6.5, 12)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.model_id").value("claude-sonnet"))
                .andExpect(jsonPath("$.run.run_id").value("run-new"))
                .andExpect(jsonPath("$.run.state").value("PASSED"))
                .andExpect(jsonPath("$.run.mae_final").value(3.25))
                .andExpect(jsonPath("$.run.max_individual_error").value(8))
                .andExpect(jsonPath("$.run.finished_at").value("2026-10-06T12:05:00Z"))
                .andExpect(jsonPath("$.tolerance.average").value(5))
                .andExpect(jsonPath("$.tolerance.dimension").value(10));
    }

    @Test
    @DisplayName("Runs of other models are ignored, even when they are newer")
    void getActiveModelCalibration_newerRunOfAnotherModel_returnsTheRunOfTheActiveModel() throws Exception {
        // GIVEN the newest run belongs to the calibration target and is still running, so it has no measures
        t07Answers(T07_ACTIVE_MODEL,
                "{\"id\":\"run-candidate\",\"stage\":\"PLATFORM\",\"state\":\"RUNNING\",\"progress\":40,"
                        + "\"model_deployment_id\":\"" + OTHER_DEPLOYMENT + "\",\"created_at\":\"2026-10-06T13:00:00Z\"}",
                run("run-active", ACTIVE_DEPLOYMENT, "PASSED", measured(2.0, 4)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.run.run_id").value("run-active"))
                .andExpect(jsonPath("$.run.state").value("PASSED"));
    }

    @Test
    @DisplayName("An active model that never ran a calibration has a null run and still the tolerance")
    void getActiveModelCalibration_activeModelNeverCalibrated_returnsNullRun() throws Exception {
        // GIVEN
        t07Answers(T07_ACTIVE_MODEL, run("run-candidate", OTHER_DEPLOYMENT, "PASSED", measured(1.0, 2)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.model_id").value("claude-sonnet"))
                .andExpect(jsonPath("$.run").value(nullValue()))
                .andExpect(jsonPath("$.tolerance.average").value(5));
    }

    @ParameterizedTest(name = "T07 body \"{0}\"")
    @ValueSource(strings = {"", "null"})
    @DisplayName("Without an active model the answer is 204 and the runs are not read")
    void getActiveModelCalibration_noActiveModel_returns204WithoutReadingTheRuns(String body) throws Exception {
        // GIVEN T07 answers ResponseEntity.ok(null): Spring writes no body; a literal JSON null reads the same
        GATEWAY.stubFor(get(urlEqualTo(T07_ACTIVE_MODEL_URL)).willReturn(body.isEmpty() ? ok() : okJson(body)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isNoContent())
                .andExpect(content().string(""));
        GATEWAY.verify(0, getRequestedFor(urlEqualTo(T07_RUNS_URL)));
    }

    @Test
    @DisplayName("A latest run that EXPIRED is relayed as T07 sent it, with its measures")
    void getActiveModelCalibration_latestRunExpired_isRelayedWithItsMeasures() throws Exception {
        // GIVEN the newest run passed and then expired; an older one passed and is still valid
        t07Answers(T07_ACTIVE_MODEL,
                run("run-expired", ACTIVE_DEPLOYMENT, "EXPIRED",
                        measured(3.0, 7) + ",\"expiration_reason\":\"TIME_LIMIT_EXCEEDED\""),
                run("run-passed", ACTIVE_DEPLOYMENT, "PASSED", measured(2.5, 6)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.run.run_id").value("run-expired"))
                .andExpect(jsonPath("$.run.state").value("EXPIRED"))
                .andExpect(jsonPath("$.run.mae_final").value(3.0))
                .andExpect(jsonPath("$.run.max_individual_error").value(7));
    }

    @Test
    @DisplayName("A technical FAILED, without measures, is relayed as T07 sent it, never recomputed")
    void getActiveModelCalibration_technicalFailure_isRelayedWithoutMeasures() throws Exception {
        // GIVEN the latest run could not measure: T07 sends failure_code and leaves the measures out
        t07Answers(T07_ACTIVE_MODEL,
                run("run-failed", ACTIVE_DEPLOYMENT, "FAILED", "\"failure_code\":\"PROVIDER_UNAVAILABLE\""),
                run("run-passed", ACTIVE_DEPLOYMENT, "PASSED", measured(3.0, 7)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.run.run_id").value("run-failed"))
                .andExpect(jsonPath("$.run.state").value("FAILED"))
                .andExpect(jsonPath("$.run.mae_final").value(nullValue()))
                .andExpect(jsonPath("$.run.max_individual_error").value(nullValue()));
    }

    @Test
    @DisplayName("A new PAR-14 shows up at once, and the state of T07 is not recomputed against it")
    void getActiveModelCalibration_toleranceChanged_returnsTheNewToleranceAndTheSameState() throws Exception {
        // GIVEN a PASSED run with a mean error above the new average
        saveTolerance(Map.of("average", 2, "dimension", 6));
        t07Answers(T07_ACTIVE_MODEL, run("run-new", ACTIVE_DEPLOYMENT, "PASSED", measured(3.25, 8)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.tolerance.average").value(2))
                .andExpect(jsonPath("$.tolerance.dimension").value(6))
                .andExpect(jsonPath("$.run.state").value("PASSED"));
    }

    @Test
    @DisplayName("Without PAR-14 in the registry the answer is 500 in the ErrorApi shape")
    void getActiveModelCalibration_toleranceMissing_returns500ErrorApi() throws Exception {
        // GIVEN
        removeTolerance();
        t07Answers(T07_ACTIVE_MODEL, run("run-new", ACTIVE_DEPLOYMENT, "PASSED", measured(3.25, 8)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @DisplayName("A PAR-14 still in the old seed shape (promedio) is a 500, never an empty tolerance")
    void getActiveModelCalibration_toleranceInTheOldShape_returns500ErrorApi() throws Exception {
        // GIVEN the value V2 seeded before V24 renamed promedio to average, read through JsonValueConverter
        saveTolerance(Map.of("promedio", 5, "dimension", 10));
        t07Answers(T07_ACTIVE_MODEL, run("run-new", ACTIVE_DEPLOYMENT, "PASSED", measured(3.25, 8)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    @DisplayName("Each route gets the token of its own scope: golden-set for the model, institutional for the runs")
    void getActiveModelCalibration_anyCall_sendsEachRouteTheTokenOfItsScope() throws Exception {
        // GIVEN a fresh context, so both tokens are requested, and one token per scope
        GATEWAY.stubFor(post(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(GOLDEN_SET_SCOPE)))
                .willReturn(okJson("{\"access_token\":\"token-golden\",\"expires_in\":600}")));
        GATEWAY.stubFor(post(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(INSTITUTIONAL_SCOPE)))
                .willReturn(okJson("{\"access_token\":\"token-institutional\",\"expires_in\":600}")));
        t07Answers(T07_ACTIVE_MODEL, run("run-new", ACTIVE_DEPLOYMENT, "PASSED", measured(3.25, 8)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isOk());
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(GOLDEN_SET_SCOPE))));
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(INSTITUTIONAL_SCOPE))));
        GATEWAY.verify(1, getRequestedFor(urlEqualTo(T07_ACTIVE_MODEL_URL))
                .withHeader("Authorization", equalTo("Bearer token-golden")));
        GATEWAY.verify(1, getRequestedFor(urlEqualTo(T07_RUNS_URL))
                .withHeader("Authorization", equalTo("Bearer token-institutional")));
    }

    @Test
    @DisplayName("An unavailable T07 answers 503 in the ErrorApi shape after the read is retried once")
    void getActiveModelCalibration_t07Unavailable_retriesTheReadAndReturns503ErrorApi() throws Exception {
        // GIVEN
        GATEWAY.stubFor(get(urlEqualTo(T07_ACTIVE_MODEL_URL)).willReturn(aResponse().withStatus(503)));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
        GATEWAY.verify(2, getRequestedFor(urlEqualTo(T07_ACTIVE_MODEL_URL)));
    }

    @Test
    @DisplayName("A 403 of T07 while listing the runs is a Backoffice credential problem: 502 in ErrorApi")
    void getActiveModelCalibration_t07RefusesTheRuns_returns502ErrorApi() throws Exception {
        // GIVEN the model is read, but the runs route refuses the institutional token
        GATEWAY.stubFor(get(urlEqualTo(T07_ACTIVE_MODEL_URL)).willReturn(okJson(T07_ACTIVE_MODEL)));
        GATEWAY.stubFor(get(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"status\":403,\"error\":\"forbidden\"}")));

        // WHEN
        ResultActions result = getCalibrationAsAdmin();

        // THEN
        result.andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502));
    }

    @Test
    @DisplayName("A PROFESSOR is rejected with 403 before any call to T07")
    void getActiveModelCalibration_professor_returns403WithoutCallingT07() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder professor = asProfessor(MockMvcRequestBuilders.get(FACADE_PATH));

        // WHEN
        ResultActions result = mockMvc.perform(professor);

        // THEN
        result.andExpect(status().isForbidden());
        assertT07NeverCalled();
    }

    @Test
    @DisplayName("A request without Gateway identity is rejected with 401 before any call to T07")
    void getActiveModelCalibration_withoutIdentity_returns401WithoutCallingT07() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder anonymous = MockMvcRequestBuilders.get(FACADE_PATH);

        // WHEN
        ResultActions result = mockMvc.perform(anonymous);

        // THEN
        result.andExpect(status().isUnauthorized());
        assertT07NeverCalled();
    }
}
