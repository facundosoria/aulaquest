package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.twice;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The verification call goes through the Gateway with the service token of the
 * agreed audience and scope, sends only the installation id, and translates
 * every terminal or transient failure into a stable safe code.
 */
@Tag("unit")
@DisplayName("GatewayGitInstallationVerifier")
class GatewayGitInstallationVerifierTest {

    private static final String GATEWAY = "http://gateway";

    private static final long INSTALLATION_ID = 123456789L;

    private static final String VERIFY_PATH =
            GATEWAY + "/api/practical-challenge/internal/github/app-installations/" + INSTALLATION_ID;

    private static final String VALID_BODY = "{\"installation_id\":" + INSTALLATION_ID
            + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\"}";

    private MockRestServiceServer server;

    private ServiceTokenProvider tokenProvider;

    private GatewayGitInstallationVerifier client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor(GatewayGitInstallationVerifier.TARGET_AUDIENCE,
                GatewayGitInstallationVerifier.VERIFY_SCOPE)).thenReturn("token-1");
        RestClient restClient = builder
                .requestInterceptor(new ServiceTokenInterceptor(tokenProvider,
                        GatewayGitInstallationVerifier.TARGET_AUDIENCE,
                        GatewayGitInstallationVerifier.VERIFY_SCOPE))
                .build();
        client = new GatewayGitInstallationVerifier(restClient);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    private void expectVerificationSuccess(String body) {
        server.expect(once(), requestTo(VERIFY_PATH))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-1"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectProblem(HttpStatus status, String body) {
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withStatus(status)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(body));
    }

    @Test
    @DisplayName("verify canonical response returns the verified installation")
    void verify_canonicalResponse_returnsVerifiedInstallation() {
        // GIVEN
        expectVerificationSuccess(VALID_BODY);

        // WHEN
        VerifiedGitInstallationDto verified = client.verify(INSTALLATION_ID);

        // THEN
        assertEquals(INSTALLATION_ID, verified.getInstallationId());
        assertEquals("canonical-org", verified.getOrganization());
        assertEquals("Organization", verified.getTargetType());
    }

    @Test
    @DisplayName("verify sends only the installation id and the service token")
    void verify_anyCall_sendsOnlyTheInstallationIdAndToken() {
        // GIVEN
        server.expect(once(), requestTo(VERIFY_PATH))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-1"))
                .andExpect(request -> {
                    assertThat(request.getURI().getQuery()).isNull();
                    assertThat(request.getHeaders().getFirst("X-User-Id")).isNull();
                    assertThat(request.getHeaders().getFirst("X-User-Roles")).isNull();
                })
                .andRespond(withSuccess(VALID_BODY, MediaType.APPLICATION_JSON));

        // WHEN
        client.verify(INSTALLATION_ID);

        // THEN: the expectations above already assert the path, method and token.
    }

    @Test
    @DisplayName("verify rejects a non-positive id before any request")
    void verify_nonPositiveId_rejectsWithoutAnyRequest() {
        // GIVEN / WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(0L), HttpStatus.BAD_REQUEST,
                GatewayGitInstallationVerifier.CODE_INVALID_ID, false);

        // THEN
        assertThat(failure.getMessage()).isNotBlank();
        verifyNoInteractions(tokenProvider);
    }

    @Test
    @DisplayName("verify maps 400 to a terminal invalid id")
    void verify_badRequest_returnsTerminalInvalidId() {
        // GIVEN
        expectProblem(HttpStatus.BAD_REQUEST, "{\"code\":\"installation_id_invalid\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_REQUEST,
                GatewayGitInstallationVerifier.CODE_INVALID_ID, false);
    }

    @Test
    @DisplayName("verify maps 404 to a terminal installation not found")
    void verify_notFound_returnsTerminalNotFound() {
        // GIVEN
        expectProblem(HttpStatus.NOT_FOUND, "{\"code\":\"installation_not_found_for_app\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.NOT_FOUND,
                GatewayGitInstallationVerifier.CODE_NOT_FOUND, false);
    }

    @Test
    @DisplayName("verify maps 422 to a terminal non-organization target")
    void verify_unprocessableEntity_returnsTerminalNonOrganization() {
        // GIVEN
        expectProblem(HttpStatus.UNPROCESSABLE_ENTITY,
                "{\"code\":\"installation_target_not_organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.UNPROCESSABLE_ENTITY,
                GatewayGitInstallationVerifier.CODE_NOT_ORGANIZATION, false);
    }

    @Test
    @DisplayName("verify maps a persistent 401 to a retryable service auth failure without leaking the body")
    void verify_unauthorized_returnsRetryableAuthFailureWithoutLeakingBody() {
        // GIVEN
        server.expect(twice(), requestTo(VERIFY_PATH))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"code\":\"raw-upstream\",\"detail\":\"raw-upstream-secret\"}"));

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_SERVICE_AUTH_FAILED, true);

        // THEN
        assertThat(failure.getMessage()).doesNotContain("raw-upstream-secret");
    }

    @Test
    @DisplayName("verify maps 403 to a retryable service auth failure")
    void verify_forbidden_returnsRetryableAuthFailure() {
        // GIVEN
        expectProblem(HttpStatus.FORBIDDEN, "{\"code\":\"raw-upstream\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_SERVICE_AUTH_FAILED, true);
    }

    @Test
    @DisplayName("verify keeps a numeric Retry-After from a rate limit")
    void verify_rateLimitedWithNumericRetryAfter_keepsRetryAfter() {
        // GIVEN
        expectRateLimitWithRetryAfter("120");

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_RATE_LIMITED, true);

        // THEN
        assertEquals("120", failure.getRetryAfter());
    }

    @Test
    @DisplayName("verify keeps zero as a valid Retry-After")
    void verify_rateLimitedWithZeroRetryAfter_keepsZero() {
        // GIVEN
        expectRateLimitWithRetryAfter("0");

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_RATE_LIMITED, true);

        // THEN
        assertEquals("0", failure.getRetryAfter());
    }

    @Test
    @DisplayName("verify keeps a valid HTTP-date Retry-After")
    void verify_rateLimitedWithHttpDateRetryAfter_keepsDate() {
        // GIVEN
        expectRateLimitWithRetryAfter("Wed, 21 Oct 2026 07:28:00 GMT");

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_RATE_LIMITED, true);

        // THEN
        assertEquals("Wed, 21 Oct 2026 07:28:00 GMT", failure.getRetryAfter());
    }

    @Test
    @DisplayName("verify drops a negative Retry-After")
    void verify_rateLimitedWithNegativeRetryAfter_dropsRetryAfter() {
        // GIVEN
        expectRateLimitWithRetryAfter("-1");

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_RATE_LIMITED, true);

        // THEN
        assertThat(failure.getRetryAfter()).isNull();
    }

    @Test
    @DisplayName("verify drops an invalid Retry-After")
    void verify_rateLimitedWithInvalidRetryAfter_dropsRetryAfter() {
        // GIVEN
        expectRateLimitWithRetryAfter("tomorrow");

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_RATE_LIMITED, true);

        // THEN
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
    @DisplayName("verify maps a provider authentication failure as retryable")
    void verify_providerAuthenticationFailure_returnsRetryableAppAuthFailure() {
        // GIVEN
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE,
                "{\"code\":\"github_app_authentication_failed\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_APP_AUTH_FAILED, true);
    }

    @Test
    @DisplayName("verify maps a provider outage as retryable")
    void verify_providerUnavailable_returnsRetryableUnavailable() {
        // GIVEN
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"github_unavailable\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_UNAVAILABLE, true);
    }

    @Test
    @DisplayName("verify maps an unknown 503 to retryable unavailable")
    void verify_unknownServiceUnavailable_returnsRetryableUnavailable() {
        // GIVEN
        expectProblem(HttpStatus.SERVICE_UNAVAILABLE, "<html>gateway down</html>");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_UNAVAILABLE, true);
    }

    @Test
    @DisplayName("verify maps 502 to a retryable invalid response")
    void verify_badGateway_returnsRetryableInvalidResponse() {
        // GIVEN
        expectProblem(HttpStatus.BAD_GATEWAY,
                "{\"code\":\"github_installation_response_invalid\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify maps a server error to retryable unavailable")
    void verify_serverError_returnsRetryableUnavailable() {
        // GIVEN
        server.expect(once(), requestTo(VERIFY_PATH)).andRespond(withServerError());

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_UNAVAILABLE, true);
    }

    @Test
    @DisplayName("verify maps a timeout to retryable unavailable")
    void verify_timeout_returnsRetryableUnavailable() {
        // GIVEN
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_UNAVAILABLE, true);
    }

    @Test
    @DisplayName("verify maps a connection failure to retryable unavailable")
    void verify_connectionFailure_returnsRetryableUnavailable() {
        // GIVEN
        server.expect(once(), requestTo(VERIFY_PATH))
                .andRespond(withException(new IOException("connection refused")));

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.SERVICE_UNAVAILABLE,
                GatewayGitInstallationVerifier.CODE_UNAVAILABLE, true);
    }

    @Test
    @DisplayName("verify maps an expected client failure to a retryable invalid response")
    void verify_expectedClientFailure_returnsRetryableInvalidResponse() {
        // GIVEN
        RestClient failing = RestClient.builder()
                .baseUrl(GATEWAY)
                .requestInterceptor((request, body, execution) -> {
                    throw new RestClientException("upstream body could not be read");
                })
                .build();
        GatewayGitInstallationVerifier failingClient = new GatewayGitInstallationVerifier(failing);

        // WHEN / THEN
        assertFailure(() -> failingClient.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify propagates an unexpected runtime failure unchanged")
    void verify_unexpectedRuntimeFailure_propagatesUnchanged() {
        // GIVEN
        IllegalStateException programmingBug = new IllegalStateException("programming bug");
        RestClient broken = RestClient.builder()
                .baseUrl(GATEWAY)
                .requestInterceptor((request, body, execution) -> {
                    throw programmingBug;
                })
                .build();
        GatewayGitInstallationVerifier brokenClient = new GatewayGitInstallationVerifier(broken);

        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> brokenClient.verify(INSTALLATION_ID));

        // THEN
        assertThat(failure).isSameAs(programmingBug);
    }

    @Test
    @DisplayName("verify maps malformed JSON to a retryable invalid response")
    void verify_malformedJson_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{not-json");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify maps an empty body to a retryable invalid response")
    void verify_emptyBody_returnsRetryableInvalidResponse() {
        // GIVEN
        server.expect(once(), requestTo(VERIFY_PATH)).andRespond(withSuccess());

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify rejects a mismatched installation id")
    void verify_mismatchedId_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":987654321,\"organization\":\"canonical-org\","
                + "\"target_type\":\"Organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify rejects a blank organization")
    void verify_blankOrganization_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"  \",\"target_type\":\"Organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify rejects an organization longer than the persistence limit without leaking it")
    void verify_organizationOverLimit_returnsRetryableInvalidResponseWithoutLeakingIt() {
        // GIVEN
        String organization = "x".repeat(101);
        String body = "{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"" + organization + "\",\"target_type\":\"Organization\"}";
        expectVerificationSuccess(body);

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);

        // THEN
        assertThat(failure.getMessage()).doesNotContain(organization, body, "token-1");
    }

    @Test
    @DisplayName("verify accepts an organization at the persistence limit")
    void verify_organizationAtLimit_returnsVerifiedInstallation() {
        // GIVEN
        String organization = "x".repeat(100);
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"" + organization + "\",\"target_type\":\"Organization\"}");

        // WHEN
        VerifiedGitInstallationDto verified = client.verify(INSTALLATION_ID);

        // THEN
        assertEquals(organization, verified.getOrganization());
    }

    @Test
    @DisplayName("verify trims the organization before applying the persistence limit")
    void verify_organizationWithSpaces_returnsTrimmedOrganization() {
        // GIVEN
        String organization = "x".repeat(100);
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"  " + organization + "  \",\"target_type\":\"Organization\"}");

        // WHEN
        VerifiedGitInstallationDto verified = client.verify(INSTALLATION_ID);

        // THEN
        assertEquals(organization, verified.getOrganization());
    }

    @Test
    @DisplayName("verify rejects a missing target type")
    void verify_missingTargetType_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify rejects a user target as non-organization")
    void verify_userTarget_returnsTerminalNonOrganization() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"User\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.UNPROCESSABLE_ENTITY,
                GatewayGitInstallationVerifier.CODE_NOT_ORGANIZATION, false);
    }

    @Test
    @DisplayName("verify rejects a case variant target as non-organization")
    void verify_caseVariantTarget_returnsTerminalNonOrganization() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.UNPROCESSABLE_ENTITY,
                GatewayGitInstallationVerifier.CODE_NOT_ORGANIZATION, false);
    }

    @Test
    @DisplayName("verify rejects camelCase wire names")
    void verify_camelCaseWireNames_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installationId\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"targetType\":\"Organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify ignores unknown wire properties")
    void verify_unexpectedProperty_returnsVerifiedInstallation() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\","
                + "\"repositories\":[\"secret\"]}");

        // WHEN
        VerifiedGitInstallationDto verified = client.verify(INSTALLATION_ID);

        // THEN
        assertEquals(INSTALLATION_ID, verified.getInstallationId());
        assertEquals("canonical-org", verified.getOrganization());
        assertEquals("Organization", verified.getTargetType());
    }

    @Test
    @DisplayName("verify ignores extra fields of any type before and after the required ones")
    void verify_extraFieldsOfAnyType_returnsVerifiedInstallation() {
        // GIVEN
        expectVerificationSuccess("{\"schema_version\":2,\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\","
                + "\"account\":{\"login\":\"canonical-org\"},\"permissions\":null}");

        // WHEN
        VerifiedGitInstallationDto verified = client.verify(INSTALLATION_ID);

        // THEN
        assertEquals(INSTALLATION_ID, verified.getInstallationId());
        assertEquals("canonical-org", verified.getOrganization());
        assertEquals("Organization", verified.getTargetType());
    }

    @Test
    @DisplayName("verify rejects a non-numeric installation id")
    void verify_nonNumericId_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":\"" + INSTALLATION_ID
                + "\",\"organization\":\"canonical-org\",\"target_type\":\"Organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify rejects a non-text organization")
    void verify_nonTextOrganization_returnsRetryableInvalidResponse() {
        // GIVEN
        expectVerificationSuccess("{\"installation_id\":" + INSTALLATION_ID
                + ",\"organization\":42,\"target_type\":\"Organization\"}");

        // WHEN / THEN
        assertFailure(() -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_RESPONSE_INVALID, true);
    }

    @Test
    @DisplayName("verify maps a service token failure to a retryable auth failure")
    void verify_serviceTokenFailure_returnsRetryableAuthFailure() {
        // GIVEN
        when(tokenProvider.tokenFor(GatewayGitInstallationVerifier.TARGET_AUDIENCE,
                GatewayGitInstallationVerifier.VERIFY_SCOPE))
                .thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "refused", null));

        // WHEN
        GitInstallationVerificationException failure = assertFailure(
                () -> client.verify(INSTALLATION_ID), HttpStatus.BAD_GATEWAY,
                GatewayGitInstallationVerifier.CODE_SERVICE_AUTH_FAILED, true);

        // THEN
        assertThat(failure.getMessage()).doesNotContain("refused");
    }

    private GitInstallationVerificationException assertFailure(
            Executable executable, HttpStatus status, String code, boolean retryable) {
        GitInstallationVerificationException failure = assertThrows(
                GitInstallationVerificationException.class, executable);
        assertEquals(status, failure.getStatus());
        assertEquals(code, failure.getCode());
        assertEquals(retryable, failure.isRetryable());
        assertThat(failure.getMessage()).isNotBlank();
        return failure;
    }
}
