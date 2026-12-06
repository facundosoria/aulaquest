package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02RestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the cohort PAR-12 adapter against a WireMock Gateway standing in
 * for course-service (T02): the cohort value when T02 answers a valid one,
 * and the global PAR-12 for every way the answer can fail.
 */
@Tag("unit")
@DisplayName("T02CohortLivesConfigAdapter")
class T02CohortLivesConfigAdapterTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.parameters.read";
    private static final String COHORT_ID = "11111111-1111-4111-8111-111111111111";
    private static final String CONFIG_URL = "/api/course/course-cohorts/" + COHORT_ID + "/configuration";
    private static final String ORGANIZATION_ID = "11111111-1111-4111-8111-111111111111";
    private static final String JSON = "application/json";

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private T02ClientProperties properties;
    private GlobalLivesConfigReader globalReader;
    private CohortLivesConfigDto global;
    private ListAppender<ILoggingEvent> logs;
    private Logger adapterLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        bindRequestWithOrganization(ORGANIZATION_ID);
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-1");
        properties = new T02ClientProperties();
        properties.setRetryBackoffMs(0);
        globalReader = mock(GlobalLivesConfigReader.class);
        global = CohortLivesConfigDto.builder().initialLives(3).maxLives(3).source(LivesConfigSource.GLOBAL).build();
        when(globalReader.read()).thenReturn(global);
        adapterLogger = (Logger) LoggerFactory.getLogger(T02CohortLivesConfigAdapter.class);
        previousLevel = adapterLogger.getLevel();
        adapterLogger.setLevel(Level.ALL);
        logs = new ListAppender<>();
        logs.start();
        adapterLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        adapterLogger.detachAppender(logs);
        adapterLogger.setLevel(previousLevel);
        gateway.stop();
    }

    private static void bindRequestWithOrganization(String organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (organizationId != null) {
            request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private T02CohortLivesConfigAdapter newAdapter() {
        RestClient client = T02RestClientFactory.createForCourseConfig(RestClient.builder(), gateway.baseUrl() + "/",
                properties, tokenProvider);
        return new T02CohortLivesConfigAdapter(client, properties, globalReader);
    }

    private static String configuration(String livesParameter) {
        return "{\"course_cohort_id\":\"" + COHORT_ID + "\",\"parameters\":{"
                + "\"PAR-01\":{\"mode\":\"DEFAULT\",\"value\":{\"easy\":100,\"medium\":250,\"hard\":500}}"
                + (livesParameter == null ? "" : ",\"PAR-12\":" + livesParameter)
                + "}}";
    }

    private void stubConfiguration(String json) {
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL)).willReturn(aResponse()
                .withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON).withBody(json)));
    }

    private void stubStatus(int status) {
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL)).willReturn(aResponse().withStatus(status)));
    }

    private void assertGlobalFallbackWithWarning(CohortLivesConfigDto lives) {
        assertSame(global, lives, "falls back to the global PAR-12");
        assertTrue(logs.list.stream().anyMatch(event -> event.getLevel() == Level.WARN),
                "the fallback is logged as a warning");
    }

    @Test
    @DisplayName("An overridden PAR-12 of the cohort is used, asked with the service token of the configuration scope")
    void resolve_overriddenLives_returnsCohortValueAndAsksWithToken() {
        // GIVEN
        stubConfiguration(configuration(
                "{\"mode\":\"OVERRIDDEN\",\"value\":{\"initial_lives\":4,\"max_lives\":6},\"based_on_global_version\":3}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(4, lives.getInitialLives());
        assertEquals(6, lives.getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CONFIG_URL))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
        verify(globalReader, never()).read();
    }

    @Test
    @DisplayName("The organization of the request is sent as organization_id, since a service token has no org header")
    void resolve_withOrganizationContext_sendsOrganizationIdQueryParam() {
        // GIVEN
        stubConfiguration(configuration("{\"mode\":\"DEFAULT\",\"value\":{\"initial_lives\":3,\"max_lives\":3}}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
        gateway.verify(1, getRequestedFor(urlEqualTo(CONFIG_URL + "?organization_id=" + ORGANIZATION_ID)));
    }

    @ParameterizedTest(name = "organization header [{0}] never reaches T02")
    @NullAndEmptySource
    @ValueSource(strings = {"not-a-uuid"})
    @DisplayName("Without a valid organization context T02 is not called and the global PAR-12 is used")
    void resolve_withoutOrganizationContext_returnsGlobalWithoutCallingT02(String organizationId) {
        // GIVEN
        bindRequestWithOrganization(organizationId);

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        gateway.verify(0, anyRequestedFor(anyUrl()));
        verify(tokenProvider, never()).tokenFor(anyString(), anyString());
    }

    @Test
    @DisplayName("Outside a request (no bound request) T02 is not called and the global PAR-12 is used")
    void resolve_outsideRequest_returnsGlobalWithoutCallingT02() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A PAR-12 in DEFAULT that T02 already resolved is the cohort value")
    void resolve_defaultLivesResolvedByT02_returnsCohortValue() {
        // GIVEN
        stubConfiguration(configuration("{\"mode\":\"DEFAULT\",\"value\":{\"initial_lives\":3,\"max_lives\":3}}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(3, lives.getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
    }

    @Test
    @DisplayName("Fields and modes that T02 adds later are ignored")
    void resolve_unknownFields_ignoresThem() {
        // GIVEN
        stubConfiguration("{\"new_field\":1,\"parameters\":{\"PAR-12\":{\"mode\":\"LOCKED\",\"extra\":true,"
                + "\"value\":{\"initial_lives\":2,\"max_lives\":2}}}}");

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(2, lives.getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
    }

    @Test
    @DisplayName("An extra field inside the PAR-12 value does not send the cohort to the global PAR-12")
    void resolve_extraFieldInsideValue_returnsCohortValue() {
        // GIVEN
        stubConfiguration(configuration("{\"mode\":\"OVERRIDDEN\",\"value\":"
                + "{\"initial_lives\":4,\"max_lives\":5,\"regen_minutes\":\"30\"}}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(4, lives.getInitialLives());
        assertEquals(5, lives.getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
        verify(globalReader, never()).read();
    }

    @Test
    @DisplayName("The path is configurable, so the route T02 publishes needs no code change")
    void resolve_customPath_asksThatPath() {
        // GIVEN
        properties.setCourseConfigPath("/cohorts/{id}/effective-parameters");
        String customUrl = "/api/course/cohorts/" + COHORT_ID + "/effective-parameters";
        gateway.stubFor(get(urlPathEqualTo(customUrl)).willReturn(aResponse().withStatus(HttpStatus.OK.value())
                .withHeader("Content-Type", JSON)
                .withBody(configuration("{\"mode\":\"DEFAULT\",\"value\":{\"initial_lives\":1,\"max_lives\":5}}"))));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(5, lives.getMaxLives());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(customUrl)));
    }

    @Test
    @DisplayName("A configuration without PAR-12 falls back to the global PAR-12")
    void resolve_livesMissing_returnsGlobal() {
        // GIVEN
        stubConfiguration(configuration(null));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("A PAR-12 in DEFAULT without value falls back to the global PAR-12")
    void resolve_livesWithoutValue_returnsGlobal() {
        // GIVEN
        stubConfiguration(configuration("{\"mode\":\"DEFAULT\"}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @ParameterizedTest(name = "PAR-12 value {0} falls back to the global")
    @ValueSource(strings = {
        "{\"initial_lives\":5,\"max_lives\":3}",
        "{\"initial_lives\":-1,\"max_lives\":3}",
        "{\"initial_lives\":2.5,\"max_lives\":3}",
        "{\"initialLives\":3,\"maxLives\":3}",
        "{\"initial_lives\":\"3\",\"max_lives\":\"3\"}",
        "3"
    })
    @DisplayName("A PAR-12 that breaks the PAR-12 rule falls back to the global PAR-12")
    void resolve_invalidLives_returnsGlobal(String value) {
        // GIVEN
        stubConfiguration(configuration("{\"mode\":\"OVERRIDDEN\",\"value\":" + value + "}"));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("A configuration without parameters falls back to the global PAR-12")
    void resolve_noParameters_returnsGlobal() {
        // GIVEN
        stubConfiguration("{\"course_cohort_id\":\"" + COHORT_ID + "\"}");

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("An empty answer falls back to the global PAR-12")
    void resolve_emptyBody_returnsGlobal() {
        // GIVEN
        stubConfiguration("");

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("An answer that is not JSON falls back to the global PAR-12")
    void resolve_malformedBody_returnsGlobal() {
        // GIVEN
        stubConfiguration("<html>bad gateway page</html>");

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @ParameterizedTest(name = "a {0} from T02 falls back to the global")
    @ValueSource(ints = {400, 403, 404})
    @DisplayName("A 4xx from T02 falls back to the global PAR-12 and the warning names the scope and the path")
    void resolve_clientError_returnsGlobalAndLogsScopeAndPath(int status) {
        // GIVEN
        stubStatus(status);

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        String message = logs.list.get(0).getFormattedMessage();
        assertTrue(message.contains(String.valueOf(status)), "names the status");
        assertTrue(message.contains(SCOPE), "names the scope");
        assertTrue(message.contains("/configuration"), "names the path");
        assertFalse(message.contains("tok-1"), "never logs the token");
    }

    @Test
    @DisplayName("A token T02 keeps rejecting is renewed once and then the global PAR-12 is used")
    void resolve_unauthorizedTwice_renewsTokenOnceAndReturnsGlobal() {
        // GIVEN
        stubStatus(HttpStatus.UNAUTHORIZED.value());

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        verify(tokenProvider).invalidate(AUDIENCE, SCOPE);
        gateway.verify(2, getRequestedFor(urlPathEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("A 500 from T02 falls back to the global PAR-12 and does not raise")
    void resolve_serverError_returnsGlobal() {
        // GIVEN
        stubStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("A 503 followed by a good answer is retried and the cohort value is used")
    void resolve_serviceUnavailableThenOk_retriesAndReturnsCohortValue() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL)).inScenario("retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .willSetStateTo("recovered"));
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL)).inScenario("retry").whenScenarioStateIs("recovered")
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody(configuration("{\"mode\":\"OVERRIDDEN\",\"value\":"
                                + "{\"initial_lives\":4,\"max_lives\":4}}"))));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertEquals(LivesConfigSource.COHORT, lives.getSource());
        gateway.verify(2, getRequestedFor(urlPathEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("A connection that T02 resets falls back to the global PAR-12 with one line and no stack trace")
    void resolve_connectionReset_returnsGlobalWithoutStackTrace() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        assertTrue(logs.list.get(0).getFormattedMessage().contains("unavailable"), "says T02 is unavailable");
        assertNull(logs.list.get(0).getThrowableProxy(), "no stack trace");
    }

    @Test
    @DisplayName("An answer slower than the read timeout falls back to the global PAR-12")
    void resolve_answerSlowerThanReadTimeout_returnsGlobal() {
        // GIVEN
        properties.setReadTimeoutMs(200);
        properties.setMaxReadAttempts(1);
        gateway.stubFor(get(urlPathEqualTo(CONFIG_URL)).willReturn(aResponse()
                .withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON).withFixedDelay(1_000)
                .withBody(configuration("{\"mode\":\"DEFAULT\",\"value\":{\"initial_lives\":3,\"max_lives\":3}}"))));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
    }

    @Test
    @DisplayName("A service token that cannot be obtained falls back to the global PAR-12")
    void resolve_noServiceToken_returnsGlobal() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenThrow(
                new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE, "identity service unreachable", null));

        // WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(COHORT_ID);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest(name = "cohort id [{0}] never reaches T02")
    @NullAndEmptySource
    @ValueSource(strings = {"CURS-A", "1-1-1-1-1", "../../users", "11111111-1111-4111-8111-11111111111Z"})
    @DisplayName("A cohort id that is not a canonical UUID falls back to the global PAR-12 without calling T02")
    void resolve_nonUuidCohort_returnsGlobalWithoutCallingT02(String cohortId) {
        // GIVEN / WHEN
        CohortLivesConfigDto lives = newAdapter().resolve(cohortId);

        // THEN
        assertGlobalFallbackWithWarning(lives);
        gateway.verify(0, anyRequestedFor(anyUrl()));
        verify(tokenProvider, never()).tokenFor(anyString(), anyString());
    }
}
