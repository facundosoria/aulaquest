package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ProvisioningFailure;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeAll;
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
import java.util.List;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The split source/destination copy of the GitHub adapter: global read-only
 * token for every source read, cohort tokens for the destination, exact bytes
 * and modes, nested trees, repeated tree shas under two prefixes, truncation
 * refusal and ownership-safe retries.
 */
class GitHubProviderAdapterTwoSourceSeparationTest {

    private static final String SOURCE_ORG = "global-org";
    private static final String DESTINATION_ORG = "cohort-org";
    private static final String SOURCE_REPOSITORY = "template-repo";
    private static final String DESTINATION_REPOSITORY = "attempt-repo";
    private static final long SOURCE_INSTALLATION = 202L;
    private static final long DESTINATION_INSTALLATION = 101L;
    private static final String SOURCE_FULL_NAME = SOURCE_ORG + "/" + SOURCE_REPOSITORY;
    private static final String DESTINATION_FULL_NAME = DESTINATION_ORG + "/" + DESTINATION_REPOSITORY;
    private static final String SOURCE_URL = "/repos/" + SOURCE_FULL_NAME;
    private static final String DESTINATION_URL = "/repos/" + DESTINATION_FULL_NAME;
    private static final String SOURCE_COMMIT = "a".repeat(40);
    private static final String ROOT_TREE = "root-tree";
    private static final String NESTED_TREE = "nested-tree";
    private static final String MARKER = "practical-attempt:11111111-1111-1111-1111-111111111111";
    private static final String DESTINATION_COMMIT = "b".repeat(40);
    private static final String BOOTSTRAP_COMMIT = "f".repeat(40);
    private static final String BOOTSTRAP_PATH = ".practical-workspace-bootstrap";
    private static final String BOOTSTRAP_BLOB_SHA = "9a0d380cd39ff06584b59d2c49f5fc0282b8f331";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static String privateKeyPem;

    private WorkspaceGitProperties properties;
    private GitHubProviderAdapter adapter;

