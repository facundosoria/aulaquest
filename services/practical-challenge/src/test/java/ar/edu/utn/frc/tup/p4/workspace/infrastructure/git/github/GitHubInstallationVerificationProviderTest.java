package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** App-authenticated verification of one GitHub installation, without listing or minting tokens. */
class GitHubInstallationVerificationProviderTest {

    private static final long INSTALLATION_ID = 123456789L;
    private static final String ORGANIZATION = "Canonical-Org";
    private static final String APP_ID = "123456";
    private static final String FALLBACK_ID = "77";
    private static final String VERIFICATION_PATH = "/app/installations/" + INSTALLATION_ID;
    private static final String LIST_PATH = "/app/installations";
    private static final String TOKEN_PATH = VERIFICATION_PATH + "/access_tokens";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String RETRY_AFTER = "Retry-After";
    private static final String RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";
    private static final String RATE_LIMIT_RESET = "X-RateLimit-Reset";
    private static final String PROVIDER_MARKER = "raw-provider-body-marker";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final KeyPair KEY_PAIR = generateKeyPair();
    private static final String PRIVATE_KEY_PEM = privateKeyPem(KEY_PAIR);

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private WorkspaceGitProperties properties;
    private GitHubInstallationTokenProvider provider;

    @BeforeEach
    void setUp() {
        properties = baseProperties(wireMock.baseUrl());
        provider = newProvider(properties);
    }

