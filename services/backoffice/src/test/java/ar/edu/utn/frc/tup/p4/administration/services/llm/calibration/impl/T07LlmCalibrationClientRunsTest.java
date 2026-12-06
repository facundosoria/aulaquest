package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient.RunsPage;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07RestClientFactory;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests of the calibration runs of the real {@link T07LlmCalibrationClient}
 * against a WireMock Gateway (T07 contract, institutional calibration): the
 * runs are passed on as T07 sends them, the start is a POST without a body
 * that is never retried, and upstream failures map to
 * {@link LlmCalibrationException}. The profile lives in
 * {@link T07LlmCalibrationClientTest}.
 */
@Tag("unit")
class T07LlmCalibrationClientRunsTest {

    /** Institutional calibration runs of T07 behind the Gateway. */
    private static final String RUNS = "/api/llm/admin/institutional-calibration/runs";

    /** Run id used in the stubs. */
    private static final UUID RUN_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000030");

    /** Detail of one run of T07 behind the Gateway. */
    private static final String RUN = RUNS + "/" + RUN_ID;

    /** Idempotency key sent by the ADMIN screen. */
    private static final String IDEMPOTENCY_KEY = "7c1f0c5e-3a55-4d0f-9d2b-6f1f8f0f2a10";

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    /** Shape of a UUID, the only Idempotency-Key T07 accepts. */
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    /**
     * Run as T07 may answer it: its schema is a free object, so the client
     * must keep every field, known or not.
     */
    private static final String RUN_JSON = """
            {
              "run_id": "9b1e2c3a-0000-4000-8000-000000000030",
              "status": "COMPLETED",
              "mae_final": 2.1,
              "errors": [{"dimension": "correctness", "error": 4.3}],
              "extra": {"kept": true}
            }
            """;

    /** First page of ten runs, as the Backoffice asks T07 for it. */
    private static final String RUNS_PAGE = RUNS + "?limit=10&offset=0";

    /** Five runs "r-0".."r-4" as a bare array, the answer of a T07 that ignores the paging. */
    private static final String FIVE_RUNS = "[{\"run_id\": \"r-0\"}, {\"run_id\": \"r-1\"}, {\"run_id\": \"r-2\"},"
            + " {\"run_id\": \"r-3\"}, {\"run_id\": \"r-4\"}]";

    /** The three run operations, so the error mapping is checked on each. */
    enum Operation {
        LIST(() -> get(urlEqualTo(RUNS_PAGE)), client -> client.findRunsPage(10, 0)),
        START(() -> post(urlEqualTo(RUNS)), client -> client.startRun(null)),
        DETAIL(() -> get(urlEqualTo(RUN)), client -> client.findRun(RUN_ID));

        private final Supplier<MappingBuilder> request;
        private final Consumer<T07LlmCalibrationClient> call;

        Operation(Supplier<MappingBuilder> request, Consumer<T07LlmCalibrationClient> call) {
            this.request = request;
            this.call = call;
        }
    }