    @BeforeAll
    static void generatesKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        privateKeyPem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                        .encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
    }

    @BeforeEach
    void setUp() {
        properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(5000);
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setOrganization(DESTINATION_ORG);
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKey(privateKeyPem);
        GitHubInstallationTokenProvider tokenProvider = new GitHubInstallationTokenProvider(
                RestClient.builder(), properties, new GitCredentialResolver(reference -> Optional.of(privateKeyPem)));
        adapter = new GitHubProviderAdapter(RestClient.builder(), properties, tokenProvider,
                ProvisioningTimings.logOnly());
        stubTokens();
        stubSource();
    }

    @Test
    void copiesTheCompleteImmutableTreeWithBytesModesNestingAndDuplicateTreeShaPrefixes() throws Exception {
        stubDestinationWithoutRepository();
        stubDestinationWrites();

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.httpUrl()).isEqualTo("https://github.com/" + DESTINATION_FULL_NAME);
        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        assertThatBlobWasCopied("README.md", "hello");
        assertThatBlobWasCopied("run.sh", "#!/bin/sh\n");
        assertThatBlobWasCopied("link", "README.md");
        assertThatBlobWasCopied("logo.bin", new String(new byte[] {0, 1, 2, (byte) 255},
                StandardCharsets.ISO_8859_1));
        String treeRequest = wireMock.findAll(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/trees")))
                .getFirst().getBodyAsString();
        assertThat(treeRequest).contains("\"path\":\"src/Main.java\"");
        assertThat(treeRequest).contains("\"path\":\"nested/Main.java\"");
        assertThat(treeRequest).contains("\"path\":\"run.sh\"", "\"mode\":\"100755\"");
        assertThat(treeRequest).contains("\"path\":\"link\"", "\"mode\":\"120000\"");
    }

    @Test
    void failsBeforeCreatingTheDestinationWhenTheSourceTreeIsTruncated() {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + ROOT_TREE))
                .willReturn(okJson("{\"tree\":[],\"truncated\":true}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
    }

    @Test
    void refusesAGitLfsPointerBeforeCreatingTheDestination() {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + ROOT_TREE)).willReturn(okJson(
                "{\"tree\":[{\"path\":\"asset.bin\",\"mode\":\"100644\",\"type\":\"blob\","
                        + "\"sha\":\"lfs-blob\"}]}")));
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/blobs/lfs-blob")).willReturn(okJson(
                "{\"content\":\"" + Base64.getEncoder().encodeToString(
                        "version https://git-lfs.github.com/spec/v1\n".getBytes(StandardCharsets.UTF_8))
                        + "\",\"encoding\":\"base64\"}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
    }

    @Test
    void copiesAnEmptyTemplateFileAsAnEmptyBlob() throws Exception {
        stubSingleSourceBlob("empty.txt", "{\"content\":\"\",\"encoding\":\"base64\"}");
        stubDestinationWithoutRepository();
        stubDestinationWrites();

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        assertThatBlobWasCopied("empty.txt", "");
    }

    @Test
    void copiesAUtf8EncodedBlobWithItsExactBytes() throws Exception {
        stubSingleSourceBlob("Main.java", "{\"content\":\"class Main {} // \u00f1\",\"encoding\":\"utf-8\"}");
        stubDestinationWithoutRepository();
        stubDestinationWrites();

        adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(), SOURCE_COMMIT, command());

        assertThatBlobWasCopied("Main.java",
                new String("class Main {} // \u00f1".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
    }

    @Test
    void namesTheFileAndTheEncodingWhenTheProviderReturnsAnUnreadableBlob() {
        stubSingleSourceBlob("big.dat", "{\"content\":\"\",\"encoding\":\"none\"}");

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("big.dat")
                .hasMessageContaining("none");
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
    }

    @Test
    void refusesABlobWithoutContentInsteadOfCopyingItAsEmpty() {
        stubSingleSourceBlob("broken.txt", "{\"encoding\":\"base64\"}");

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("broken.txt");
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
    }

    @Test
    void refusesASubmoduleBeforeCreatingTheDestination() {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + ROOT_TREE)).willReturn(okJson(
                "{\"tree\":[{\"path\":\"vendor\",\"mode\":\"160000\",\"type\":\"commit\","
                        + "\"sha\":\"1111111111111111111111111111111111111111\"}]}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
    }

    @Test
    void refusesAForeignExistingDestinationEvenWhenItIsEmptyOrEqual() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":null,"private":true,"description":"another-owner"}
                """)));
        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/blobs")));
    }

    @Test
    void completesAnEmptyOwnedDestinationAfterAnInterruptedCreate() {
        fastReadiness();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":null,"private":true,"description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
        stubDestinationWrites();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario("empty-retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/refs"))
                .inScenario("empty-retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\""
                        + DESTINATION_COMMIT + "\"}}")).willSetStateTo("created"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario("empty-retry").whenScenarioStateIs("created")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")));
        wireMock.verify(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
    }

    @Test
    void bootstrapsAnEmptyDestinationBeforeTheGitDatabaseWritesAndRetries() {
        String scenario = "empty-bootstrap";
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("initialized"));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        stubInitializedDestinationWrites(scenario);

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(1, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .withHeader("Authorization", equalTo("Bearer ghs-destination-write")));
        wireMock.verify(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .withRequestBody(matchingJsonPath("$.parents[0]", equalTo(BOOTSTRAP_COMMIT))));
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .withRequestBody(matchingJsonPath("$.force", equalTo("false"))));
        wireMock.verify(0, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
    }

    @Test
    void waitsForTheDestinationToAcceptGitDatabaseWritesAfterTheBootstrapCommit() {
        String scenario = "bootstrap-lag";
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("bootstrapped"));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("bootstrapped")
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}"))
                .willSetStateTo("initialized"));
        stubInitializedDestinationWrites(scenario);

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(1, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH)));
    }

    @Test
    void failsExplicitlyWhenTheDestinationNeverAcceptsGitDatabaseWrites() {
        String scenario = "bootstrap-never-ready";
        properties.setGenerateReadyMaxAttempts(2);
        properties.setGenerateReadyDelayMs(5L);
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command())).isInstanceOf(RepositoryConflictException.class)
                .satisfies(conflict -> assertThat(ProvisioningFailure.of((RuntimeException) conflict).retryable())
                        .as("an empty repository conflict that outlasts the budget is retried by the job")
                        .isTrue());
        wireMock.verify(3, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/blobs")));
    }

    @Test
    void reReadsTheBranchUntilItPointsAtTheCopiedCommitAfterTheEmptyRepositoryConflict() {
        String scenario = "stale-head";
        stubBootstrappedDestinationWithLaggingHead(scenario);
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("updated")
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}"))
                .willSetStateTo("stale"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("stale")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("converged"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("converged")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/commits")));
    }

    @Test
    void aBranchThatNeverPointsAtTheCopiedCommitIsARetryableFailure() {
        String scenario = "never-converges";
        properties.setGenerateReadyMaxAttempts(2);
        properties.setGenerateReadyDelayMs(5L);
        stubBootstrappedDestinationWithLaggingHead(scenario);
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("updated")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ProviderTransientException.class)
                .hasMessageContaining("does not point at the copied commit")
                .satisfies(failure -> assertThat(ProvisioningFailure.of((RuntimeException) failure).retryable())
                        .as("a branch that has not converged yet is retried by the job").isTrue());
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void completesAPartialBootstrapWithoutOverwritingItsCommit() {
        String scenario = "partial-bootstrap";
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":"main","private":true,
                 "description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlPathEqualTo(DESTINATION_URL + "/git/trees/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"tree\":[{\"path\":\"" + BOOTSTRAP_PATH + "\",\"mode\":\"100644\","
                        + "\"type\":\"blob\",\"sha\":\"" + BOOTSTRAP_BLOB_SHA + "\"}]}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + BOOTSTRAP_COMMIT
                        + "\",\"tree\":{\"sha\":\"bootstrap-tree\"}}")));
        stubSnapshotWrites();
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\""
                        + DESTINATION_COMMIT + "\"}}"))
                .willSetStateTo("written"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("written")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(0, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH)));
        wireMock.verify(0, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
        wireMock.verify(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .withRequestBody(matchingJsonPath("$.parents[0]", equalTo(BOOTSTRAP_COMMIT))));
    }

    @Test
    void refusesAForeignSingleFileBootstrapWithoutOverwritingIt() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":"main","private":true,
                 "description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + BOOTSTRAP_COMMIT
                        + "\",\"tree\":{\"sha\":\"bootstrap-tree\"}}")));
        wireMock.stubFor(get(urlPathEqualTo(DESTINATION_URL + "/git/trees/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"tree\":[{\"path\":\"" + BOOTSTRAP_PATH + "\",\"mode\":\"100644\","
                        + "\"type\":\"blob\",\"sha\":\"foreign-bytes\"}]}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/blobs")));
        wireMock.verify(0, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH)));
        wireMock.verify(0, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void refusesToBootstrapWhenTheEmptyRepositoryConflictIsNotReal() {
        String scenario = "arbitrary-conflict";
        String racedCommit = "3".repeat(40);
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}"))
                .willSetStateTo("appeared"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("appeared")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + racedCommit + "\"}}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("appeared")
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        properties.setGenerateReadyMaxAttempts(2);
        properties.setGenerateReadyDelayMs(5L);

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH)));
        wireMock.verify(0, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void acceptsABootstrapUpdateRaceWhenTheRacedHeadHasTheCertifiedTree() {
        String scenario = "bootstrap-update-race";
        String racedCommit = "1".repeat(40);
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("initialized"));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(aResponse().withStatus(422)
                        .withBody("{\"message\":\"Update is not a fast forward\"}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + racedCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + racedCommit))
                .willReturn(okJson("{\"sha\":\"" + racedCommit + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(racedCommit);
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void refusesABootstrapUpdateRaceWhenTheRacedHeadHasADivergentTree() {
        String scenario = "bootstrap-divergent-race";
        String racedCommit = "2".repeat(40);
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("initialized"));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(aResponse().withStatus(422)
                        .withBody("{\"message\":\"Update is not a fast forward\"}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + racedCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + racedCommit))
                .willReturn(okJson("{\"sha\":\"" + racedCommit
                        + "\",\"tree\":{\"sha\":\"divergent-tree\"}}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ProviderUnprocessableException.class);
        wireMock.verify(patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .withRequestBody(matchingJsonPath("$.force", equalTo("false"))));
    }

    @Test
    void acceptsA409CreateRefRaceWhenTheRacedHeadIsTheSameCommit() {
        stubDestinationWithoutRepository();
        stubDestinationWritesFailingCreateRef(409);
        stubRacedDestinationHead(DESTINATION_COMMIT, ROOT_TREE);

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
    }

    @Test
    void acceptsA422CreateRefRaceWhenTheRacedCommitHasTheCertifiedTree() {
        String racedCommit = "c".repeat(40);
        stubDestinationWithoutRepository();
        stubDestinationWritesFailingCreateRef(422);
        stubRacedDestinationHead(racedCommit, ROOT_TREE);

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(racedCommit);
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
    }

    @Test
    void acceptsA409CreateRefRaceWhenTheRacedCommitHasTheCertifiedTree() {
        String racedCommit = "d".repeat(40);
        stubDestinationWithoutRepository();
        stubDestinationWritesFailingCreateRef(409);
        stubRacedDestinationHead(racedCommit, ROOT_TREE);

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(racedCommit);
    }

    @Test
    void refusesA422CreateRefRaceWhenTheRacedHeadHasADivergentTreeWithoutRewriting() {
        String racedCommit = "e".repeat(40);
        stubDestinationWithoutRepository();
        stubDestinationWritesFailingCreateRef(422);
        stubRacedDestinationHead(racedCommit, "divergent-tree");

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ProviderUnprocessableException.class);
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/trees")));
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/commits")));
        wireMock.verify(0, patchRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void aStillMissingReferenceAfterARejectedCreateRefIsARetryableFailure() {
        fastReadiness();
        stubDestinationWithoutRepository();
        stubDestinationWritesFailingCreateRef(422);
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ProviderTransientException.class)
                .hasCauseInstanceOf(ProviderUnprocessableException.class);
        wireMock.verify(0, patchRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void retryReusesTheCommitOfTheFailedAttemptWhenTheBranchStillReadsAsTheBootstrapAfterANonFastForward() {
        String scenario = "retry-bootstrap-lag";
        String previousCommit = "1".repeat(40);
        fastReadiness();
        stubOwnedExistingDestination();
        stubBootstrapCommitTree();
        stubSnapshotWrites();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(422)
                        .withBody("{\"message\":\"Update is not a fast forward\"}"))
                .willSetStateTo("rejected"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("rejected")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("converged"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("converged")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + previousCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + previousCommit))
                .willReturn(okJson("{\"sha\":\"" + previousCommit + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(previousCommit);
        wireMock.verify(1, patchRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void retryReusesTheCommitOfTheFailedAttemptWhenTheBranchStillReadsAsEmptyAfterReferenceAlreadyExists() {
        String scenario = "retry-empty-lag";
        String previousCommit = "1".repeat(40);
        fastReadiness();
        stubOwnedExistingDestination();
        stubSnapshotWrites();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/refs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(422).withBody("{\"message\":\"Reference already exists\"}"))
                .willSetStateTo("exists"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("exists")
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}"))
                .willSetStateTo("visible"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("visible")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + previousCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + previousCommit))
                .willReturn(okJson("{\"sha\":\"" + previousCommit + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(previousCommit);
        wireMock.verify(1, postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/refs")));
    }

    @Test
    void retryThatKeepsReadingTheBootstrapAfterANonFastForwardIsRetryableNotTerminal() {
        fastReadiness();
        stubOwnedExistingDestination();
        stubBootstrapCommitTree();
        stubSnapshotWrites();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .willReturn(aResponse().withStatus(422)
                        .withBody("{\"message\":\"Update is not a fast forward\"}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ProviderTransientException.class)
                .satisfies(failure -> assertThat(ProvisioningFailure.of((RuntimeException) failure).retryable())
                        .isTrue());
    }

    @Test
    void aThirdCommitOnTheBranchAfterTheUpdateFailsFastWithoutWaiting() {
        String scenario = "third-commit";
        String foreignCommit = "3".repeat(40);
        stubBootstrappedDestinationWithLaggingHead(scenario);
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("updated")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + foreignCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + foreignCommit))
                .willReturn(okJson("{\"sha\":\"" + foreignCommit
                        + "\",\"tree\":{\"sha\":\"divergent-tree\"}}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .satisfies(failure -> assertThat(ProvisioningFailure.of((RuntimeException) failure).retryable())
                        .isFalse());
    }

    @Test
    void retryReusesABranchThatMovedToTheSnapshotWhileTheFirstReadWasStaleWithoutUploadingBlobs() {
        String scenario = "retry-cheap-reread";
        String previousCommit = "1".repeat(40);
        fastReadiness();
        stubOwnedExistingDestination();
        stubBootstrapCommitTree();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"object\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("moved"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("moved")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + previousCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + previousCommit))
                .willReturn(okJson("{\"sha\":\"" + previousCommit + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(previousCommit);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/blobs")));
        wireMock.verify(0, patchRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/refs/heads/main")));
    }

    @Test
    void reusesAnOwnedDestinationWhoseTreeAlreadyMatchesWithoutWrites() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":"main","private":true,"description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(destinationConfig(),
                globalConfig(), SOURCE_COMMIT, command());

        assertThat(repository.headCommitSha()).isEqualTo(DESTINATION_COMMIT);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/blobs")));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/trees")));
    }

    @Test
    void refusesAnOwnedDestinationWithADivergentTree() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":"main","private":true,"description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\"other-tree\"}}")));
        wireMock.stubFor(get(urlPathEqualTo(DESTINATION_URL + "/git/trees/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"tree\":[{\"path\":\"src\",\"mode\":\"040000\","
                        + "\"type\":\"tree\",\"sha\":\"other-tree\"}]}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(),
                SOURCE_COMMIT, command()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlPathEqualTo(DESTINATION_URL + "/git/blobs")));
        wireMock.verify(0, putRequestedFor(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH)));
    }

    @Test
    void createsTheTemplateInTheGlobalOrganizationWithTheExactMarker() {
        String marker = "practical-template:22222222-2222-2222-2222-222222222222";
        wireMock.stubFor(get(urlEqualTo("/repos/global-org/new-template"))
                .willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo("/repos/global-org/base-template/generate")).willReturn(okJson("""
                {"full_name":"global-org/new-template","html_url":"https://github.com/global-org/new-template",
                 "default_branch":"main","private":true,"is_template":true,
                 "description":"practical-template:22222222-2222-2222-2222-222222222222"}
                """)));
        wireMock.stubFor(get(urlEqualTo("/repos/global-org/new-template/git/ref/heads/main"))
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));

        WorkspaceRepository repository = adapter.createTemplateRepository(globalConfig(),
                new CreateTemplateCommand("https://github.com/global-org/base-template", SOURCE_ORG,
                        "new-template", "description", marker));

        assertThat(repository.httpUrl()).isEqualTo("https://github.com/global-org/new-template");
        wireMock.verify(postRequestedFor(urlEqualTo("/repos/global-org/base-template/generate"))
                .withRequestBody(matchingJsonPath("$.description", equalTo(marker))));
    }

    @Test
    void refusesAForeignTemplateRepositoryWithAnotherMarker() {
        wireMock.stubFor(get(urlEqualTo("/repos/global-org/new-template")).willReturn(okJson("""
                {"full_name":"global-org/new-template","html_url":"https://github.com/global-org/new-template",
                 "default_branch":"main","private":true,"is_template":true,"description":"foreign"}
                """)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(globalConfig(),
                new CreateTemplateCommand("https://github.com/global-org/base-template", SOURCE_ORG,
                        "new-template", "description",
                        "practical-template:22222222-2222-2222-2222-222222222222")))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo("/repos/global-org/base-template/generate")));
    }

    @Test
    void usesTheGlobalReadTokenForSourceAndDistinctCohortTokensForDestination() {
        stubDestinationWithoutRepository();
        stubDestinationWrites();

        adapter.getOrCreateStudentRepository(destinationConfig(), globalConfig(), SOURCE_COMMIT, command());

        wireMock.verify(getRequestedFor(urlEqualTo(SOURCE_URL))
                .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo(
                        "Bearer ghs-source-read")));
        wireMock.verify(postRequestedFor(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos"))
                .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo(
                        "Bearer ghs-destination-general")));
        wireMock.verify(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo(
                        "Bearer ghs-destination-write")));
        wireMock.verify(getRequestedFor(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo(
                        "Bearer ghs-destination-read")));
    }

    private void assertThatBlobWasCopied(String path, String expectedContent) throws Exception {
        List<com.github.tomakehurst.wiremock.verification.LoggedRequest> requests = wireMock.findAll(
                postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/blobs")));
        boolean found = false;
        for (var request : requests) {
            JsonNode body = JSON.readTree(request.getBodyAsString());
            String decoded = new String(Base64.getMimeDecoder().decode(body.get("content").asText()),
                    StandardCharsets.ISO_8859_1);
            if (decoded.equals(expectedContent)) {
                found = true;
            }
        }
        assertThat(found).as("blob content copied for " + path).isTrue();
        assertThat(wireMock.findAll(postRequestedFor(urlEqualTo(DESTINATION_URL + "/git/trees"))).getFirst()
                .getBodyAsString()).contains("\"path\":\"" + path + "\"");
    }

    private GitCourseConfig destinationConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, DESTINATION_ORG, wireMock.baseUrl());
    }

    private OrganizationGitRepositoryConfig globalConfig() {
        return new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, SOURCE_ORG,
                URI.create(wireMock.baseUrl()), SOURCE_INSTALLATION);
    }

    private CreateWorkspaceCommand command() {
        return new CreateWorkspaceCommand("https://github.com/" + SOURCE_FULL_NAME, DESTINATION_REPOSITORY,
                "main", "student-1", AccessLevel.NONE, "cohort-1", MARKER);
    }

    private void stubTokens() {
        wireMock.stubFor(get(urlPathEqualTo("/app/installations"))
                .willReturn(okJson("[{\"id\":" + DESTINATION_INSTALLATION + ",\"account\":{\"login\":\""
                        + DESTINATION_ORG + "\"}}]")));
        wireMock.stubFor(get(urlPathEqualTo("/app/installations/" + SOURCE_INSTALLATION)).willReturn(okJson(
                "{\"id\":" + SOURCE_INSTALLATION + ",\"target_type\":\"Organization\","
                        + "\"account\":{\"login\":\"" + SOURCE_ORG + "\",\"type\":\"Organization\"}}")));
        wireMock.stubFor(post(urlPathEqualTo("/app/installations/" + DESTINATION_INSTALLATION
                + "/access_tokens")).withRequestBody(equalToJson("{}"))
                .willReturn(okJson(tokenJson("ghs-destination-general", null, null))));
        wireMock.stubFor(post(urlPathEqualTo("/app/installations/" + DESTINATION_INSTALLATION
                + "/access_tokens")).withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("write")))
                .willReturn(okJson(tokenJson("ghs-destination-write", DESTINATION_FULL_NAME, "write"))));
        wireMock.stubFor(post(urlPathEqualTo("/app/installations/" + DESTINATION_INSTALLATION
                + "/access_tokens")).withRequestBody(matchingJsonPath("$.permissions.contents", equalTo("read")))
                .willReturn(okJson(tokenJson("ghs-destination-read", DESTINATION_FULL_NAME, "read"))));
        wireMock.stubFor(post(urlPathEqualTo("/app/installations/" + SOURCE_INSTALLATION + "/access_tokens"))
                .willReturn(okJson(tokenJson("ghs-source-read", SOURCE_FULL_NAME, "read"))));
    }

    private void stubSource() {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL)).willReturn(okJson("""
                {"full_name":"global-org/template-repo","private":true,"is_template":true}
                """)));
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/commits/" + SOURCE_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + SOURCE_COMMIT + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + ROOT_TREE)).willReturn(okJson("""
                {"tree":[
                  {"path":"src","mode":"040000","type":"tree","sha":"nested-tree"},
                  {"path":"nested","mode":"040000","type":"tree","sha":"nested-tree"},
                  {"path":"README.md","mode":"100644","type":"blob","sha":"readme-blob"},
                  {"path":"run.sh","mode":"100755","type":"blob","sha":"exec-blob"},
                  {"path":"link","mode":"120000","type":"blob","sha":"link-blob"},
                  {"path":"logo.bin","mode":"100644","type":"blob","sha":"binary-blob"}
                ]}
                """)));
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + NESTED_TREE)).willReturn(okJson(
                "{\"tree\":[{\"path\":\"Main.java\",\"mode\":\"100644\",\"type\":\"blob\","
                        + "\"sha\":\"main-blob\"}]}")));
        stubBlob("readme-blob", "hello");
        stubBlob("exec-blob", "#!/bin/sh\n");
        stubBlob("link-blob", "README.md");
        stubBlob("main-blob", "class Main {}");
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/blobs/binary-blob")).willReturn(okJson(
                "{\"content\":\"" + Base64.getEncoder().encodeToString(new byte[] {0, 1, 2, (byte) 255})
                        + "\",\"encoding\":\"base64\"}")));
    }

    private void stubSingleSourceBlob(String path, String blobJson) {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/trees/" + ROOT_TREE)).willReturn(okJson(
                "{\"tree\":[{\"path\":\"" + path + "\",\"mode\":\"100644\",\"type\":\"blob\","
                        + "\"sha\":\"single-blob\"}]}")));
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/blobs/single-blob")).willReturn(okJson(blobJson)));
    }

    private void stubBlob(String sha, String content) {
        wireMock.stubFor(get(urlEqualTo(SOURCE_URL + "/git/blobs/" + sha)).willReturn(okJson(
                "{\"content\":\"" + Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8))
                        + "\",\"encoding\":\"base64\"}")));
    }

    private void fastReadiness() {
        properties.setGenerateReadyInitialDelayMs(10L);
        properties.setGenerateReadyMaxDelayMs(20L);
        properties.setGenerateReadyBudgetMs(300L);
    }

    private void stubOwnedExistingDestination() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":"main","private":true,
                 "description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
    }

    private void stubBootstrapCommitTree() {
        wireMock.stubFor(get(urlPathEqualTo(DESTINATION_URL + "/git/trees/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"tree\":[{\"path\":\"" + BOOTSTRAP_PATH + "\",\"mode\":\"100644\","
                        + "\"type\":\"blob\",\"sha\":\"" + BOOTSTRAP_BLOB_SHA + "\"}]}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + BOOTSTRAP_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + BOOTSTRAP_COMMIT
                        + "\",\"tree\":{\"sha\":\"bootstrap-tree\"}}")));
    }

    private void stubDestinationWithoutRepository() {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/orgs/" + DESTINATION_ORG + "/repos")).willReturn(okJson("""
                {"full_name":"cohort-org/attempt-repo","html_url":"https://github.com/cohort-org/attempt-repo",
                 "default_branch":null,"private":true,"description":"practical-attempt:11111111-1111-1111-1111-111111111111"}
                """)));
    }

    private void stubDestinationWrites() {
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs")).willReturn(okJson(
                "{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees")).willReturn(okJson(
                "{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits")).willReturn(okJson(
                "{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/refs")).willReturn(okJson(
                "{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main")).willReturn(okJson(
                "{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT)).willReturn(
                okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\"" + ROOT_TREE + "\"}}")));
    }

    private void stubSnapshotWrites() {
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs")).willReturn(okJson(
                "{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees")).willReturn(okJson(
                "{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits")).willReturn(okJson(
                "{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
    }

    private void stubInitializedDestinationWrites(String scenario) {
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\""
                        + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"object\":{\"sha\":\"" + DESTINATION_COMMIT + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));
    }

    // A new repository that answers 409 "Git Repository is empty" until the bootstrap commit, accepts the snapshot
    // and the branch update, and then moves to the "updated" state where each test stubs the branch reads.
    private void stubBootstrappedDestinationWithLaggingHead(String scenario) {
        stubDestinationWithoutRepository();
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withBody("{\"message\":\"Git Repository is empty.\"}")));
        wireMock.stubFor(put(urlEqualTo(DESTINATION_URL + "/contents/" + BOOTSTRAP_PATH))
                .inScenario(scenario).whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"commit\":{\"sha\":\"" + BOOTSTRAP_COMMIT + "\"}}"))
                .willSetStateTo("initialized"));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(patch(urlEqualTo(DESTINATION_URL + "/git/refs/heads/main"))
                .inScenario(scenario).whenScenarioStateIs("initialized")
                .willReturn(okJson("{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\""
                        + DESTINATION_COMMIT + "\"}}"))
                .willSetStateTo("updated"));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + DESTINATION_COMMIT))
                .willReturn(okJson("{\"sha\":\"" + DESTINATION_COMMIT + "\",\"tree\":{\"sha\":\""
                        + ROOT_TREE + "\"}}")));
    }

    private void stubDestinationWritesFailingCreateRef(int status) {
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/blobs")).willReturn(okJson(
                "{\"sha\":\"copied-blob\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/trees")).willReturn(okJson(
                "{\"sha\":\"" + ROOT_TREE + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/commits")).willReturn(okJson(
                "{\"sha\":\"" + DESTINATION_COMMIT + "\"}")));
        wireMock.stubFor(post(urlEqualTo(DESTINATION_URL + "/git/refs"))
                .willReturn(aResponse().withStatus(status).withBody("{\"message\":\"Reference already exists\"}")));
    }

    private void stubRacedDestinationHead(String racedCommit, String racedTree) {
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/ref/heads/main")).willReturn(okJson(
                "{\"object\":{\"sha\":\"" + racedCommit + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(DESTINATION_URL + "/git/commits/" + racedCommit)).willReturn(
                okJson("{\"sha\":\"" + racedCommit + "\",\"tree\":{\"sha\":\"" + racedTree + "\"}}")));
    }

    private static String tokenJson(String token, String fullName, String permission) {
        if (fullName == null) {
            return "{\"token\":\"" + token + "\",\"expires_at\":\"" + Instant.now().plusSeconds(3600) + "\"}";
        }
        return "{\"token\":\"" + token + "\",\"expires_at\":\"" + Instant.now().plusSeconds(3600)
                + "\",\"repository_selection\":\"selected\",\"repositories\":[{\"full_name\":\"" + fullName
                + "\"}],\"permissions\":{\"contents\":\"" + permission + "\"}}";
    }
}
