package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Installation resolution, key loading and cache invalidation of the GitHub App token provider. */
class GitHubInstallationTokenProviderScopingTest {

    private static final long INSTALLATION_ID = 42L;
    private static final long COURSE_INSTALLATION_ID = 77L;
    private static final String ORGANIZATION = "2026-P4-BE";
    private static final String COURSE_ORGANIZATION = "Course-Org";
    private static final String INSTALLATIONS_PATH = "/app/installations";
    private static final String TOKEN_PATH = "/app/installations/" + INSTALLATION_ID + "/access_tokens";
    private static final String COURSE_TOKEN_PATH = "/app/installations/" + COURSE_INSTALLATION_ID
            + "/access_tokens";
    private static final String FUTURE = Instant.now().plusSeconds(3600).toString();
    private static final String PRIVATE_KEY_PEM = generatePrivateKeyPem();

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private GitCredentialResolver resolver;
    private WorkspaceGitProperties properties;

    @BeforeEach
    void setUp() throws Exception {
        properties = baseProperties();
        resolver = mock(GitCredentialResolver.class);
        stubInstallations(installationJson(INSTALLATION_ID, ORGANIZATION));
    }

    @Test
    void mintsAReadOnlyScopedTokenForASingleRepository() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs-read", FUTURE, "selected", ORGANIZATION + "/repo", "read"));

        var token = provider().readOnlyScopedInstallationToken(ORGANIZATION, ORGANIZATION + "/repo");

