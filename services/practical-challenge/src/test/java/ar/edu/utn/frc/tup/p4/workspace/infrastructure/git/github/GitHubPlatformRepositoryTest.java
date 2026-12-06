package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The platform repository of the teacher re-corrections, against a WireMock provider: it is reused
 * when it exists, created private with {@code auto_init} and no collaborators when it does not, and
 * a commit to it uses a token restricted to that repository.
 */
class GitHubPlatformRepositoryTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "regrades";
    private static final String REPOSITORY_URL = "/repos/" + ORGANIZATION + "/" + REPOSITORY;
    private static final String MAIN_REF_URL = REPOSITORY_URL + "/git/ref/heads/main";
    private static final String CREATE_ORG_REPO_URL = "/orgs/" + ORGANIZATION + "/repos";
    private static final long INSTALLATION_ID = 4242L;
    private static final String GLOBAL_TOKEN = "ghs_global";
    private static final String SCOPED_TOKEN = "ghs_scoped";
    private static final String REGRADE_BRANCH = "regrade-11111111-1111-1111-1111-111111111111";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static String privateKeyPem;

    private WorkspaceGitProperties properties;
    private GitHubProviderAdapter adapter;

    @BeforeAll
    static void generatesTheAppKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        privateKeyPem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
    }

    @BeforeEach
    void buildsTheAdapterAndStubsTheApp() {
        wireMock.resetAll();
        properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(5000);
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKeyRef("test:app-key");
        properties.getGithub().setOrganization(ORGANIZATION);
        SecretStore secretStore = reference -> Optional.of(privateKeyPem);
        GitHubInstallationTokenProvider tokenProvider = new GitHubInstallationTokenProvider(
                RestClient.builder(), properties, new GitCredentialResolver(secretStore));
        adapter = new GitHubProviderAdapter(RestClient.builder(), properties, tokenProvider, new NoWaitClock());
        wireMock.stubFor(get(urlEqualTo("/app/installations")).willReturn(okJson(
                "[{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION + "\"}}]")));
        wireMock.stubFor(post(urlEqualTo("/app/installations/" + INSTALLATION_ID + "/access_tokens"))
                .willReturn(okJson(tokenJson(GLOBAL_TOKEN))));
        wireMock.stubFor(post(urlEqualTo("/app/installations/" + INSTALLATION_ID + "/access_tokens"))
                .withRequestBody(matchingJsonPath(
                        "$.repositories[0]", equalTo(REPOSITORY)))
                .willReturn(okJson(scopedTokenJson(SCOPED_TOKEN))));
    }

    @AfterEach
    void releasesTheAdapter() {
        adapter.destroy();
    }

    @Test
    void anExistingPlatformRepositoryIsReusedWithoutCreatingAnother() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("platform-head"))));

        WorkspaceRepository repository = adapter.getOrCreatePlatformRepository(courseConfig(), REPOSITORY);

        assertThat(repository.headCommitSha()).isEqualTo("platform-head");
        wireMock.verify(0, postRequestedFor(urlEqualTo(CREATE_ORG_REPO_URL)));
    }

    @Test
    void aMissingPlatformRepositoryIsCreatedPrivateWithAnInitialCommitAndNoCollaborators() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(CREATE_ORG_REPO_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("platform-head"))));

        WorkspaceRepository repository = adapter.getOrCreatePlatformRepository(courseConfig(), REPOSITORY);

        assertThat(repository.headCommitSha()).isEqualTo("platform-head");
        wireMock.verify(postRequestedFor(urlEqualTo(CREATE_ORG_REPO_URL))
                .withRequestBody(equalToJson("{\"name\":\"" + REPOSITORY + "\",\"private\":true,"
                        + "\"auto_init\":true}")));
    }

    @Test
    void aCreationThatLosesTheRaceIsReReadAndReused() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("race").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)).willSetStateTo("created"));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("race").whenScenarioStateIs("created")
                .willReturn(okJson(repositoryJson())));
        wireMock.stubFor(post(urlEqualTo(CREATE_ORG_REPO_URL)).willReturn(aResponse().withStatus(422)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("platform-head"))));

        WorkspaceRepository repository = adapter.getOrCreatePlatformRepository(courseConfig(), REPOSITORY);

        assertThat(repository.headCommitSha()).isEqualTo("platform-head");
        wireMock.verify(1, postRequestedFor(urlEqualTo(CREATE_ORG_REPO_URL)));
        wireMock.verify(2, getRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void aRefusalThatLeavesTheNameFreeIsPropagated() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(CREATE_ORG_REPO_URL)).willReturn(aResponse().withStatus(422)));

        assertThatThrownBy(() -> adapter.getOrCreatePlatformRepository(courseConfig(), REPOSITORY))
                .isInstanceOf(ProviderUnprocessableException.class);
    }

    @Test
    void theCommitUsesATokenRestrictedToThePlatformRepositoryNotTheGlobalOne() {
        wireMock.stubFor(get(urlPathMatching(".*/git/ref/heads/regrade.*")).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("platform-head"))));
        wireMock.stubFor(post(urlEqualTo(REPOSITORY_URL + "/git/refs")).willReturn(okJson(referenceJson("x"))));

        // The branch never appears in this stub, so the commit stops after the calls under test.
        assertThatThrownBy(() -> adapter.commitToPlatformRepository(courseConfig(), ORGANIZATION + "/" + REPOSITORY,
                REGRADE_BRANCH,
                List.of(new WorkspaceFile("src/Main.java", "class Main {}")), "Regrade snapshot"))
                .isInstanceOf(ProviderNotFoundException.class);

        wireMock.verify(postRequestedFor(urlEqualTo("/app/installations/" + INSTALLATION_ID + "/access_tokens"))
                .withRequestBody(matchingJsonPath(
                        "$.repositories[0]", equalTo(REPOSITORY)))
                .withRequestBody(matchingJsonPath(
                        "$.permissions.contents", equalTo("write"))));
        wireMock.verify(getRequestedFor(urlPathMatching(".*/git/ref/heads/regrade.*"))
                .withHeader("Authorization", equalTo("Bearer " + SCOPED_TOKEN)));
        wireMock.verify(0, getRequestedFor(urlPathMatching(".*/git/ref/heads/regrade.*"))
                .withHeader("Authorization", equalTo("Bearer " + GLOBAL_TOKEN)));
        wireMock.verify(postRequestedFor(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .withHeader("Authorization", equalTo("Bearer " + SCOPED_TOKEN)));
    }

    private static String tokenJson(String token) {
        return "{\"token\":\"" + token + "\",\"expires_at\":\"" + Instant.now().plusSeconds(3600) + "\"}";
    }

    private static String scopedTokenJson(String token) {
        return "{\"token\":\"" + token + "\",\"expires_at\":\"" + Instant.now().plusSeconds(3600)
                + "\",\"repository_selection\":\"selected\",\"repositories\":[{\"full_name\":\"" + ORGANIZATION
                + "/" + REPOSITORY + "\"}],\"permissions\":{\"contents\":\"write\"}}";
    }

    private static String repositoryJson() {
        return "{\"full_name\":\"" + ORGANIZATION + "/" + REPOSITORY + "\",\"html_url\":\"https://github.com/"
                + ORGANIZATION + "/" + REPOSITORY + "\",\"default_branch\":\"main\"}";
    }

    private static String referenceJson(String sha) {
        return "{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"" + sha + "\"}}";
    }

    private GitCourseConfig courseConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }

    /**
     * Clock that never waits, so the head poll of a fresh repository answers at once.
     */
    private static final class NoWaitClock implements PollingClock {

        @Override
        public long nowMillis() {
            return 0L;
        }

        @Override
        public void sleep(long millis) {
            // The provider answers on the first read in these tests.
        }
    }
}
