package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t08.T08ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t08.T08RestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesLookup;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the lives read of accounting-service (T08) against a WireMock
 * Gateway, with the real RestClient and interceptors: 200 FOUND, 404 of T08
 * NO_ACCOUNT, a student T08 rejects STUDENT_REJECTED, and every service
 * failure SERVICE_UNAVAILABLE, never an exception.
 */
@Tag("unit")
@DisplayName("T08LivesAvailabilityAdapter")
class T08LivesAvailabilityAdapterTest {

    private static final String AUDIENCE = "accounting-service";
    private static final String SCOPE = "accounting.account.read";
    private static final String COURSE = "11111111-1111-4111-8111-111111111111";
    private static final String STUDENT = "22222222-2222-4222-8222-222222222222";
    private static final String LIVES_URL = "/api/accounting/courses/" + COURSE + "/accounts/" + STUDENT
            + "/lives-availability";
    private static final String JSON = "application/json";
    private static final String NOT_FOUND_BODY = "{\"type\":\"about:blank\",\"status\":404,"
            + "\"code\":\"ACCOUNTING_ACCOUNT_NOT_FOUND\",\"message\":\"Account not found\"}";

    /** One Gateway for the class, reset before each test. */
    private static final WireMockServer GATEWAY = new WireMockServer(options().dynamicPort());

