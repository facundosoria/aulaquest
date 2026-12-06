package com.utn.socialnotifications.chat.retention.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProviderImpl;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyUnavailableException;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Unit tests verifying {@link HttpGlobalParameterClient} and contract alignment with Backoffice (NOT-003).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class HttpGlobalParameterClientTest {

    private static final String BASE_URL = "http://gateway:9000/api/backoffice/parameters";
    private static final String AUDIENCE = "backoffice-service";
    private static final String SCOPE = "backoffice.parameters.read";
    private static final UUID ORG_A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID ORG_B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");

    private RestTemplate restTemplate;
    private MockRestServiceServer mockServer;
    private ServiceTokenProvider tokenProvider;
    private HttpGlobalParameterClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        mockServer = MockRestServiceServer.createServer(restTemplate);
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpGlobalParameterClient(BASE_URL, AUDIENCE, SCOPE, restTemplate, tokenProvider);
    }

    @Test
    @DisplayName("200 OK: reads the effective value of the organization with a token issued for it")
    void successfulParameterFetch() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("mock-token-a");

        mockServer.expect(requestTo(BASE_URL + "/PAR-16/effective?organization_id=" + ORG_A))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer mock-token-a"))
                .andExpect(header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andRespond(withSuccess(
                        "{\"key\":\"PAR-16\",\"value\":\"5\",\"unit\":\"YEARS\"}",
                        MediaType.APPLICATION_JSON
                ));

        final Optional<GlobalParameterResponse> result = client.getParameter("PAR-16", ORG_A);

        mockServer.verify();
        assertThat(result).isPresent();
        assertThat(result.get().key()).isEqualTo("PAR-16");
        assertThat(result.get().value()).isEqualTo("5");
        assertThat(result.get().unit()).isEqualTo("YEARS");
        verify(tokenProvider, never()).token(AUDIENCE, List.of(SCOPE), null, ORG_B);
    }

    @Test
    @DisplayName("each organization reads with its own token and its own comparative query")
    void organizationsDoNotShareTokens() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("token-a");
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_B)).thenReturn("token-b");
        mockServer.expect(requestTo(BASE_URL + "/PAR-17/effective?organization_id=" + ORG_A))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                .andRespond(withSuccess("{\"key\":\"PAR-17\",\"value\":\"90\",\"unit\":\"DAYS\"}",
                        MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(BASE_URL + "/PAR-17/effective?organization_id=" + ORG_B))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-b"))
                .andRespond(withSuccess("{\"key\":\"PAR-17\",\"value\":\"30\",\"unit\":\"DAYS\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.getParameter("PAR-17", ORG_A)).hasValueSatisfying(p -> assertThat(p.value()).isEqualTo("90"));
        assertThat(client.getParameter("PAR-17", ORG_B)).hasValueSatisfying(p -> assertThat(p.value()).isEqualTo("30"));
        mockServer.verify();
    }

    @Test
    @DisplayName("Trailing slash in endpoint is handled without duplicate slashes")
    void trailingSlashInEndpointHandledCorrectly() {
        final HttpGlobalParameterClient clientWithSlash = new HttpGlobalParameterClient(
                BASE_URL + "/", AUDIENCE, SCOPE, restTemplate, tokenProvider);
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("token-a");
        mockServer.expect(requestTo(BASE_URL + "/PAR-16/effective?organization_id=" + ORG_A))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"key\":\"PAR-16\",\"value\":\"3\",\"unit\":\"YEARS\"}",
                        MediaType.APPLICATION_JSON));

        final Optional<GlobalParameterResponse> result = clientWithSlash.getParameter("PAR-16", ORG_A);

        mockServer.verify();
        assertThat(result).isPresent();
        assertThat(result.get().value()).isEqualTo("3");
    }

    @Test
    @DisplayName("404 Not Found returns Optional.empty()")
    void notFoundReturnsEmpty() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("t");
        mockServer.expect(requestTo(BASE_URL + "/PAR-99/effective?organization_id=" + ORG_A))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        final Optional<GlobalParameterResponse> result = client.getParameter("PAR-99", ORG_A);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("500 Internal Server Error returns Optional.empty() without throwing")
    void serverErrorReturnsEmpty() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("t");
        mockServer.expect(requestTo(BASE_URL + "/PAR-16/effective?organization_id=" + ORG_A))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        final Optional<GlobalParameterResponse> result = client.getParameter("PAR-16", ORG_A);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("503 Service Unavailable with problem response returns Optional.empty()")
    void serviceUnavailableReturnsEmpty() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("t");
        mockServer.expect(requestTo(BASE_URL + "/PAR-16/effective?organization_id=" + ORG_A))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"title\":\"Service Unavailable\",\"detail\":\"Backoffice down\"}"));

        final Optional<GlobalParameterResponse> result = client.getParameter("PAR-16", ORG_A);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("a token that cannot be issued returns Optional.empty() and never calls Backoffice")
    void tokenFailureReturnsEmpty() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A))
                .thenThrow(new ServiceTokenUnavailableException());

        assertThat(client.getParameter("PAR-16", ORG_A)).isEmpty();
        mockServer.verify();
    }

    @Test
    @DisplayName("Property accessors reflect configured Backoffice endpoint, audience and scope")
    void propertiesAccessorReflectsConfiguredParameters() {
        assertThat(client.endpoint()).isEqualTo(BASE_URL);
        assertThat(client.audience()).isEqualTo(AUDIENCE);
        assertThat(client.scope()).isEqualTo(SCOPE);
    }

    @Test
    @DisplayName("RetentionPolicyProvider integrates with HttpGlobalParameterClient and loads PAR-16 / PAR-17")
    void retentionPolicyProviderLoadsParametersFromBackoffice() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("token-a");
        mockServer.expect(requestTo(BASE_URL + "/" + RetentionPolicyProvider.PARAM_RETENTION_PERIOD
                        + "/effective?organization_id=" + ORG_A))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                .andRespond(withSuccess("{\"key\":\"PAR-16\",\"value\":\"5\",\"unit\":\"YEARS\"}",
                        MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(BASE_URL + "/" + RetentionPolicyProvider.PARAM_WARNING_WINDOW
                        + "/effective?organization_id=" + ORG_A))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                .andRespond(withSuccess("{\"key\":\"PAR-17\",\"value\":\"90\",\"unit\":\"DAYS\"}",
                        MediaType.APPLICATION_JSON));

        final RetentionPolicyProviderImpl policyProvider = new RetentionPolicyProviderImpl(client);

        assertThat(policyProvider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(5));
        assertThat(policyProvider.warningWindow(ORG_A)).isEqualTo(Period.ofDays(90));
        mockServer.verify();
    }

    @Test
    @DisplayName("RetentionPolicyProvider fails fast when Backoffice communication fails instead of assuming defaults")
    void retentionPolicyFailsFastWhenBackofficeFails() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORG_A)).thenReturn("token-a");
        mockServer.expect(requestTo(BASE_URL + "/" + RetentionPolicyProvider.PARAM_RETENTION_PERIOD
                        + "/effective?organization_id=" + ORG_A))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        final RetentionPolicyProviderImpl policyProvider = new RetentionPolicyProviderImpl(client);

        assertThatThrownBy(() -> policyProvider.retentionPeriod(ORG_A))
                .isInstanceOf(RetentionPolicyUnavailableException.class)
                .hasMessageContaining("PAR-16")
                .hasMessageContaining(ORG_A.toString());
        mockServer.verify();
    }

    @Test
    @DisplayName("Autowired constructor builds client with RestTemplateBuilder")
    void autowiredConstructorUsesRestTemplateBuilder() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        final HttpGlobalParameterClient autowiredClient = new HttpGlobalParameterClient(
                BASE_URL, AUDIENCE, SCOPE, 1500L, builder, tokenProvider);
        assertThat(autowiredClient).isNotNull();
    }
}
