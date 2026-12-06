package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The verification call goes through the gateway with the service token of the
 * agreed audience and scope, sends the installation id and organization, and translates
 * every terminal or transient failure into a stable safe code.
 */
class GatewayGitHubAppInstallationVerifierTest {

    private static final String GATEWAY = "http://gateway";

    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";

    private static final long INSTALLATION_ID = 123456789L;

    private static final String ORGANIZATION_ID = TestOrganization.ID.toString();

    private static final String VERIFY_PATH =
            GATEWAY + "/api/practical-challenge/internal/github/app-installations/" + INSTALLATION_ID
                    + "?organization_id=" + ORGANIZATION_ID;

    private static final String AUDIENCE = "practical-challenge-service";

    private static final String SCOPE = "practical-challenge.github.installation.verify";

    private static final String VALID_BODY = "{\"installation_id\":" + INSTALLATION_ID
            + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\"}";

    private MockRestServiceServer server;

    private RestClient restClient;

    private GatewayGitHubAppInstallationVerifier client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        ServiceTokenProvider tokenProvider = ServiceTokenProviderFixtures.http(restClient, TOKEN_PATH);
        client = new GatewayGitHubAppInstallationVerifier(restClient, tokenProvider);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    private void expectTokenRequest() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.client_id").value("course-service"))
                .andExpect(jsonPath("$.grant_type").value("client_credentials"))
                .andExpect(jsonPath("$.scope").value(SCOPE))
                .andExpect(jsonPath("$.audience").value(AUDIENCE))
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_ID))
                .andRespond(withSuccess(
                        "{\"access_token\":\"" + ServiceTokenProviderFixtures.ACCESS_TOKEN
                                + "\",\"token_type\":\"Bearer\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }

    private void expectVerificationSuccess(String body) {
        server.expect(once(), requestTo(VERIFY_PATH))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectProblem(HttpStatus status, String body) {
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withStatus(status)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(body));
    }

    @Test
    void isTheOnlyImplementationWithoutAnyClientProperty() {
        new ApplicationContextRunner()
                .withUserConfiguration(GatewayGitHubAppInstallationVerifier.class)
                .withBean(RestClient.class, () -> RestClient.create(GATEWAY))
                .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class))
                .withPropertyValues("app.client-id=course-service")
                .run(context -> {
                    assertThat(context).hasSingleBean(GitHubAppInstallationVerifier.class);
                    assertThat(context.getBean(GitHubAppInstallationVerifier.class))
                            .isInstanceOf(GatewayGitHubAppInstallationVerifier.class);
                });
    }

    @Test
    void returnsTheVerifiedInstallation() {
        expectTokenRequest();
        expectVerificationSuccess(VALID_BODY);

        VerifiedGitHubAppInstallationDto verified = client.verify(INSTALLATION_ID, TestOrganization.ID);

        assertEquals(INSTALLATION_ID, verified.installationId());
        assertEquals("canonical-org", verified.organization());
        assertEquals("Organization", verified.targetType());
    }

    @Test
    void rejectsMissingOrganizationBeforeCallingPracticalChallenges() {
        GitHubAppInstallationVerificationException exception = assertThrows(
                GitHubAppInstallationVerificationException.class,
                () -> client.verify(INSTALLATION_ID, null));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        assertEquals(GatewayGitHubAppInstallationVerifier.CODE_ORGANIZATION_REQUIRED, exception.getCode());
    }

    @Test
    void sendsTheInstallationIdOrganizationAndServiceToken() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andExpect(request -> {
                    assertThat(request.getURI().getQuery()).isEqualTo("organization_id=" + ORGANIZATION_ID);
                    assertThat(request.getHeaders().getFirst("X-Cohort-Id")).isNull();
                    assertThat(request.getHeaders().getFirst("X-User-Id")).isNull();
                })
                .andRespond(withSuccess(VALID_BODY, MediaType.APPLICATION_JSON));

        client.verify(INSTALLATION_ID, TestOrganization.ID);
    }

    @Test
    void reusesTheTokenWhileItIsStillValid() {
        expectTokenRequest();
        expectVerificationSuccess(VALID_BODY);
        expectVerificationSuccess(VALID_BODY);

        client.verify(INSTALLATION_ID, TestOrganization.ID);
        client.verify(INSTALLATION_ID, TestOrganization.ID);
    }

    @Test
    void mapsBadRequestToTerminalInvalidId() {
        expectTokenRequest();
        expectProblem(HttpStatus.BAD_REQUEST, "{\"code\":\"installation_id_invalid\"}");

        assertFailure(HttpStatus.BAD_REQUEST, "installation_id_invalid", false);
    }

    @Test
    void mapsNotFoundToTerminalNotOwnedInstallation() {
        expectTokenRequest();
        expectProblem(HttpStatus.NOT_FOUND, "{\"code\":\"installation_not_found_for_app\"}");

        assertFailure(HttpStatus.NOT_FOUND, "installation_not_found_for_app", false);
    }

    @Test
    void mapsUnprocessableEntityToTerminalNonOrganizationTarget() {
        expectTokenRequest();
        expectProblem(HttpStatus.UNPROCESSABLE_ENTITY,
                "{\"code\":\"installation_target_not_organization\"}");

        assertFailure(HttpStatus.UNPROCESSABLE_ENTITY, "installation_target_not_organization", false);
    }

    @Test
    void mapsGatewayUnauthorizedToRetryableAuthFailure() {
        expectTokenRequest();
        expectProblem(HttpStatus.UNAUTHORIZED,
                "{\"code\":\"raw-upstream\",\"detail\":\"raw-upstream-secret\"}");

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.BAD_GATEWAY, "verification_service_auth_failed", true);
        assertThat(failure.getMessage()).doesNotContain("raw-upstream-secret");
    }

    @Test
    void mapsGatewayForbiddenToRetryableAuthFailure() {
        expectTokenRequest();
        expectProblem(HttpStatus.FORBIDDEN, "{\"code\":\"raw-upstream\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "verification_service_auth_failed", true);
    }

    @Test
    void mapsRateLimitToRetryableWithRetryAfter() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .header(HttpHeaders.RETRY_AFTER, "120")
                        .body("{\"code\":\"github_rate_limited\"}"));

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", true);
        assertEquals("120", failure.getRetryAfter());
    }

    @Test
    void keepsAValidHttpDateRetryAfter() {
        expectTokenRequest();
        expectRateLimitWithRetryAfter("Wed, 21 Oct 2026 07:28:00 GMT");

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", true);
        assertEquals("Wed, 21 Oct 2026 07:28:00 GMT", failure.getRetryAfter());
    }

    @Test
    void keepsANonNegativeNumericRetryAfter() {
        expectTokenRequest();
        expectRateLimitWithRetryAfter("0");

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", true);
        assertEquals("0", failure.getRetryAfter());
    }

    @Test
    void ignoresANegativeRetryAfter() {
        expectTokenRequest();
        expectRateLimitWithRetryAfter("-1");

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", true);
        assertThat(failure.getRetryAfter()).isNull();
    }

    @Test
    void ignoresAnInvalidRetryAfter() {
        expectTokenRequest();
        expectRateLimitWithRetryAfter("tomorrow");

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", true);
        assertThat(failure.getRetryAfter()).isNull();
    }

    private void expectRateLimitWithRetryAfter(String retryAfter) {
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .header(HttpHeaders.RETRY_AFTER, retryAfter)
                        .body("{\"code\":\"github_rate_limited\"}"));
    }

    @Test
    void mapsProviderAuthenticationFailureAsRetryable() {
        expectTokenRequest();
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE,
                "{\"code\":\"github_app_authentication_failed\"}");

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_app_authentication_failed", true);
    }

    @Test
    void mapsProviderUnavailableAsRetryable() {
        expectTokenRequest();
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE,
                "{\"code\":\"github_unavailable\"}");

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", true);
    }

    @Test
    void mapsUnknownServiceUnavailableAsRetryableUnavailable() {
        expectTokenRequest();
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE, "<html>gateway down</html>");

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", true);
    }

    @Test
    void mapsBadGatewayToRetryableInvalidResponse() {
        expectTokenRequest();
        expectProblem(HttpStatus.BAD_GATEWAY,
                "{\"code\":\"github_installation_response_invalid\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void mapsServerErrorToRetryableUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH)).andRespond(withServerError());

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", true);
    }

    @Test
    void mapsTimeoutToRetryableUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", true);
    }

    @Test
    void mapsConnectionFailureToRetryableUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withException(new IOException("connection refused")));

        assertFailure(HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", true);
    }

    @Test
    void mapsMalformedJsonToRetryableInvalidResponse() {
        expectTokenRequest();
        expectVerificationSuccess("{not-json");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void mapsAnEmptyBodyToRetryableInvalidResponse() {
        expectTokenRequest();
        server.expect(once(), requestTo(VERIFY_PATH)).andRespond(withSuccess());

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void mapsAMismatchedInstallationIdToRetryableInvalidResponse() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":987654321,\"organization\":\"canonical-org\","
                + "\"target_type\":\"Organization\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void mapsABlankOrganizationToRetryableInvalidResponse() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"  \",\"target_type\":\"Organization\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void rejectsAnOrganizationLongerThanThePersistenceLimit() {
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID))
                .thenReturn(ServiceTokenProviderFixtures.ACCESS_TOKEN);
        client = new GatewayGitHubAppInstallationVerifier(restClient, tokenProvider);
        String organization = "x".repeat(201);
        String body = "{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"" + organization + "\",\"target_type\":\"Organization\"}";
        expectVerificationSuccess(body);

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);

        assertThat(failure.getMessage())
                .isEqualTo("La respuesta de verificación de la instalación no es válida.")
                .doesNotContain(organization, body, ServiceTokenProviderFixtures.ACCESS_TOKEN, "un-secreto");
        assertThat(failure.getCause()).isNull();
        verify(tokenProvider).token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID);
    }

    @Test
    void rejectsAnOrganizationOverTheLimitAfterTrimming() {
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID))
                .thenReturn(ServiceTokenProviderFixtures.ACCESS_TOKEN);
        client = new GatewayGitHubAppInstallationVerifier(restClient, tokenProvider);
        String organization = "x".repeat(201);
        String body = "{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"  " + organization + "  \",\"target_type\":\"Organization\"}";
        expectVerificationSuccess(body);

        GitHubAppInstallationVerificationException failure =
                assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);

        assertThat(failure.getMessage())
                .isEqualTo("La respuesta de verificación de la instalación no es válida.")
                .doesNotContain(organization, body, ServiceTokenProviderFixtures.ACCESS_TOKEN, "un-secreto");
        assertThat(failure.getCause()).isNull();
        verify(tokenProvider).token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID);
    }

    @Test
    void acceptsAnOrganizationAtThePersistenceLimit() {
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID))
                .thenReturn(ServiceTokenProviderFixtures.ACCESS_TOKEN);
        client = new GatewayGitHubAppInstallationVerifier(restClient, tokenProvider);
        String organization = "x".repeat(200);
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"" + organization + "\",\"target_type\":\"Organization\"}");

        VerifiedGitHubAppInstallationDto verified = client.verify(INSTALLATION_ID, TestOrganization.ID);

        assertEquals(new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, organization, "Organization"), verified);
        verify(tokenProvider).token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID);
    }

    @Test
    void appliesThePersistenceLimitToTheTrimmedOrganization() {
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID))
                .thenReturn(ServiceTokenProviderFixtures.ACCESS_TOKEN);
        client = new GatewayGitHubAppInstallationVerifier(restClient, tokenProvider);
        String organization = "x".repeat(200);
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"  " + organization + "  \",\"target_type\":\"Organization\"}");

        VerifiedGitHubAppInstallationDto verified = client.verify(INSTALLATION_ID, TestOrganization.ID);

        assertEquals(new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, organization, "Organization"), verified);
        verify(tokenProvider).token(AUDIENCE, java.util.List.of(SCOPE), null, TestOrganization.ID);
    }

    @Test
    void mapsAMissingTargetTypeToRetryableInvalidResponse() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void mapsAUserTargetToTerminalNonOrganizationTarget() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"User\"}");

        assertFailure(HttpStatus.UNPROCESSABLE_ENTITY, "installation_target_not_organization", false);
    }

    @Test
    void mapsACaseVariantTargetToTerminalNonOrganizationTarget() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"organization\"}");

        assertFailure(HttpStatus.UNPROCESSABLE_ENTITY, "installation_target_not_organization", false);
    }

    @Test
    void rejectsCamelCaseWireNames() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installationId\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"targetType\":\"Organization\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void rejectsUnexpectedWireProperties() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\","
                + "\"repositories\":[\"secret\"]}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void rejectsANonNumericInstallationId() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":\"" + INSTALLATION_ID
                + "\",\"organization\":\"canonical-org\",\"target_type\":\"Organization\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void rejectsANonTextOrganization() {
        expectTokenRequest();
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":42,\"target_type\":\"Organization\"}");

        assertFailure(HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", true);
    }

    @Test
    void aFailedTokenRequestIsRetryableAuthFailure() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertFailure(HttpStatus.BAD_GATEWAY, "verification_service_auth_failed", true);
    }

    @Test
    void aTokenResponseWithoutAccessTokenIsRetryableAuthFailure() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertFailure(HttpStatus.BAD_GATEWAY, "verification_service_auth_failed", true);
    }

    private GitHubAppInstallationVerificationException assertFailure(
            HttpStatus status, String code, boolean retryable) {
        GitHubAppInstallationVerificationException failure = assertThrows(
                GitHubAppInstallationVerificationException.class,
                () -> client.verify(INSTALLATION_ID, TestOrganization.ID));
        assertEquals(status, failure.getStatus());
        assertEquals(code, failure.getCode());
        assertEquals(retryable, failure.isRetryable());
        assertThat(failure.getMessage()).isNotBlank();
        return failure;
    }
}
