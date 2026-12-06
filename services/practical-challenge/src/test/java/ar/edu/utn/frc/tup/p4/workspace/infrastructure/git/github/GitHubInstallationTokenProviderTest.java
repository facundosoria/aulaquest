package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** The read-only mint of the GitHub App installation token provider (sandbox HU-5.2). */
class GitHubInstallationTokenProviderTest {

    private static final long INSTALLATION_ID = 42L;
    private static final String ORGANIZATION = "2026-P4-BE";
    private static final String TOKEN_PATH = "/app/installations/" + INSTALLATION_ID + "/access_tokens";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private GitHubInstallationTokenProvider provider;

    private WorkspaceGitProperties properties;

    @BeforeEach
    void setUp() throws Exception {
        properties = new WorkspaceGitProperties();
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setOrganization(ORGANIZATION);
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKey(generatedPrivateKeyPem());
        provider = newProvider();
        wireMock.stubFor(get(urlPathEqualTo("/app/installations")).willReturn(okJson(
                "[{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION + "\"}}]")));
    }

    private GitHubInstallationTokenProvider newProvider() {
        return new GitHubInstallationTokenProvider(RestClient.builder(), properties,
                mock(GitCredentialResolver.class));
    }

    private static String generatedPrivateKeyPem() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        return "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                        .encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
    }

    private void stubToken(String token, String permission) {
        wireMock.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(okJson(
                "{\"token\":\"" + token + "\",\"expires_at\":\"" + Instant.now().plusSeconds(3600)
                        + "\",\"repository_selection\":\"selected\","
                        + "\"repositories\":[{\"full_name\":\"" + ORGANIZATION + "/repo\"}],"
                        + "\"permissions\":{\"contents\":\"" + permission + "\"}}")));
    }

    private void stubInstallation(long installationId, String organization) {
        wireMock.stubFor(get(urlPathEqualTo("/app/installations/" + installationId)).willReturn(okJson(
                "{\"id\":" + installationId + ",\"target_type\":\"Organization\","
                        + "\"account\":{\"login\":\"" + organization + "\",\"type\":\"Organization\"}}")));
    }

    private void stubScopedToken(long installationId, String fullName, String permission, String token) {
        String repositoryName = fullName.substring(fullName.lastIndexOf('/') + 1);
        wireMock.stubFor(post(urlPathEqualTo("/app/installations/" + installationId + "/access_tokens"))
                .withRequestBody(matchingJsonPath("$.permissions.contents", equalTo(permission)))
                .withRequestBody(matchingJsonPath("$.repositories[0]", equalTo(repositoryName)))
                .willReturn(okJson("{\"token\":\"" + token + "\",\"expires_at\":\""
                        + Instant.now().plusSeconds(3600) + "\",\"repository_selection\":\"selected\","
                        + "\"repositories\":[{\"full_name\":\"" + fullName + "\"}],"
                        + "\"permissions\":{\"contents\":\"" + permission + "\"}}")));
    }

    @Test
    void mintsAReadOnlyTokenFromThePinnedGlobalInstallationAndHost() {
        long globalInstallation = 77L;
        wireMock.stubFor(get(urlPathEqualTo("/app/installations/" + globalInstallation)).willReturn(okJson(
                "{\"id\":" + globalInstallation + ",\"target_type\":\"Organization\","
                        + "\"account\":{\"login\":\"" + ORGANIZATION + "\",\"type\":\"Organization\"}}")));
        stubScopedToken(globalInstallation, ORGANIZATION + "/template", "read", "ghs-global-read");
        OrganizationGitRepositoryConfig global = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                ORGANIZATION, URI.create(wireMock.baseUrl()), globalInstallation);

        var token = provider.readOnlyScopedInstallationToken(global, ORGANIZATION, "template");

        assertThat(token.token()).isEqualTo("ghs-global-read");
        wireMock.verify(postRequestedFor(urlPathEqualTo("/app/installations/" + globalInstallation
                + "/access_tokens")).withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("read"))));
    }

    @Test
    void refusesAGlobalSourceOnADifferentProviderHostBeforeMinting() {
        OrganizationGitRepositoryConfig global = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                ORGANIZATION, URI.create("https://api.github.example"), INSTALLATION_ID);

        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(global, ORGANIZATION, "template"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void refusesAPinnedInstallationThatBelongsToAnotherOrganization() {
        long globalInstallation = 77L;
        wireMock.stubFor(get(urlPathEqualTo("/app/installations/" + globalInstallation)).willReturn(okJson(
                "{\"id\":" + globalInstallation + ",\"target_type\":\"Organization\","
                        + "\"account\":{\"login\":\"other-org\",\"type\":\"Organization\"}}")));
        OrganizationGitRepositoryConfig global = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                ORGANIZATION, URI.create(wireMock.baseUrl()), globalInstallation);

        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken(global, ORGANIZATION, "template"))
                .isInstanceOf(ProviderAuthException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/app/installations/" + globalInstallation
                + "/access_tokens")));
    }

    @Test
    void concurrentOrganizationsKeepTheirOwnTokensOnTheSameInstance() throws Exception {
        long installationA = 71L;
        long installationB = 72L;
        stubInstallation(installationA, "org-a");
        stubInstallation(installationB, "org-b");
        stubScopedToken(installationA, "org-a/template", "read", "ghs-a");
        stubScopedToken(installationB, "org-b/template", "read", "ghs-b");
        OrganizationGitRepositoryConfig a = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "org-a", URI.create(wireMock.baseUrl()), installationA);
        OrganizationGitRepositoryConfig b = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "org-b", URI.create(wireMock.baseUrl()), installationB);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> tokenA = pool.submit(
                    () -> provider.readOnlyScopedInstallationToken(a, "org-a", "template").token());
            Future<String> tokenB = pool.submit(
                    () -> provider.readOnlyScopedInstallationToken(b, "org-b", "template").token());

            assertThat(tokenA.get(5, TimeUnit.SECONDS)).isEqualTo("ghs-a");
            assertThat(tokenB.get(5, TimeUnit.SECONDS)).isEqualTo("ghs-b");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void separatesTheWriteAndReadCachesForTheSameRepository() {
        stubScopedToken(INSTALLATION_ID, ORGANIZATION + "/repo", "write", "ghs-write");
        stubScopedToken(INSTALLATION_ID, ORGANIZATION + "/repo", "read", "ghs-read");
        GitCourseConfig cohort = new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());

        assertThat(provider.scopedInstallationToken(cohort, ORGANIZATION, "repo")).isEqualTo("ghs-write");
        assertThat(provider.readOnlyScopedInstallationToken(cohort, ORGANIZATION, "repo").token())
                .isEqualTo("ghs-read");

        wireMock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("write"))));
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("read"))));
    }

    @Test
    void separatesTheCacheBetweenRepositoriesOfTheSameOrganization() {
        stubScopedToken(INSTALLATION_ID, ORGANIZATION + "/one", "read", "ghs-one");
        stubScopedToken(INSTALLATION_ID, ORGANIZATION + "/two", "read", "ghs-two");
        GitCourseConfig cohort = new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());

        assertThat(provider.readOnlyScopedInstallationToken(cohort, ORGANIZATION, "one").token())
                .isEqualTo("ghs-one");
        assertThat(provider.readOnlyScopedInstallationToken(cohort, ORGANIZATION, "two").token())
                .isEqualTo("ghs-two");

        wireMock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void mintsAReadOnlyTokenScopedToOneRepository() {
        stubToken("ghs-read-only", "read");

        var token = provider.readOnlyScopedInstallationToken(ORGANIZATION, "repo");

        assertThat(token.token()).isEqualTo("ghs-read-only");
        assertThat(token.expiresAt()).isAfter(Instant.now().plusSeconds(3000));
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("read")))
                .withRequestBody(matchingJsonPath("$.repositories[0]", equalTo("repo")))
                .withRequestBody(matchingJsonPath("$.repositories.length()", equalTo("1"))));
    }

    @Test
    void sendsOnlyTheRepositoryNameWhenGivenAnOwnerSlashNameFullName() {
        stubToken("ghs-read-only", "read");

        var token = provider.readOnlyScopedInstallationToken(ORGANIZATION, ORGANIZATION + "/repo");

        assertThat(token.token()).isEqualTo("ghs-read-only");
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.repositories[0]", equalTo("repo")))
                .withRequestBody(matchingJsonPath("$.repositories.length()", equalTo("1"))));
    }

    @Test
    void reusesTheCachedReadOnlyTokenForTheSameRepository() {
        stubToken("ghs-read-only", "read");

        provider.readOnlyScopedInstallationToken(ORGANIZATION, "repo");
        provider.readOnlyScopedInstallationToken(ORGANIZATION, "repo");

        wireMock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void theGeneralTokenIsNeverServedFromAScopedCache() {
        stubToken("ghs-read-only", "read");
        provider.readOnlyScopedInstallationToken(ORGANIZATION, "repo");

        provider.installationToken(null);

        wireMock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        wireMock.verify(postRequestedFor(urlPathEqualTo(TOKEN_PATH)).withRequestBody(equalToJson("{}")));
    }

    @Test
    void refusesARepositoryOutsideTheOrganization() {
        assertThatThrownBy(() -> provider.readOnlyScopedInstallationToken("another-org", "repo"))
                .isInstanceOf(ProviderAuthException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

}
