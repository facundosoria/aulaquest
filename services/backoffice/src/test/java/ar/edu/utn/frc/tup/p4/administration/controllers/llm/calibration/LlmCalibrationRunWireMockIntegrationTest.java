package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the institutional calibration runs facade (HU06, 06-T5,
 * Taiga #4542): a request with the Gateway headers goes through security, the
 * controller, the service and the real T07 client, against the WireMock of
 * {@link T07WireMockIntegrationTestBase}. The bodies follow the T07 code
 * (CalibrationRunResponse, Page and RunDetail of tpi-llm).
 */
class LlmCalibrationRunWireMockIntegrationTest extends T07WireMockIntegrationTestBase {

    private static final String FACADE_RUNS_PATH = "/api/backoffice/llm/golden-set/runs";
    private static final String T07_RUNS_URL = "/api/llm/admin/institutional-calibration/runs";
    private static final String RUN_ID = "9b1e2c3a-0000-4000-8000-000000000030";
    private static final String T07_RUN_URL = T07_RUNS_URL + "/" + RUN_ID;
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    /**
     * One institutional run as T07 answers it (CalibrationRunResponse, snake_case).
     * T07 serializes non_null, so the fields without value are left out.
     */
    private static final String T07_RUN = """
            {"id":"9b1e2c3a-0000-4000-8000-000000000030","stage":"PLATFORM",
             "state":"EXPIRED","progress":100,"rubric_version_id":"r-1","golden_set_version_id":"g-1",
             "model_deployment_id":"d-1","mae_final":4.5,"max_individual_error":9,
             "created_at":"2026-10-06T12:00:00Z","finished_at":"2026-10-06T12:05:00Z",
             "expiration_reason":"TIME_LIMIT_EXCEEDED"}
            """;

    private static MockHttpServletRequestBuilder listAsAdmin() {
        return asAdmin(MockMvcRequestBuilders.get(FACADE_RUNS_PATH));
    }

    private static MockHttpServletRequestBuilder startAsAdmin() {
        return asAdmin(MockMvcRequestBuilders.post(FACADE_RUNS_PATH));
    }

    @Test
    @DisplayName("The ADMIN gets the runs of the T07 page in the page envelope, with every snake_case field")
    void listRuns_t07AnswersItemsPage_returnsTheRunsUnchanged() throws Exception {
        // GIVEN
        GATEWAY.stubFor(get(urlEqualTo(T07_RUNS_URL + "?limit=10&offset=0")).willReturn(okJson(
                "{\"items\":[" + T07_RUN + "],\"total\":1,\"limit\":10,\"offset\":0}")));

        // WHEN / THEN
        mockMvc.perform(listAsAdmin())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(RUN_ID))
                .andExpect(jsonPath("$.content[0].stage").value("PLATFORM"))
                .andExpect(jsonPath("$.content[0].state").value("EXPIRED"))
                .andExpect(jsonPath("$.content[0].model_deployment_id").value("d-1"))
                .andExpect(jsonPath("$.content[0].mae_final").value(4.5))
                .andExpect(jsonPath("$.content[0].max_individual_error").value(9))
                .andExpect(jsonPath("$.content[0].expiration_reason").value("TIME_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("T07 is asked for just the requested page through limit and offset, and its total is passed on")
    void listRuns_pageAndSize_asksT07ForThatPage() throws Exception {
        // GIVEN T07 answers the second page of two runs out of three
        GATEWAY.stubFor(get(urlEqualTo(T07_RUNS_URL + "?limit=2&offset=2")).willReturn(okJson(
                "{\"items\":[" + T07_RUN + "],\"total\":3,\"limit\":2,\"offset\":2}")));

        // WHEN / THEN
        mockMvc.perform(asAdmin(MockMvcRequestBuilders.get(FACADE_RUNS_PATH).param("page", "1").param("size", "2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2));
        GATEWAY.verify(1, getRequestedFor(urlEqualTo(T07_RUNS_URL + "?limit=2&offset=2")));
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    @DisplayName("The call to T07 carries the service token issued for llm-service with the institutional scope")
    void listRuns_anyCall_requestsAndSendsTheServiceToken() throws Exception {
        // GIVEN
        GATEWAY.stubFor(get(urlEqualTo(T07_RUNS_URL + "?limit=10&offset=0"))
                .willReturn(okJson("{\"items\":[],\"total\":0,\"limit\":10,\"offset\":0}")));

        // WHEN
        mockMvc.perform(listAsAdmin()).andExpect(status().isOk());

        // THEN
        GATEWAY.verify(postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.audience", equalTo("llm-service")))
                .withRequestBody(matchingJsonPath("$.grant_type", equalTo("client_credentials")))
                .withRequestBody(matchingJsonPath("$.client_id", equalTo("backoffice-service")))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(INSTITUTIONAL_SCOPE))));
        GATEWAY.verify(getRequestedFor(urlEqualTo(T07_RUNS_URL + "?limit=10&offset=0"))
                .withHeader("Authorization", equalTo("Bearer " + SERVICE_TOKEN)));
    }

    @Test
    @DisplayName("Starting a run forwards the Idempotency-Key and the X-Request-Id of the ADMIN and answers 202")
    void startRun_withIdempotencyKey_forwardsItAndReturns202() throws Exception {
        // GIVEN
        String key = "7c1f0c5e-3a55-4d0f-9d2b-6f1f8f0f2a10";
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json").withBody(T07_RUN)));

        // WHEN
        mockMvc.perform(startAsAdmin().header(IDEMPOTENCY_HEADER, key).header("X-Request-Id", "req-it-4542"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(RUN_ID))
                .andExpect(jsonPath("$.state").value("EXPIRED"));

        // THEN
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(T07_RUNS_URL))
                .withHeader(IDEMPOTENCY_HEADER, equalTo(key))
                .withHeader("X-Request-Id", equalTo("req-it-4542")));
    }

    @Test
    @DisplayName("Starting a run without an Idempotency-Key, as the screen does, sends T07 a generated UUID")
    void startRun_withoutIdempotencyKey_sendsAGeneratedUuid() throws Exception {
        // GIVEN
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(202)));

        // WHEN
        mockMvc.perform(startAsAdmin()).andExpect(status().isAccepted());

        // THEN
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(T07_RUNS_URL))
                .withHeader(IDEMPOTENCY_HEADER, matching(UUID_PATTERN)));
    }

    @Test
    @DisplayName("An unavailable T07 answers 503 to a start without retrying it")
    void startRun_t07Unavailable_returns503WithoutRetry() throws Exception {
        // GIVEN
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(503)));

        // WHEN
        mockMvc.perform(startAsAdmin())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));

        // THEN
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(T07_RUNS_URL)));
    }

    @Test
    @DisplayName("A start without institutional profile, a 409 of T07, reaches the ADMIN as 409 in the ErrorApi shape")
    void startRun_t07AnswersConflict_returns409ErrorApi() throws Exception {
        // GIVEN T07 answers its IllegalStateException handler: 409 without an error code
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(409)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"status\":409,"
                        + "\"detail\":\"Configure el perfil institucional antes de calibrar\"}")));

        // WHEN
        mockMvc.perform(startAsAdmin())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.error").exists())
                .andExpect(jsonPath("$.message").exists());

        // THEN
        GATEWAY.verify(1, postRequestedFor(urlEqualTo(T07_RUNS_URL)));
    }

    @Test
    @DisplayName("A 403 of T07 on a start is a Backoffice credential problem: 502 in the ErrorApi shape")
    void startRun_t07Answers403_returns502ErrorApi() throws Exception {
        // GIVEN
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL)).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"status\":403,\"error\":\"forbidden\"}")));

        // WHEN / THEN
        mockMvc.perform(startAsAdmin())
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502));
    }

    @Test
    @DisplayName("The ADMIN gets the run detail of T07 unchanged: the run and its errors by dimension")
    void getRun_t07AnswersDetail_returnsRunAndDimensionErrorsUnchanged() throws Exception {
        // GIVEN T07 answers its RunDetail: the run nested under run, the errors keyed by dimension
        GATEWAY.stubFor(get(urlEqualTo(T07_RUN_URL)).willReturn(okJson(
                "{\"run\":" + T07_RUN + ",\"dimension_errors\":{\"CORRECTNESS\":4.3,\"CLARITY\":2.0}}")));

        // WHEN / THEN
        mockMvc.perform(asAdmin(MockMvcRequestBuilders.get(FACADE_RUNS_PATH + "/" + RUN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.id").value(RUN_ID))
                .andExpect(jsonPath("$.run.state").value("EXPIRED"))
                .andExpect(jsonPath("$.dimension_errors.CORRECTNESS").value(4.3))
                .andExpect(jsonPath("$.dimension_errors.CLARITY").value(2.0));
    }

    @Test
    @DisplayName("A run id that is not a UUID is rejected with 400 before any call to T07")
    void getRun_idNotAUuid_returns400WithoutCallingT07() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asAdmin(MockMvcRequestBuilders.get(FACADE_RUNS_PATH + "/not-a-uuid"));

        // WHEN
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // THEN
        assertT07NeverCalled();
    }

    @Test
    @DisplayName("A PROFESSOR cannot start a run: 403 before any call to T07")
    void startRun_professor_returns403WithoutCallingT07() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder professor = asProfessor(MockMvcRequestBuilders.post(FACADE_RUNS_PATH));

        // WHEN
        mockMvc.perform(professor).andExpect(status().isForbidden());

        // THEN
        assertT07NeverCalled();
    }

    @Test
    @DisplayName("A request without Gateway identity is rejected with 401 before any call to T07")
    void listRuns_withoutIdentity_returns401WithoutCallingT07() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder anonymous = MockMvcRequestBuilders.get(FACADE_RUNS_PATH);

        // WHEN
        mockMvc.perform(anonymous).andExpect(status().isUnauthorized());

        // THEN
        assertT07NeverCalled();
    }
}