    private ServiceTokenProvider tokenProvider;
    private T08ClientProperties properties;
    private ListAppender<ILoggingEvent> logs;
    private Logger adapterLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        GATEWAY.resetAll();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-1");
        properties = new T08ClientProperties();
        properties.setRetryBackoffMs(0);
        adapterLogger = (Logger) LoggerFactory.getLogger(T08LivesAvailabilityAdapter.class);
        previousLevel = adapterLogger.getLevel();
        adapterLogger.setLevel(Level.ALL);
        logs = new ListAppender<>();
        logs.start();
        adapterLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        adapterLogger.detachAppender(logs);
        adapterLogger.setLevel(previousLevel);
    }

    @BeforeAll
    static void startGateway() {
        GATEWAY.start();
    }

    @AfterAll
    static void stopGateway() {
        GATEWAY.stop();
    }

    private T08LivesAvailabilityAdapter newAdapter() {
        RestClient client = T08RestClientFactory.createForLives(RestClient.builder(), GATEWAY.baseUrl() + "/",
                properties, tokenProvider);
        return new T08LivesAvailabilityAdapter(client, properties, new ObjectMapper());
    }

    private void stub(int status, String body) {
        GATEWAY.stubFor(get(urlPathEqualTo(LIVES_URL)).willReturn(aResponse()
                .withStatus(status).withHeader("Content-Type", JSON).withBody(body)));
    }

    private void assertLogsHoldNoIdsNorBody(String body) {
        for (ILoggingEvent event : logs.list) {
            String message = event.getFormattedMessage();
            assertFalse(message.contains(COURSE), "no course id in the log: " + message);
            assertFalse(message.contains(STUDENT), "no student id in the log: " + message);
            assertFalse(body != null && !body.isEmpty() && message.contains(body), "no body in the log: " + message);
        }
    }

    @Test
    @DisplayName("A 200 is FOUND, asked with the service token of the lives scope")
    void lookUp_ok_returnsFoundAndAsksWithToken() {
        // GIVEN
        stub(HttpStatus.OK.value(), "{\"current_lives\":2,\"reserved_lives\":1}");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.found(2), lookup);
        GATEWAY.verify(1, getRequestedFor(urlPathEqualTo(LIVES_URL))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("Lives above max_lives of PAR-12 and unknown fields are taken as T08 sends them")
    void lookUp_livesAboveMaxAndExtraFields_returnsFound() {
        // GIVEN
        stub(HttpStatus.OK.value(), "{\"current_lives\":9,\"free_lives\":9}");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.found(9), lookup);
    }

    @Test
    @DisplayName("The path is configurable and filled with template variables")
    void lookUp_customPath_asksThatPath() {
        // GIVEN
        properties.setLivesPath("/cohorts/{c}/students/{s}/lives");
        GATEWAY.stubFor(get(urlPathEqualTo("/api/accounting/cohorts/" + COURSE + "/students/" + STUDENT + "/lives"))
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody("{\"current_lives\":1}")));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.found(1), lookup);
    }

    @ParameterizedTest(name = "code {0}")
    @ValueSource(strings = {"ACCOUNTING_ACCOUNT_NOT_FOUND", "ACCOUNTING_ACCOUNT_PROVISIONING"})
    @DisplayName("A 404 of T08 with an account code means the student has no account (yet)")
    void lookUp_notFoundOfT08_returnsNoAccount(String code) {
        // GIVEN
        stub(HttpStatus.NOT_FOUND.value(), NOT_FOUND_BODY.replace("ACCOUNTING_ACCOUNT_NOT_FOUND", code));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.noAccount(), lookup);
    }

    @ParameterizedTest(name = "body [{0}]")
    @ValueSource(strings = {
        "",
        "<html>Not Found</html>",
        "{\"code\":\"ROUTE_NOT_FOUND\",\"status\":404}",
        "{\"status\":404,\"error\":\"Not Found\"}",
        "{\"code\":404}"
    })
    @DisplayName("Any other 404 (Gateway route, empty or not JSON) is a service failure")
    void lookUp_otherNotFound_returnsServiceUnavailable(String body) {
        // GIVEN
        stub(HttpStatus.NOT_FOUND.value(), body);

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        assertLogsHoldNoIdsNorBody(body);
    }

    @ParameterizedTest(name = "status {0}")
    @ValueSource(ints = {400, 409, 422})
    @DisplayName("A 400, 409 or 422 rejects that student only")
    void lookUp_studentRejected_returnsStudentRejected(int status) {
        // GIVEN
        stub(status, "{\"code\":\"VALIDATION_ERROR\"}");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.studentRejected(), lookup);
    }

    @ParameterizedTest(name = "status {0}")
    @ValueSource(ints = {403, 405, 429, 500, 502, 503, 504})
    @DisplayName("403, 429, 5xx and other statuses are a service failure, with no token renewal")
    void lookUp_serviceStatus_returnsServiceUnavailable(int status) {
        // GIVEN
        stub(status, "{\"secret\":\"body-of-t08\"}");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        assertLogsHoldNoIdsNorBody("body-of-t08");
        verify(tokenProvider, never()).invalidate(AUDIENCE, SCOPE);
        GATEWAY.verify(1, getRequestedFor(urlPathEqualTo(LIVES_URL)));
    }

    @Test
    @DisplayName("A rejected token is renewed once and the second answer is used")
    void lookUp_unauthorizedThenOk_renewsTokenOnceAndReturnsFound() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-1", "tok-2");
        GATEWAY.stubFor(get(urlPathEqualTo(LIVES_URL)).inScenario("token").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(HttpStatus.UNAUTHORIZED.value()))
                .willSetStateTo("renewed"));
        GATEWAY.stubFor(get(urlPathEqualTo(LIVES_URL)).inScenario("token").whenScenarioStateIs("renewed")
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody("{\"current_lives\":3}")));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.found(3), lookup);
        verify(tokenProvider).invalidate(AUDIENCE, SCOPE);
        GATEWAY.verify(getRequestedFor(urlPathEqualTo(LIVES_URL)).withHeader("Authorization", equalTo("Bearer tok-2")));
    }

    @Test
    @DisplayName("A token T08 keeps rejecting is renewed once and then a service failure")
    void lookUp_unauthorizedTwice_returnsServiceUnavailable() {
        // GIVEN
        stub(HttpStatus.UNAUTHORIZED.value(), "");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        GATEWAY.verify(2, getRequestedFor(urlPathEqualTo(LIVES_URL)));
    }

    @Test
    @DisplayName("An answer slower than the read timeout is a service failure, with a single attempt")
    void lookUp_answerSlowerThanReadTimeout_returnsServiceUnavailable() {
        // GIVEN
        properties.setReadTimeoutMs(200);
        GATEWAY.stubFor(get(urlPathEqualTo(LIVES_URL)).willReturn(aResponse()
                .withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON).withFixedDelay(1_000)
                .withBody("{\"current_lives\":2}")));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        GATEWAY.verify(1, getRequestedFor(urlPathEqualTo(LIVES_URL)));
        assertLogsHoldNoIdsNorBody(null);
    }

    @Test
    @DisplayName("A connection reset by T08 is a service failure")
    void lookUp_connectionReset_returnsServiceUnavailable() {
        // GIVEN
        GATEWAY.stubFor(get(urlPathEqualTo(LIVES_URL))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        assertLogsHoldNoIdsNorBody(null);
    }

    @ParameterizedTest(name = "body {0}")
    @ValueSource(strings = {
        "{ not json",
        "",
        "{}",
        "[1]",
        "{\"current_lives\":-1}",
        "{\"current_lives\":null}",
        "{\"current_lives\":\"2\"}",
        "{\"current_lives\":2.5}",
        "{\"current_lives\":2.0}",
        "{\"current_lives\":3000000000}"
    })
    @DisplayName("A 200 without an integer current_lives rejects that student only")
    void lookUp_invalidBody_returnsStudentRejected(String body) {
        // GIVEN
        stub(HttpStatus.OK.value(), body);

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.studentRejected(), lookup);
        assertLogsHoldNoIdsNorBody(body);
    }

    @Test
    @DisplayName("A body above the size limit is not read and rejects that student")
    void lookUp_oversizedBody_returnsStudentRejected() {
        // GIVEN
        stub(HttpStatus.OK.value(), "{\"current_lives\":2,\"pad\":\"" + "x".repeat(10_000) + "\"}");

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.studentRejected(), lookup);
    }

    @ParameterizedTest(name = "id [{0}]")
    @ValueSource(strings = {"..", "a.b", "a/b", " s-1", "s-1\u200B", "s-\uD83D\uDE00", ""})
    @DisplayName("A student id outside the strict pattern never reaches T08")
    void lookUp_invalidStudentId_neverCallsT08(String studentId) {
        // GIVEN / WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, studentId);

        // THEN
        assertEquals(LivesLookup.studentRejected(), lookup);
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A course id outside the strict pattern or named ALL never reaches T08")
    void lookUp_invalidCourseId_neverCallsT08() {
        // GIVEN / WHEN
        LivesLookup dotted = newAdapter().lookUp("c.1", STUDENT);
        LivesLookup all = newAdapter().lookUp("ALL", STUDENT);

        // THEN
        assertEquals(LivesLookup.studentRejected(), dotted);
        assertEquals(LivesLookup.studentRejected(), all);
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A service token that cannot be obtained is a service failure and T08 is not called")
    void lookUp_noServiceToken_returnsServiceUnavailable() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenThrow(
                new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE, "identity service unreachable", null));

        // WHEN
        LivesLookup lookup = newAdapter().lookUp(COURSE, STUDENT);

        // THEN
        assertEquals(LivesLookup.serviceUnavailable(), lookup);
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }
}