    @Test
    void verifiesAnOrganizationInstallationWithTheExactAppLookup() {
        stubInstallation(organizationJson());

        VerifiedGitHubInstallation verified = provider.verifyInstallation(INSTALLATION_ID);

        assertThat(verified.installationId()).isEqualTo(INSTALLATION_ID);
        assertThat(verified.organization()).isEqualTo(ORGANIZATION);
        assertThat(verified.targetType()).isEqualTo("Organization");
        wireMock.verify(1, getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(LIST_PATH)));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void verifiesAnInstallationEvenWhenNoGlobalRepositoryIsConfigured() {
        stubInstallation(organizationJson());

        VerifiedGitHubInstallation verified = provider.verifyInstallation(INSTALLATION_ID);

        assertThat(verified.organization()).isEqualTo(ORGANIZATION);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void sendsASignedAppJwtForTheConfiguredApp() throws Exception {
        stubInstallation(organizationJson());

        provider.verifyInstallation(INSTALLATION_ID);

        String authorization = wireMock.findAll(getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)))
                .getFirst().getHeader(HttpHeaders.AUTHORIZATION);
        assertThat(authorization).startsWith(BEARER_PREFIX);
        String[] parts = authorization.substring(BEARER_PREFIX.length()).split("\\.");
        assertThat(parts).hasSize(3);
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(KEY_PAIR.getPublic());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(Base64.getUrlDecoder().decode(parts[2]))).isTrue();
        assertThat(decode(parts[0])).contains("\"alg\":\"RS256\"", "\"typ\":\"JWT\"");
        JsonNode payload = JSON.readTree(decode(parts[1]));
        assertThat(payload.get("iss").asText()).isEqualTo(APP_ID);
        long issuedAt = payload.get("iat").asLong();
        long expiresAt = payload.get("exp").asLong();
        assertThat(issuedAt).isLessThanOrEqualTo(Instant.now().getEpochSecond());
        assertThat(expiresAt).isGreaterThan(Instant.now().getEpochSecond());
        assertThat(expiresAt - issuedAt).isLessThanOrEqualTo(600L);
    }

    @Test
    void rejectsAUserInstallation() {
        stubInstallation(installationJson(INSTALLATION_ID, ORGANIZATION, "User"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.INSTALLATION_TARGET_NOT_ORGANIZATION);
    }

    @Test
    void rejectsAReturnedIdThatDoesNotMatchTheRequestedOne() {
        stubInstallation(installationJson(INSTALLATION_ID + 1, ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANonPositiveReturnedId() {
        stubInstallation(installationJson(0L, ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAFractionalReturnedId() {
        stubInstallation(rawInstallationJson(INSTALLATION_ID + ".9", ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANumericStringReturnedId() {
        stubInstallation(rawInstallationJson("\"" + INSTALLATION_ID + "\"", ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAnOverflowingReturnedId() {
        stubInstallation(rawInstallationJson("9223372036854775808", ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANullReturnedId() {
        stubInstallation(rawInstallationJson("null", ORGANIZATION, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void mapsAMissingAppIdToAuthenticationFailureWithoutCallingGitHub() {
        properties.getGithub().setAppId(null);

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)));
    }

    @Test
    void mapsAnUnreadablePrivateKeyToAuthenticationFailureWithoutCallingGitHub() {
        properties.getGithub().setPrivateKey("not-a-private-key");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)));
    }

    @Test
    void mapsAMissingPrivateKeyToAuthenticationFailureWithoutCallingGitHub() {
        properties.getGithub().setPrivateKey(null);

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(VERIFICATION_PATH)));
    }

    @Test
    void rejectsAResponseWithoutAccount() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"target_type\":\"Organization\"}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAResponseWithoutLogin() {
        stubInstallation(installationJson(INSTALLATION_ID, null, "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANumericLoginInsteadOfCoercingIt() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":12345,"
                + "\"type\":\"Organization\"},\"target_type\":\"Organization\"}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANumericAccountTypeInsteadOfCoercingIt() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION
                + "\",\"type\":123},\"target_type\":\"Organization\"}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsANumericTargetTypeInsteadOfCoercingIt() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION
                + "\",\"type\":\"Organization\"},\"target_type\":123}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsABlankLogin() {
        stubInstallation(installationJson(INSTALLATION_ID, "   ", "Organization"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAResponseWithoutTargetType() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION
                + "\",\"type\":\"Organization\"}}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAnUnknownTargetType() {
        stubInstallation(installationJson(INSTALLATION_ID, ORGANIZATION, "Enterprise"));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAnInconsistentAccountAndTargetType() {
        stubInstallation("{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION
                + "\",\"type\":\"User\"},\"target_type\":\"Organization\"}");

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void rejectsAMalformedPayloadWithoutEchoingIt() {
        stubResponse(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"" + PROVIDER_MARKER));

        assertThatThrownBy(() -> provider.verifyInstallation(INSTALLATION_ID))
                .isInstanceOfSatisfying(GitHubInstallationVerificationException.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
                    assertThat(ex.getMessage()).doesNotContain(PROVIDER_MARKER);
                });
    }

    @Test
    void rejectsAnEmptyPayload() {
        stubResponse(aResponse().withStatus(200));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    @Test
    void mapsNotFoundWithoutUsingTheConfiguredFallback() {
        stubResponse(aResponse().withStatus(404));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.INSTALLATION_NOT_FOUND_FOR_APP);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(LIST_PATH)));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void mapsARejectedAppCredentialToAuthenticationFailure() {
        stubResponse(aResponse().withStatus(401));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_APP_AUTHENTICATION_FAILED);
    }

    @Test
    void mapsForbiddenWithoutRateLimitHeadersToAuthenticationFailure() {
        stubResponse(aResponse().withStatus(403));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_APP_AUTHENTICATION_FAILED);
    }

    @Test
    void mapsTooManyRequestsAndKeepsRetryAfter() {
        stubResponse(aResponse().withStatus(429).withHeader(RETRY_AFTER, "120"));

        assertRateLimited("120");
    }

    @Test
    void mapsTooManyRequestsWithoutRetryAfter() {
        stubResponse(aResponse().withStatus(429));

        assertRateLimited(null);
    }

    @Test
    void mapsPrimaryForbiddenRateLimitToRateLimited() {
        long reset = Instant.now().plusSeconds(90).getEpochSecond();
        stubResponse(aResponse().withStatus(403)
                .withHeader(RATE_LIMIT_REMAINING, "0")
                .withHeader(RATE_LIMIT_RESET, String.valueOf(reset)));

        assertThatThrownBy(() -> provider.verifyInstallation(INSTALLATION_ID))
                .isInstanceOfSatisfying(GitHubInstallationVerificationException.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(Reason.GITHUB_RATE_LIMITED);
                    assertThat(ex.retryAfter()).isNotNull();
                    assertThat(Long.parseLong(ex.retryAfter())).isBetween(30L, 90L);
                });
    }

    @Test
    void mapsSecondaryForbiddenRateLimitToRateLimited() {
        stubResponse(aResponse().withStatus(403).withHeader(RETRY_AFTER, "30"));

        assertRateLimited("30");
    }

    @Test
    void mapsServerErrorsToUnavailableWithoutUsingTheConfiguredFallbackOrRawBody() {
        stubResponse(aResponse().withStatus(500).withBody(PROVIDER_MARKER));

        assertThatThrownBy(() -> provider.verifyInstallation(INSTALLATION_ID))
                .isInstanceOfSatisfying(GitHubInstallationVerificationException.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(Reason.GITHUB_UNAVAILABLE);
                    assertThat(ex.getMessage()).doesNotContain(PROVIDER_MARKER);
                });
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(LIST_PATH)));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void mapsNetworkFailuresToUnavailable() {
        stubResponse(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID), Reason.GITHUB_UNAVAILABLE);
    }

    @Test
    void mapsAnUnexpectedProviderRejectionToInvalidResponse() {
        stubResponse(aResponse().withStatus(422));

        assertReason(() -> provider.verifyInstallation(INSTALLATION_ID),
                Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    private void assertRateLimited(String expectedRetryAfter) {
        assertThatThrownBy(() -> provider.verifyInstallation(INSTALLATION_ID))
                .isInstanceOfSatisfying(GitHubInstallationVerificationException.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(Reason.GITHUB_RATE_LIMITED);
                    assertThat(ex.retryAfter()).isEqualTo(expectedRetryAfter);
                });
    }

    private static void assertReason(ThrowingCallable call, Reason expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(GitHubInstallationVerificationException.class,
                ex -> assertThat(ex.reason()).isEqualTo(expected));
    }

    private void stubInstallation(String body) {
        stubResponse(okJson(body));
    }

    private void stubResponse(ResponseDefinitionBuilder response) {
        wireMock.stubFor(get(urlPathEqualTo(VERIFICATION_PATH)).willReturn(response));
    }

    private GitHubInstallationTokenProvider newProvider(WorkspaceGitProperties gitProperties) {
        return new GitHubInstallationTokenProvider(RestClient.builder(), gitProperties,
                mock(GitCredentialResolver.class));
    }

    private static WorkspaceGitProperties baseProperties(String baseUrl) {
        WorkspaceGitProperties base = new WorkspaceGitProperties();
        base.setRequestTimeoutMs(1000);
        base.getGithub().setBaseUrl(baseUrl);
        base.getGithub().setOrganization(ORGANIZATION);
        base.getGithub().setAppId(APP_ID);
        base.getGithub().setPrivateKey(PRIVATE_KEY_PEM);
        base.getGithub().setInstallationId(FALLBACK_ID);
        return base;
    }

    private static String organizationJson() {
        return installationJson(INSTALLATION_ID, ORGANIZATION, "Organization");
    }

    private static String installationJson(long id, String login, String type) {
        return rawInstallationJson(Long.toString(id), login, type);
    }

    private static String rawInstallationJson(String rawId, String login, String type) {
        return "{\"id\":" + rawId + ",\"account\":{\"login\":" + quoted(login) + ",\"type\":" + quoted(type)
                + "},\"target_type\":" + quoted(type) + "}";
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String decode(String part) {
        return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception impossible) {
            throw new IllegalStateException("RSA key generation must be available", impossible);
        }
    }

    private static String privateKeyPem(KeyPair pair) {
        return "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                        .encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
    }
}
