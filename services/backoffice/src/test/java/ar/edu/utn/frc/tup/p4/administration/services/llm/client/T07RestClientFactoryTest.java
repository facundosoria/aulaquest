package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the RestClient to T07 against a WireMock Gateway (04-T1): base path
 * /api/llm, service token with the scope of each route group (C1), X-Request-Id,
 * retry of reads only and timeouts.
 */
@Tag("unit")
public class T07RestClientFactoryTest {

    private static final String AUDIENCE = "llm-service";
    private static final String SCOPE = "llm.golden-set.manage";
    private static final String INSTITUTIONAL_SCOPE = "llm.institutional-calibration.manage";
    private static final String ASSIGNMENT_SCOPE = "llm.model-assignment.manage";
    private static final String MODELS_PATH = "/admin/evaluator-models";
    private static final String MODELS_URL = "/api/llm" + MODELS_PATH;
    private static final String ACTIVATE_PATH = MODELS_PATH + "/m-1/activate";
    private static final String ACTIVATE_URL = "/api/llm" + ACTIVATE_PATH;
    private static final String CALIBRATIONS_PATH = "/courses/CURS-2W2/calibrations";
    private static final String CALIBRATIONS_URL = "/api/llm" + CALIBRATIONS_PATH;
    private static final String PROFILE_PATH = "/admin/institutional-calibration/profile";
    private static final String PROFILE_URL = "/api/llm" + PROFILE_PATH;
    private static final String ASSIGNMENT_PATH = "/model-assignments/TUTOR";
    private static final String ASSIGNMENT_URL = "/api/llm" + ASSIGNMENT_PATH;
    private static final String REQUEST_ID_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private static final String ADMIN_ID = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private T07ClientProperties properties;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-1");
        properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
        MDC.clear();
        SecurityContextHolder.clearContext();
    }

    private static void signInAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                ADMIN_ID, null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
    }

    private RestClient newClient() {
        return T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl() + "/", properties, tokenProvider);
    }

    @Test
    @DisplayName("A read goes under the base path with the service token and the incoming X-Request-Id")
    void get_withIncomingRequestId_sendsTokenAndRequestIdUnderBasePath() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");

        // WHEN
        String body = newClient().get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader("Authorization", equalTo("Bearer tok-1"))
                .withHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, equalTo("req-123")));
    }

    @Test
    @DisplayName("A course calibration path, outside /admin, also goes under the base path")
    void get_courseCalibrationPath_sendsUnderBasePath() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(CALIBRATIONS_URL)).willReturn(okJson("[]")));

        // WHEN
        String body = newClient().get().uri(CALIBRATIONS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        gateway.verify(getRequestedFor(urlEqualTo(CALIBRATIONS_URL))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("A call without incoming request (job or consumer) gets a well-formed X-Request-Id")
    void get_withoutIncomingRequestId_generatesWellFormedRequestId() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, matching(REQUEST_ID_PATTERN)));
    }

    @Test
    @DisplayName("A call started by an ADMIN carries its id as X-Delegated-User")
    void get_authenticatedAdmin_sendsTheDelegatedUser() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));
        signInAsAdmin();

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER, equalTo(ADMIN_ID)));
    }

    @Test
    @DisplayName("A write started by an ADMIN carries X-Delegated-User too")
    void post_authenticatedAdmin_sendsTheDelegatedUser() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL)).willReturn(ok()));
        signInAsAdmin();

        // WHEN
        newClient().post().uri(ACTIVATE_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(postRequestedFor(urlEqualTo(ACTIVATE_URL))
                .withHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER, equalTo(ADMIN_ID)));
    }

    @Test
    @DisplayName("A call with no user (job or consumer) carries no X-Delegated-User")
    void get_withoutUser_sendsNoDelegatedUser() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withoutHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
    }

    @Test
    @DisplayName("A read retried after a 503 carries X-Delegated-User on every attempt")
    void get_firstAttemptUnavailable_retriesWithTheDelegatedUser() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("busy")
                .whenScenarioStateIs(Scenario.STARTED).willSetStateTo("recovered")
                .willReturn(aResponse().withStatus(503)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("busy")
                .whenScenarioStateIs("recovered").willReturn(okJson("[]")));
        signInAsAdmin();

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        // both attempts carry the ADMIN
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER, equalTo(ADMIN_ID)));
    }

    @Test
    @DisplayName("A call repeated with a renewed token after a 401 keeps X-Delegated-User")
    void get_peerRejectsExpiredToken_repeatsWithTheDelegatedUser() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-old", "tok-new");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).withHeader("Authorization", equalTo("Bearer tok-old"))
                .willReturn(aResponse().withStatus(401)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).withHeader("Authorization", equalTo("Bearer tok-new"))
                .willReturn(okJson("[]")));
        signInAsAdmin();

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        // the call with the expired token and its repetition with the renewed one carry the same ADMIN
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER, equalTo(ADMIN_ID)));
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader("Authorization", equalTo("Bearer tok-new"))
                .withHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER, equalTo(ADMIN_ID)));
    }

    @Test
    @DisplayName("A read answered 503 is retried once and succeeds")
    void get_firstAttemptUnavailable_retriesAndSucceeds() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("busy")
                .whenScenarioStateIs(Scenario.STARTED).willSetStateTo("recovered")
                .willReturn(aResponse().withStatus(503)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("busy")
                .whenScenarioStateIs("recovered").willReturn(okJson("[]")));

        // WHEN
        String body = newClient().get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A read that fails at the connection level is retried once")
    void get_firstAttemptConnectionReset_retriesAndSucceeds() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("reset")
                .whenScenarioStateIs(Scenario.STARTED).willSetStateTo("recovered")
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario("reset")
                .whenScenarioStateIs("recovered").willReturn(okJson("[]")));

        // WHEN
        String body = newClient().get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A read stops after the configured attempts and surfaces the 503")
    void get_alwaysUnavailable_stopsAfterMaxAttempts() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(aResponse().withStatus(503)));
        RestClient client = newClient();

        // WHEN
        Executable call = () -> client.get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        assertThrows(HttpServerErrorException.class, call);
        gateway.verify(properties.getMaxReadAttempts(), getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A write answered 503 is never retried")
    void post_unavailable_isNotRetried() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL)).willReturn(aResponse().withStatus(503)));
        RestClient client = newClient();

        // WHEN
        Executable call = () -> client.post().uri(ACTIVATE_PATH).retrieve().toBodilessEntity();

        // THEN
        assertThrows(HttpServerErrorException.class, call);
        gateway.verify(1, postRequestedFor(urlEqualTo(ACTIVATE_URL)));
    }

    @Test
    @DisplayName("A 401 renews the service token once and repeats the call")
    void get_peerRejectsExpiredToken_renewsTokenOnceAndRepeats() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-old", "tok-new");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).withHeader("Authorization", equalTo("Bearer tok-old"))
                .willReturn(aResponse().withStatus(401)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).withHeader("Authorization", equalTo("Bearer tok-new"))
                .willReturn(okJson("[]")));

        // WHEN
        String body = newClient().get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        verify(tokenProvider).invalidate(AUDIENCE, SCOPE);
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A second 401 is surfaced without looping")
    void get_peerRejectsRenewedToken_doesNotLoop() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(aResponse().withStatus(401)));
        RestClient client = newClient();

        // WHEN
        Executable call = () -> client.get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        assertThrows(HttpClientErrorException.class, call);
        verify(tokenProvider, times(1)).invalidate(AUDIENCE, SCOPE);
        gateway.verify(2, getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A 403 is not answered by renewing the token")
    void get_peerForbids_doesNotRenewToken() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(aResponse().withStatus(403)));
        RestClient client = newClient();

        // WHEN
        Executable call = () -> client.get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        assertThrows(HttpClientErrorException.class, call);
        verify(tokenProvider, never()).invalidate(AUDIENCE, SCOPE);
        gateway.verify(1, getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("A peer slower than the read timeout fails with ResourceAccessException")
    void get_peerSlowerThanReadTimeout_throwsResourceAccessException() {
        // GIVEN
        properties.setReadTimeoutMs(200);
        properties.setMaxReadAttempts(1);
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(ok().withFixedDelay(1_000)));
        RestClient client = newClient();

        // WHEN
        Executable call = () -> client.get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        assertThrows(ResourceAccessException.class, call);
    }

    @Test
    @DisplayName("A base path with a trailing slash does not produce a double slash")
    void get_basePathWithTrailingSlash_sendsWithoutDoubleSlash() {
        // GIVEN
        properties.setBasePath("/api/llm/");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));

        // WHEN
        String body = newClient().get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("[]", body);
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL)));
    }
    @Test
    @DisplayName("Each route group is called with the token of its own scope")
    void get_routesOfDifferentGroups_sendTheTokenOfEachScope() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, INSTITUTIONAL_SCOPE)).thenReturn("tok-inst");
        when(tokenProvider.tokenFor(AUDIENCE, ASSIGNMENT_SCOPE)).thenReturn("tok-assign");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));
        gateway.stubFor(get(urlEqualTo(PROFILE_URL)).willReturn(okJson("{}")));
        gateway.stubFor(get(urlEqualTo(ASSIGNMENT_URL)).willReturn(okJson("{}")));
        RestClient client = newClient();

        // WHEN
        client.get().uri(MODELS_PATH).retrieve().toBodilessEntity();
        client.get().uri(PROFILE_PATH).retrieve().toBodilessEntity();
        client.get().uri(ASSIGNMENT_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL)).withHeader("Authorization", equalTo("Bearer tok-1")));
        gateway.verify(getRequestedFor(urlEqualTo(PROFILE_URL))
                .withHeader("Authorization", equalTo("Bearer tok-inst")));
        gateway.verify(getRequestedFor(urlEqualTo(ASSIGNMENT_URL))
                .withHeader("Authorization", equalTo("Bearer tok-assign")));
    }

    @Test
    @DisplayName("A 401 on one route group renews only the token of that scope")
    void get_peerRejectsInstitutionalToken_renewsOnlyThatScope() {
        // GIVEN
        when(tokenProvider.tokenFor(AUDIENCE, INSTITUTIONAL_SCOPE)).thenReturn("tok-old", "tok-new");
        gateway.stubFor(get(urlEqualTo(PROFILE_URL)).withHeader("Authorization", equalTo("Bearer tok-old"))
                .willReturn(aResponse().withStatus(401)));
        gateway.stubFor(get(urlEqualTo(PROFILE_URL)).withHeader("Authorization", equalTo("Bearer tok-new"))
                .willReturn(okJson("{}")));

        // WHEN
        String body = newClient().get().uri(PROFILE_PATH).retrieve().body(String.class);

        // THEN
        assertEquals("{}", body);
        verify(tokenProvider).invalidate(AUDIENCE, INSTITUTIONAL_SCOPE);
        verify(tokenProvider, never()).invalidate(AUDIENCE, SCOPE);
    }

    @Test
    @DisplayName("A configured scope replaces the default of its route group")
    void get_configuredGoldenSetScope_requestsTheConfiguredScope() {
        // GIVEN
        properties.getScopes().setGoldenSet("custom.golden-set");
        when(tokenProvider.tokenFor(AUDIENCE, "custom.golden-set")).thenReturn("tok-custom");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));

        // WHEN
        newClient().get().uri(MODELS_PATH).retrieve().toBodilessEntity();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL))
                .withHeader("Authorization", equalTo("Bearer tok-custom")));
    }

    @Test
    @DisplayName("A null Gateway base URL is treated as empty and the absolute base path resolves the request")
    void create_nullGatewayBaseUrl_buildsTheClient() {
        // GIVEN an absolute base path so the joined base URL stays absolute
        properties.setBasePath(gateway.baseUrl() + "/api/llm");
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("[]")));

        // WHEN
        RestClient client = T07RestClientFactory.create(RestClient.builder(), null, properties, tokenProvider);
        String body = client.get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN the client is built and the call targets the host of the absolute base path
        assertNotNull(client);
        assertEquals("[]", body);
        gateway.verify(getRequestedFor(urlEqualTo(MODELS_URL)));
    }

    @Test
    @DisplayName("An empty base path does not add a path to the Gateway base URL")
    void create_emptyBasePath_keepsTheGatewayBaseUrl() {
        // GIVEN the base path is emptied out
        properties.setBasePath("");
        gateway.stubFor(get(urlEqualTo(MODELS_PATH)).willReturn(okJson("[]")));

        // WHEN
        String body = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(), properties, tokenProvider)
                .get().uri(MODELS_PATH).retrieve().body(String.class);

        // THEN the request still resolves under the Gateway base URL
        assertEquals("[]", body);
    }
}