        assertThat(token.token()).isEqualTo("ghs-read");
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.repositories[0]", equalTo("repo"))));
    }

    @Test
    void mintsAndCachesAWriteScopedTokenForASmartHttpPush() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs-write", FUTURE, "selected", ORGANIZATION + "/repo", "write"));
        GitHubInstallationTokenProvider provider = provider();

        String first = provider.scopedInstallationToken(null, ORGANIZATION, "repo");
        String second = provider.scopedInstallationToken(null, ORGANIZATION, "repo");

        assertThat(first).isEqualTo("ghs-write");
        assertThat(second).isEqualTo("ghs-write");
        wireMock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("write"))));
    }

    @Test
    void cachesAndReusesTheGeneralInstallationToken() {
        stubToken(TOKEN_PATH, "{\"token\":\"ghs-general\",\"expires_at\":\"" + FUTURE + "\"}");
        GitHubInstallationTokenProvider provider = provider();

        assertThat(provider.installationToken(null)).isEqualTo("ghs-general");
        assertThat(provider.installationToken(null)).isEqualTo("ghs-general");
        wireMock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH)).withRequestBody(equalToJson("{}")));
    }

    @Test
    void refusesAScopedTokenTheProviderDoesNotRestrictToTheRepository() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs", FUTURE, "all", ORGANIZATION + "/repo", "read"));
        GitHubInstallationTokenProvider provider = provider();

        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenForAnotherRepository() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs", FUTURE, "selected", "Other/repo", "read"));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenWithAWiderPermission() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs", FUTURE, "selected", ORGANIZATION + "/repo", "write"));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenWithAnInvalidExpiry() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs", "not-an-instant", "selected", ORGANIZATION + "/repo", "read"));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenThatIsAlreadyExpired() {
        stubToken(TOKEN_PATH, scopedTokenJson("ghs", Instant.now().minusSeconds(10).toString(), "selected",
                ORGANIZATION + "/repo", "read"));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenWithoutAValue() {
        stubToken(TOKEN_PATH, scopedTokenJson(null, FUTURE, "selected", ORGANIZATION + "/repo", "read"));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void refusesAScopedTokenWhenTheRepositoryOrOwnerIsMissing() {
        GitHubInstallationTokenProvider provider = provider();

        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(ORGANIZATION, " "))
                .isInstanceOf(ProviderAuthException.class);
        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(ORGANIZATION, null))
                .isInstanceOf(ProviderAuthException.class);
        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(null, "repo"))
                .isInstanceOf(ProviderAuthException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void resolvesTheOrganizationFromTheCourseConfiguration() {
        stubInstallations(installationJson(INSTALLATION_ID, ORGANIZATION),
                installationJson(COURSE_INSTALLATION_ID, COURSE_ORGANIZATION));
        stubToken(COURSE_TOKEN_PATH, "{\"token\":\"ghs-course\",\"expires_at\":\"" + FUTURE + "\"}");
        GitCourseConfig course = new GitCourseConfig(GitProviderType.GITHUB, COURSE_ORGANIZATION, wireMock.baseUrl());

        assertThat(provider().installationToken(course)).isEqualTo("ghs-course");
    }

    @Test
    void failsWhenNoOrganizationIsConfigured() {
        properties.getGithub().setOrganization("  ");

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void reportsAnAuthorizedInstallation() {
        stubToken(TOKEN_PATH, "{\"token\":\"ghs-general\",\"expires_at\":\"" + FUTURE + "\"}");

        WorkspaceGitStatus status = provider().checkInstallation(null);

        assertThat(status.authorized()).isTrue();
        assertThat(status.organization()).isEqualTo(ORGANIZATION);
        assertThat(status.installationId()).isEqualTo(INSTALLATION_ID);
    }

    @Test
    void reportsAnUnauthorizedInstallationWithoutThrowing() {
        stubInstallations();

        WorkspaceGitStatus status = provider().checkInstallation(null);

        assertThat(status.authorized()).isFalse();
        assertThat(status.installationId()).isNull();
        assertThat(status.detail()).contains("not authorized");
    }

    @Test
    void failsWhenTheAppIsNotInstalledInTheOrganization() {
        stubInstallations(installationJson(INSTALLATION_ID, "Another-Org"));

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void fallsBackToTheConfiguredInstallationIdWhenTheLookupIsTransientlyUnavailable() {
        properties.getGithub().setInstallationId(String.valueOf(COURSE_INSTALLATION_ID));
        wireMock.stubFor(get(urlPathEqualTo(INSTALLATIONS_PATH)).willReturn(aResponse().withStatus(500)));
        stubToken(COURSE_TOKEN_PATH, "{\"token\":\"ghs-fallback\",\"expires_at\":\"" + FUTURE + "\"}");

        assertThat(provider().installationToken(null)).isEqualTo("ghs-fallback");
    }

    @Test
    void rejectsANonNumericConfiguredInstallationIdOnFallback() {
        properties.getGithub().setInstallationId("not-a-number");
        wireMock.stubFor(get(urlPathEqualTo(INSTALLATIONS_PATH)).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void failsTheFallbackWhenNoInstallationIdIsConfigured() {
        wireMock.stubFor(get(urlPathEqualTo(INSTALLATIONS_PATH)).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void invalidatesTheCacheWhenTheTokenMintIsRejected() {
        wireMock.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)));
        GitHubInstallationTokenProvider provider = provider();

        assertThatThrownBy(() -> provider.installationToken(null)).isInstanceOf(ProviderAuthException.class);
        assertThatThrownBy(() -> provider.installationToken(null)).isInstanceOf(ProviderAuthException.class);
        wireMock.verify(2, getRequestedFor(urlPathEqualTo(INSTALLATIONS_PATH)));
    }

    @Test
    void invalidatesTheCacheWhenTheInstallationLookupIsRejected() {
        wireMock.stubFor(get(urlPathEqualTo(INSTALLATIONS_PATH)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> provider().installationToken(null)).isInstanceOf(ProviderAuthException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void failsWhenTheAppIdentifierIsNotConfigured() {
        properties.getGithub().setAppId(null);

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(INSTALLATIONS_PATH)));
    }

    @Test
    void failsWhenThePrivateKeyIsNotConfigured() {
        properties.getGithub().setPrivateKey(null);

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void readsThePrivateKeyFromAPathThroughTheResolver() {
        properties.getGithub().setPrivateKey(null);
        properties.getGithub().setPrivateKeyPath("/etc/github.pem");
        when(resolver.resolve(eq("file:/etc/github.pem"), eq(GitProviderType.GITHUB))).thenReturn(PRIVATE_KEY_PEM);
        stubToken(TOKEN_PATH, "{\"token\":\"ghs-path\",\"expires_at\":\"" + FUTURE + "\"}");

        assertThat(provider().installationToken(null)).isEqualTo("ghs-path");
        verify(resolver, atLeastOnce()).resolve("file:/etc/github.pem", GitProviderType.GITHUB);
    }

    @Test
    void readsThePrivateKeyFromAReferenceThroughTheResolver() {
        properties.getGithub().setPrivateKey(null);
        properties.getGithub().setPrivateKeyRef("vault:github-key");
        when(resolver.resolve(eq("vault:github-key"), eq(GitProviderType.GITHUB))).thenReturn(PRIVATE_KEY_PEM);
        stubToken(TOKEN_PATH, "{\"token\":\"ghs-ref\",\"expires_at\":\"" + FUTURE + "\"}");

        assertThat(provider().installationToken(null)).isEqualTo("ghs-ref");
        verify(resolver, atLeastOnce()).resolve("vault:github-key", GitProviderType.GITHUB);
    }

    @Test
    void failsWhenThePrivateKeyIsNotAUsableKey() {
        properties.getGithub().setPrivateKey("not a valid private key");

        assertThatThrownBy(() -> provider().installationToken(null))
                .isInstanceOf(WorkspaceException.class);
    }

    @Test
    void refusesAGeneralTokenTheProviderDidNotReturn() {
        stubToken(TOKEN_PATH, "{\"expires_at\":\"" + FUTURE + "\"}");

        assertThatThrownBy(() -> provider().installationToken(null)).isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void fallsBackWhenTheGeneralTokenExpiryIsMissingOrInvalid() {
        stubToken(TOKEN_PATH, "{\"token\":\"ghs-no-expiry\"}");
        assertThat(provider().installationToken(null)).isEqualTo("ghs-no-expiry");

        stubToken(TOKEN_PATH, "{\"token\":\"ghs-bad-expiry\",\"expires_at\":\"nope\"}");
        assertThat(provider().installationToken(null)).isEqualTo("ghs-bad-expiry");
    }

    @Test
    void wrapsARejectedScopedTokenIntoAScopeSpecificFailure() {
        wireMock.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> provider().readOnlyScopedInstallationToken(ORGANIZATION, "repo"))
                .isInstanceOf(ProviderAuthException.class)
                .hasMessageContaining("repository-scoped");
    }

    private GitHubInstallationTokenProvider provider() {
        return new GitHubInstallationTokenProvider(RestClient.builder(), properties, resolver);
    }

    private WorkspaceGitProperties baseProperties() {
        WorkspaceGitProperties base = new WorkspaceGitProperties();
        base.setRequestTimeoutMs(1000);
        base.getGithub().setBaseUrl(wireMock.baseUrl());
        base.getGithub().setOrganization(ORGANIZATION);
        base.getGithub().setAppId("123456");
        base.getGithub().setPrivateKey(PRIVATE_KEY_PEM);
        return base;
    }

    private void stubInstallations(String... entries) {
        wireMock.stubFor(get(urlPathEqualTo(INSTALLATIONS_PATH))
                .willReturn(okJson("[" + String.join(",", entries) + "]")));
    }

    private void stubToken(String path, String body) {
        wireMock.stubFor(post(urlPathEqualTo(path)).willReturn(okJson(body)));
    }

    private static String installationJson(long id, String login) {
        return "{\"id\":" + id + ",\"account\":{\"login\":\"" + login + "\"}}";
    }

    private static String scopedTokenJson(String token, String expiresAt, String selection, String fullName,
            String permission) {
        return "{\"token\":" + quoted(token) + ",\"expires_at\":\"" + expiresAt + "\","
                + "\"repository_selection\":\"" + selection + "\","
                + "\"repositories\":[{\"full_name\":\"" + fullName + "\"}],"
                + "\"permissions\":{\"contents\":\"" + permission + "\"}}";
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String generatePrivateKeyPem() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            return "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                            .encodeToString(pair.getPrivate().getEncoded())
                    + "\n-----END PRIVATE KEY-----";
        } catch (Exception impossible) {
            throw new IllegalStateException("RSA key generation must be available", impossible);
        }
    }
}