    private WireMockServer gateway;
    private T07LlmCalibrationClient client;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor("llm-service", "llm.institutional-calibration.manage")).thenReturn("tok-1");
        T07ClientProperties properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        RestClient restClient = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(),
                properties, tokenProvider);
        client = new T07LlmCalibrationClient(restClient, new T07ErrorTranslator(new ObjectMapper()));
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        gateway.stop();
    }

    /**
     * T07 status and the status the Backoffice answers, for every operation.
     * The 422 to 400 of the POST is pending contract point 9(c) with T07.
     */
    static Stream<Arguments> upstreamErrors() {
        int[][] mapping = {
                {400, 400}, {401, 502}, {403, 502}, {404, 404}, {409, 409}, {422, 400},
                {429, 503}, {500, 502}, {503, 503}, {504, 503}};
        return Arrays.stream(Operation.values())
                .flatMap(operation -> Arrays.stream(mapping)
                        .map(pair -> Arguments.of(operation, pair[0], HttpStatus.valueOf(pair[1]))));
    }

    @Test
    @DisplayName("A bare array of runs is passed on as T07 sends it, with every field")
    void findRuns_bareArray_returnsEveryRunAsSent() {
        // GIVEN T07 answers two runs as a JSON array
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(okJson("[" + RUN_JSON + ", {\"run_id\": \"r-2\"}]")));

        // WHEN
        List<Map<String, Object>> runs = client.findRuns();

        // THEN the order and the fields are the ones of T07
        assertEquals(2, runs.size());
        assertEquals("9b1e2c3a-0000-4000-8000-000000000030", runs.get(0).get("run_id"));
        assertEquals("COMPLETED", runs.get(0).get("status"));
        assertEquals(2.1, runs.get(0).get("mae_final"));
        assertEquals(List.of(Map.of("dimension", "correctness", "error", 4.3)), runs.get(0).get("errors"));
        assertEquals(Map.of("kept", true), runs.get(0).get("extra"));
        assertEquals("r-2", runs.get(1).get("run_id"));
    }

    @Test
    @DisplayName("Runs wrapped in an items object are read the same way")
    void findRuns_itemsWrapper_returnsTheWrappedRuns() {
        // GIVEN T07 answers a page object
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(okJson("{\"items\": [" + RUN_JSON + "], \"total\": 1}")));

        // WHEN
        List<Map<String, Object>> runs = client.findRuns();

        // THEN
        assertEquals(1, runs.size());
        assertEquals("COMPLETED", runs.get(0).get("status"));
    }

    @ParameterizedTest(name = "body {0}")
    @ValueSource(strings = {"[]", "{\"items\": []}"})
    @DisplayName("No runs in T07 is an empty list")
    void findRuns_noRuns_returnsEmptyList(String body) {
        // GIVEN T07 has no runs
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(okJson(body)));

        // WHEN
        List<Map<String, Object>> runs = client.findRuns();

        // THEN
        assertTrue(runs.isEmpty());
    }

    @Test
    @DisplayName("A 200 without a body is an empty list, never null")
    void findRuns_noBody_returnsEmptyList() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(ok()));

        // WHEN
        List<Map<String, Object>> runs = client.findRuns();

        // THEN
        assertTrue(runs.isEmpty());
    }

    @ParameterizedTest(name = "body {0}")
    @ValueSource(strings = {"{\"total\": 0}", "{\"items\": {}}", "[1, 2]", "\"runs\""})
    @DisplayName("A list that is neither an array of objects nor an items wrapper maps to a 502")
    void findRuns_unexpectedShape_throws502(String body) {
        // GIVEN T07 answers JSON that is not a list of runs
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(okJson(body)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, () -> client.findRuns());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(T07LlmCalibrationClient.UNREADABLE_RUNS_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("A list that is not JSON maps to a 502, not to unavailable")
    void findRuns_unreadableBody_throws502() {
        // GIVEN T07 answers 200 with a body that is not JSON
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(ok("not-json")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, () -> client.findRuns());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("A read answered 503 is retried once and then fails with 503")
    void findRuns_t07Down_retriesOnceAndThrows503() {
        // GIVEN T07 answers 503 every time
        gateway.stubFor(get(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(503)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, () -> client.findRuns());

        // THEN the read was attempted twice
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(2, getRequestedFor(urlEqualTo(RUNS)));
    }

    @Test
    @DisplayName("A read that recovers on the second attempt answers the runs")
    void findRuns_t07RecoversOnRetry_returnsTheRuns() {
        // GIVEN T07 answers 503 first and the runs afterwards
        gateway.stubFor(get(urlEqualTo(RUNS)).inScenario("recovery").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("up"));
        gateway.stubFor(get(urlEqualTo(RUNS)).inScenario("recovery").whenScenarioStateIs("up")
                .willReturn(okJson("[" + RUN_JSON + "]")));

        // WHEN
        List<Map<String, Object>> runs = client.findRuns();

        // THEN
        assertEquals(1, runs.size());
        gateway.verify(2, getRequestedFor(urlEqualTo(RUNS)));
    }

    @Test
    @DisplayName("A page is asked with the limit and offset and read from items and total")
    void findRunsPage_t07Paginates_sendsLimitAndOffsetAndReadsItemsAndTotal() {
        // GIVEN T07 answers the second page of two runs out of five
        gateway.stubFor(get(urlEqualTo(RUNS + "?limit=2&offset=2")).willReturn(okJson(
                "{\"items\": [" + RUN_JSON + ", {\"run_id\": \"r-2\"}], \"total\": 5, \"limit\": 2, \"offset\": 2}")));

        // WHEN
        RunsPage page = client.findRunsPage(2, 2);

        // THEN the runs are T07's and the total is the one of T07, not the size of the page
        assertEquals(2, page.items().size());
        assertEquals("COMPLETED", page.items().get(0).get("status"));
        assertEquals("r-2", page.items().get(1).get("run_id"));
        assertEquals(5, page.total());
        gateway.verify(1, getRequestedFor(urlEqualTo(RUNS + "?limit=2&offset=2"))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("A T07 that ignores the paging and answers a bare array is cut here with the right total")
    void findRunsPage_t07AnswersBareArray_slicesLocally() {
        // GIVEN T07 ignores limit and offset and answers the five runs
        gateway.stubFor(get(urlEqualTo(RUNS + "?limit=2&offset=2")).willReturn(okJson(FIVE_RUNS)));

        // WHEN
        RunsPage page = client.findRunsPage(2, 2);

        // THEN
        assertEquals(List.of("r-2", "r-3"), page.items().stream().map(run -> run.get("run_id")).toList());
        assertEquals(5, page.total());
    }

    @Test
    @DisplayName("An items wrapper without total is the whole list: it is cut here too")
    void findRunsPage_itemsWithoutTotal_slicesLocally() {
        // GIVEN T07 answers an items object without total
        gateway.stubFor(get(urlEqualTo(RUNS + "?limit=2&offset=4")).willReturn(okJson(
                "{\"items\": " + FIVE_RUNS + "}")));

        // WHEN
        RunsPage page = client.findRunsPage(2, 4);

        // THEN the last page has the one run left
        assertEquals(List.of("r-4"), page.items().stream().map(run -> run.get("run_id")).toList());
        assertEquals(5, page.total());
    }

    @Test
    @DisplayName("A page past the end of a whole list is empty and keeps the total")
    void findRunsPage_offsetPastTheEnd_returnsEmptyItemsWithTotal() {
        // GIVEN T07 ignores the paging and answers the five runs
        gateway.stubFor(get(urlEqualTo(RUNS + "?limit=10&offset=50")).willReturn(okJson(FIVE_RUNS)));

        // WHEN
        RunsPage page = client.findRunsPage(10, 50);

        // THEN
        assertTrue(page.items().isEmpty());
        assertEquals(5, page.total());
    }

    @Test
    @DisplayName("A page past the end answered by a paginating T07 is empty with its total")
    void findRunsPage_t07PagePastTheEnd_returnsEmptyItemsWithTotal() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(RUNS + "?limit=10&offset=50")).willReturn(okJson(
                "{\"items\": [], \"total\": 12, \"limit\": 10, \"offset\": 50}")));

        // WHEN
        RunsPage page = client.findRunsPage(10, 50);

        // THEN
        assertTrue(page.items().isEmpty());
        assertEquals(12, page.total());
    }

    @Test
    @DisplayName("A 200 without a body is an empty page with no total")
    void findRunsPage_noBody_returnsEmptyPage() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(RUNS_PAGE)).willReturn(ok()));

        // WHEN
        RunsPage page = client.findRunsPage(10, 0);

        // THEN
        assertTrue(page.items().isEmpty());
        assertEquals(0, page.total());
    }

    @ParameterizedTest(name = "body {0}")
    @ValueSource(strings = {"{\"total\": 0}", "{\"items\": {}}", "[1, 2]", "\"runs\""})
    @DisplayName("A page that is neither an array of objects nor an items wrapper maps to a 502")
    void findRunsPage_unexpectedShape_throws502(String body) {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(RUNS_PAGE)).willReturn(okJson(body)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRunsPage(10, 0));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(T07LlmCalibrationClient.UNREADABLE_RUNS_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("A page read answered 503 is retried once and then fails with 503")
    void findRunsPage_t07Down_retriesOnceAndThrows503() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(RUNS_PAGE)).willReturn(aResponse().withStatus(503)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRunsPage(10, 0));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(2, getRequestedFor(urlEqualTo(RUNS_PAGE)));
    }

    @Test
    @DisplayName("Starting a run is a POST without a body: T07 chooses the target model")
    void startRun_anyCall_postsWithoutBody() {
        // GIVEN T07 accepts the run
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        client.startRun(null);

        // THEN one POST with the service token and not a single byte of body
        List<LoggedRequest> posts = gateway.findAll(postRequestedFor(urlEqualTo(RUNS))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
        assertEquals(1, posts.size());
        assertEquals(0, posts.get(0).getBody().length);
    }

    @Test
    @DisplayName("A 202 with a body is passed on as T07 sends it")
    void startRun_t07Answers202WithBody_returnsEveryFieldAsSent() {
        // GIVEN T07 accepts the run and describes it
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"run_id\": \"r-1\", \"status\": \"QUEUED\", \"extra\": {\"kept\": true}}")));

        // WHEN
        Map<String, Object> accepted = client.startRun(null);

        // THEN
        assertEquals("r-1", accepted.get("run_id"));
        assertEquals("QUEUED", accepted.get("status"));
        assertEquals(Map.of("kept", true), accepted.get("extra"));
    }

    @Test
    @DisplayName("A 202 without a body is an empty object, never null")
    void startRun_t07Answers202WithoutBody_returnsEmptyMap() {
        // GIVEN T07 accepts the run and sends no body
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        Map<String, Object> accepted = client.startRun(null);

        // THEN
        assertTrue(accepted.isEmpty());
    }

    @Test
    @DisplayName("The Idempotency-Key of the ADMIN request is forwarded to T07")
    void startRun_idempotencyKeyGiven_forwardsIt() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        client.startRun(IDEMPOTENCY_KEY);

        // THEN
        gateway.verify(postRequestedFor(urlEqualTo(RUNS)).withHeader(IDEMPOTENCY_HEADER, equalTo(IDEMPOTENCY_KEY)));
    }

    @ParameterizedTest(name = "key \"{0}\"")
    @ValueSource(strings = {"", "  "})
    @DisplayName("A blank Idempotency-Key is replaced by a generated UUID")
    void startRun_blankIdempotencyKey_sendsAGeneratedKey(String key) {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        client.startRun(key);

        // THEN
        gateway.verify(postRequestedFor(urlEqualTo(RUNS)).withHeader(IDEMPOTENCY_HEADER, matching(UUID_PATTERN)));
    }

    @Test
    @DisplayName("Without an Idempotency-Key a UUID is generated: T07 requires the header")
    void startRun_noIdempotencyKey_sendsAGeneratedKey() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        client.startRun(null);

        // THEN
        gateway.verify(postRequestedFor(urlEqualTo(RUNS)).withHeader(IDEMPOTENCY_HEADER, matching(UUID_PATTERN)));
    }

    @Test
    @DisplayName("Each start without an Idempotency-Key gets its own key")
    void startRun_twiceWithoutIdempotencyKey_sendsDifferentKeys() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)));

        // WHEN
        client.startRun(null);
        client.startRun(null);

        // THEN
        List<String> keys = gateway.findAll(postRequestedFor(urlEqualTo(RUNS))).stream()
                .map(request -> request.getHeader(IDEMPOTENCY_HEADER))
                .distinct()
                .toList();
        assertEquals(2, keys.size());
    }

    @Test
    @DisplayName("A failed start is never retried: it could launch two runs")
    void startRun_t07Down_isNotRetried() {
        // GIVEN T07 answers 503
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(503)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.startRun(null));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(RUNS)));
    }

    @Test
    @DisplayName("A connection failure while starting maps to a 503 and is not retried")
    void startRun_connectionReset_throws503WithoutRetry() {
        // GIVEN the connection to T07 is reset
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.startRun(null));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(RUNS)));
    }

    @Test
    @DisplayName("An accepted answer that is JSON but not an object maps to a 502")
    void startRun_answerIsAnArray_throws502() {
        // GIVEN T07 answers a list where the contract says an object
        gateway.stubFor(post(urlEqualTo(RUNS)).willReturn(aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json").withBody("[1, 2]")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.startRun(null));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(T07LlmCalibrationClient.UNREADABLE_RUNS_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("The detail of a run is passed on as T07 sends it, with its errors by dimension")
    void findRun_t07Answers_returnsEveryFieldAsSent() {
        // GIVEN T07 answers the run
        gateway.stubFor(get(urlEqualTo(RUN)).willReturn(okJson(RUN_JSON)));

        // WHEN
        Map<String, Object> run = client.findRun(RUN_ID);

        // THEN
        assertEquals("9b1e2c3a-0000-4000-8000-000000000030", run.get("run_id"));
        assertEquals(2.1, run.get("mae_final"));
        assertEquals(List.of(Map.of("dimension", "correctness", "error", 4.3)), run.get("errors"));
        assertEquals(Map.of("kept", true), run.get("extra"));
    }

    @Test
    @DisplayName("A 404 of T07 is not swallowed: the run does not exist")
    void findRun_t07Answers404_throws404() {
        // GIVEN T07 does not know the run
        gateway.stubFor(get(urlEqualTo(RUN)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"title\": \"Not Found\", \"detail\": \"Run not found\"}")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRun(RUN_ID));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals("The LLM service (T07) rejected the request: Run not found", exception.getReason());
        gateway.verify(1, getRequestedFor(urlEqualTo(RUN)));
    }

    @Test
    @DisplayName("A 200 without a body breaks the contract and maps to a 502")
    void findRun_noBody_throws502() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(get(urlEqualTo(RUN)).willReturn(ok()));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRun(RUN_ID));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(T07LlmCalibrationClient.UNREADABLE_RUNS_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("A detail that is not JSON maps to a 502")
    void findRun_unreadableBody_throws502() {
        // GIVEN T07 answers 200 with a body that is not JSON
        gateway.stubFor(get(urlEqualTo(RUN)).willReturn(ok("not-json")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRun(RUN_ID));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @ParameterizedTest(name = "{0}: T07 {1} -> {2}")
    @MethodSource("upstreamErrors")
    @DisplayName("Every T07 error is translated, never a 500")
    void runOperation_t07AnswersAnError_throwsTheTranslatedStatus(Operation operation, int upstream,
            HttpStatus expected) {
        // GIVEN T07 answers the error
        gateway.stubFor(operation.request.get().willReturn(aResponse().withStatus(upstream)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> operation.call.accept(client));

        // THEN
        assertEquals(expected, exception.getStatusCode());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    @DisplayName("The X-Request-Id of the ADMIN request reaches T07")
    void runOperation_requestIdInContext_propagatesIt(Operation operation) {
        // GIVEN the request id the Gateway filter left in the MDC
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");
        gateway.stubFor(operation.request.get().withHeader("Authorization", equalTo("Bearer tok-1"))
                .willReturn(okJson("{\"items\": []}")));

        // WHEN
        operation.call.accept(client);

        // THEN
        assertEquals(1, gateway.getAllServeEvents().size());
        assertEquals("req-123", gateway.getAllServeEvents().get(0).getRequest()
                .getHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID));
    }

    static Stream<Operation> operations() {
        return Arrays.stream(Operation.values());
    }
}
