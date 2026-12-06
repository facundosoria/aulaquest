package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ProvisioningFailure;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.extension.Parameters;
import com.github.tomakehurst.wiremock.extension.ServeEventListener;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Behavior of the GitHub adapter that the provisioning quick wins changed:
 * readiness polling, idempotent branch creation, concurrent and cached blob
 * reads. The provider is a WireMock server and time is a fake clock, so no
 * test sleeps.
 */
class GitHubProviderAdapterProvisioningTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "challenge-1-template";
    private static final String REPOSITORY_REFERENCE = ORGANIZATION + "/" + REPOSITORY;
    private static final String BASE_REPOSITORY = "Acme/base-template";
    private static final long INSTALLATION_ID = 4242L;
    private static final String REPOSITORY_URL = "/repos/" + REPOSITORY_REFERENCE;
    private static final String GENERATE_URL = "/repos/" + BASE_REPOSITORY + "/generate";
    private static final String MAIN_REF_URL = REPOSITORY_URL + "/git/ref/heads/main";
    private static final String TESTS_REF_URL = REPOSITORY_URL + "/git/ref/heads/tests";
    private static final String CREATE_REF_URL = REPOSITORY_URL + "/git/refs";

    /** Capture request handling directly: millisecond journal timestamps can tie. */
    private static final List<String> RECEIVED_CALLS = new CopyOnWriteArrayList<>();

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().extensions(new ServeEventListener() {
                @Override
                public String getName() {
                    return "request-order-recorder";
                }

                @Override
                public void beforeMatch(ServeEvent event, Parameters parameters) {
                    RECEIVED_CALLS.add(event.getRequest().getMethod().getName() + " " + event.getRequest().getUrl());
                }
            }))
            .build();

    private static String privateKeyPem;

    private WorkspaceGitProperties properties;
    private FakeClock clock;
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
    void buildsTheAdapter() {
        RECEIVED_CALLS.clear();
        properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(5000);
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKeyRef("test:app-key");
        properties.getGithub().setOrganization(ORGANIZATION);
        clock = new FakeClock();
        adapter = newAdapter();
        stubAuth();
    }

    @AfterEach
    void releasesTheAdapter() {
        adapter.destroy();
    }

    private GitHubProviderAdapter newAdapter() {
        SecretStore secretStore = reference -> Optional.of(privateKeyPem);
        GitHubInstallationTokenProvider tokenProvider = new GitHubInstallationTokenProvider(
                RestClient.builder(), properties, new GitCredentialResolver(secretStore));
        return new GitHubProviderAdapter(RestClient.builder(), properties, tokenProvider, clock);
    }

    // ---------------------------------------------------------------- polling

    @Test
    void headWaitGrowsExponentiallyUpToTheCapAndStopsWhenTheBudgetIsSpent() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(ProviderNotFoundException.class);

        assertThat(clock.sleeps).containsExactly(200L, 320L, 512L, 819L, 1310L, 1500L, 1339L);
        assertThat(clock.sleeps.stream().mapToLong(Long::longValue).sum())
                .isEqualTo(properties.getGenerateReadyBudgetMs());
        wireMock.verify(8, getRequestedFor(urlEqualTo(MAIN_REF_URL)));
    }

    @Test
    void waitsForTheCopiedTestsBranchBeforeReturningTheTemplate() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL))
                .inScenario("copy").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)).willSetStateTo("second"));
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL))
                .inScenario("copy").whenScenarioStateIs("second")
                .willReturn(aResponse().withStatus(404)).willSetStateTo("copied"));
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL))
                .inScenario("copy").whenScenarioStateIs("copied")
                .willReturn(okJson(referenceJson("tests", "copied-tests"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(),
                templateCommand().withAwaitTestsBranch(true));

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        assertThat(clock.sleeps).containsExactly(200L, 320L);
        wireMock.verify(3, getRequestedFor(urlEqualTo(TESTS_REF_URL)));
    }

    @Test
    void aTestsBranchThatNeverAppearsIsARetryableFailureWithinTheSameBudget() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL)).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(),
                templateCommand().withAwaitTestsBranch(true)))
                .isInstanceOf(ProviderTransientException.class).hasMessageContaining(REPOSITORY_REFERENCE);

        assertThat(clock.sleeps.stream().mapToLong(Long::longValue).sum())
                .isEqualTo(properties.getGenerateReadyBudgetMs());
    }

    @Test
    void doesNotPollTheTestsBranchWhenTheBaseHasNone() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        adapter.createTemplateRepository(courseConfig(), templateCommand());

        wireMock.verify(0, getRequestedFor(urlEqualTo(TESTS_REF_URL)));
    }

    @Test
    void defaultBudgetIsLargerThanTheFixedWaitItReplaces() {
        assertThat(properties.getGenerateReadyBudgetMs()).isGreaterThanOrEqualTo(4000L);
        assertThat(properties.isGenerateReadyFixedInterval()).isFalse();
    }

    @Test
    void headWaitReturnsAsSoonAsTheHeadAppearsAfterTheFirstShortPause() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL))
                .inScenario("ready").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409)).willSetStateTo("ready"));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL))
                .inScenario("ready").whenScenarioStateIs("ready")
                .willReturn(okJson(referenceJson("main", "template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        assertThat(clock.sleeps).containsExactly(200L);
    }

    @Test
    void headWaitDoesNotRetryAnAuthenticationFailure() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(403)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(ProviderAuthException.class);

        assertThat(clock.sleeps).isEmpty();
        wireMock.verify(1, getRequestedFor(urlEqualTo(MAIN_REF_URL)));
    }

    @Test
    void headWaitCountsTheTimeTheProviderCallsThemselvesTook() {
        stubGeneration();
        clock.advancePerRead = 2500L;
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(RepositoryConflictException.class);

        // 2.5 s of provider latency per observation eats the 6 s budget in few polls.
        assertThat(clock.sleeps.size()).isLessThan(7);
    }

    @Test
    void legacyFixedIntervalPropertiesKeepThePreviousBehaviorWhenSet() {
        properties.setGenerateReadyMaxAttempts(3);
        properties.setGenerateReadyDelayMs(50L);
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(409)));

        assertThat(properties.isGenerateReadyFixedInterval()).isTrue();
        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(RepositoryConflictException.class);

        assertThat(clock.sleeps).containsExactly(50L, 50L);
        wireMock.verify(3, getRequestedFor(urlEqualTo(MAIN_REF_URL)));
    }

    @Test
    void anInterruptedWaitIsReportedAsATransientProviderFailure() {
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(409)));
        clock.interruptOnSleep = true;

        try {
            assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                    .isInstanceOf(ProviderTransientException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    // ----------------------------------------------------------------- branch

    @Test
    void ensureBranchTreatsAReferenceThatAppearedMeanwhileAsSuccess() {
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL))
                .inScenario("tests").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)).willSetStateTo("created-elsewhere"));
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL))
                .inScenario("tests").whenScenarioStateIs("created-elsewhere")
                .willReturn(okJson(referenceJson("tests", "tests-head"))));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "main-head"))));
        wireMock.stubFor(post(urlEqualTo(CREATE_REF_URL)).willReturn(aResponse().withStatus(422)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"Reference already exists\"}")));

        adapter.ensureBranch(courseConfig(), REPOSITORY_REFERENCE, "tests", "main");

        wireMock.verify(1, postRequestedFor(urlEqualTo(CREATE_REF_URL)));
        wireMock.verify(2, getRequestedFor(urlEqualTo(TESTS_REF_URL)));
    }

    @Test
    void ensureBranchStillFailsWhenTheRejectedReferenceIsNotThere() {
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "main-head"))));
        wireMock.stubFor(post(urlEqualTo(CREATE_REF_URL)).willReturn(aResponse().withStatus(422)));

        assertThatThrownBy(() -> adapter.ensureBranch(courseConfig(), REPOSITORY_REFERENCE, "tests", "main"))
                .isInstanceOf(ProviderClientException.class);
    }

    @Test
    void ensuresBranchKeepsPropagatingEveryOtherFailure() {
        wireMock.stubFor(get(urlEqualTo(TESTS_REF_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "main-head"))));
        wireMock.stubFor(post(urlEqualTo(CREATE_REF_URL)).willReturn(aResponse().withStatus(403)));

        assertThatThrownBy(() -> adapter.ensureBranch(courseConfig(), REPOSITORY_REFERENCE, "tests", "main"))
                .isInstanceOf(ProviderAuthException.class);
        wireMock.verify(1, getRequestedFor(urlEqualTo(TESTS_REF_URL)));
    }

    // ------------------------------------------------- student get-or-create

    @Test
    void studentGenerationReusesTheRepositoryAConcurrentRunAlreadyCreated() {
        stubStudentTemplate();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("student").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)).willSetStateTo("created"));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("student").whenScenarioStateIs("created")
                .willReturn(okJson(repositoryJson())));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(aResponse().withStatus(422)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"name already exists on this account\"}")));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "student-head"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), studentCommand());

        assertThat(repository.headCommitSha()).isEqualTo("student-head");
        wireMock.verify(1, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(2, getRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void aGenuineStudentGenerationRejectionStillFails() {
        stubStudentTemplate();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(aResponse().withStatus(422)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"Validation Failed\"}")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), studentCommand()))
                .isInstanceOf(ProviderUnprocessableException.class);
        wireMock.verify(2, getRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }


    // --------------------------------------------------------- template patch

    @Test
    void marksTheTemplateWhileTheHeadIsStillBeingAwaited() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(repositoryJson()).withFixedDelay(700)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL))
                .willReturn(okJson(referenceJson("main", "template-head")).withFixedDelay(700)));

        long startedAt = System.nanoTime();
        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());
        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000L;

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(1, patchRequestedFor(urlEqualTo(REPOSITORY_URL)));
        // One after the other this takes at least 1.4 s.
        assertThat(elapsedMillis).isLessThan(1300L);
    }

    @Test
    void aFailedTemplateMarkingStillFailsTheCreation() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(403)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void aHeadFailureKeepsTheMarkingFailureAsSuppressed() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(403)));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(ProviderAuthException.class)
                .satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
    }

    @Test
    void marksTheTemplateBeforeAwaitingTheHeadWhenTheOverlapIsDisabled() {
        properties.setTemplatePatchParallel(false);
        stubGeneration();
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        adapter.createTemplateRepository(courseConfig(), templateCommand());

        List<String> calls = RECEIVED_CALLS.stream()
                .filter(call -> call.startsWith("PATCH") || call.endsWith("/git/ref/heads/main")).toList();
        assertThat(calls).containsExactly("PATCH " + REPOSITORY_URL, "GET " + MAIN_REF_URL);
    }

    @Test
    void marksTheReusedRepositoryAsATemplateWhenTheProviderReportsItUnmarked() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(reusedRepositoryJson(false))));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(reusedRepositoryJson(true))));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(1, patchRequestedFor(urlEqualTo(REPOSITORY_URL))
                .withRequestBody(matchingJsonPath("$.is_template", equalTo("true"))));
    }

    @Test
    void skipsTheMarkingWhenTheReusedRepositoryIsAlreadyATemplate() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(reusedRepositoryJson(true))));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(0, patchRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void retriesAfterAFailedMarkingByReusingAndMarkingTheRepository() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("probe").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404)).willSetStateTo("created"));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .inScenario("probe").whenScenarioStateIs("created")
                .willReturn(okJson(reusedRepositoryJson(false))));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL)).willReturn(okJson(repositoryJson())));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL))
                .inScenario("marking").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(403)).willSetStateTo("marked"));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL))
                .inScenario("marking").whenScenarioStateIs("marked")
                .willReturn(okJson(reusedRepositoryJson(true))));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "template-head"))));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOfSatisfying(ProviderAuthException.class,
                        failure -> assertThat(ProvisioningFailure.of(failure).retryable()).isTrue());

        WorkspaceRepository retried = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(retried.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(1, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(2, patchRequestedFor(urlEqualTo(REPOSITORY_URL))
                .withRequestBody(matchingJsonPath("$.is_template", equalTo("true"))));
    }

    // ------------------------------------------------------------------ blobs

    private static final String TREE_MAIN_URL = REPOSITORY_URL + "/git/trees/main?recursive=1";
    private static final String FROZEN_SHA = "f".repeat(40);
    private static final String TREE_FROZEN_URL = REPOSITORY_URL + "/git/trees/" + FROZEN_SHA + "?recursive=1";

    @Test
    void readsBlobsConcurrentlyAndReturnsThemInTreeOrder() {
        int files = 12;
        stubTree(TREE_MAIN_URL, files);
        for (int i = 0; i < files; i++) {
            // The first blobs are the slowest, so a wrong order would show.
            stubBlob(i, 400 - i * 20);
        }

        long startedAt = System.nanoTime();
        List<WorkspaceFile> result = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main");
        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000L;

        assertThat(result).extracting(WorkspaceFile::path)
                .containsExactlyElementsOf(IntStream.range(0, files).mapToObj(i -> "src/File" + i + ".java").toList());
        assertThat(result).extracting(WorkspaceFile::content)
                .containsExactlyElementsOf(IntStream.range(0, files).mapToObj(i -> "content-" + i).toList());
        // Sequentially this takes more than 3.3 s; six at a time takes about 0.8 s.
        assertThat(elapsedMillis).isLessThan(2500L);
    }

    @Test
    void readsBlobsOneAfterTheOtherWhenConcurrencyIsOne() {
        properties.setBlobFetchConcurrency(1);
        adapter.destroy();
        adapter = newAdapter();
        stubTree(TREE_MAIN_URL, 4);
        for (int i = 0; i < 4; i++) {
            stubBlob(i, 0);
        }

        List<WorkspaceFile> result = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main");

        assertThat(result).extracting(WorkspaceFile::content)
                .containsExactly("content-0", "content-1", "content-2", "content-3");
        List<String> blobCalls = RECEIVED_CALLS.stream()
                .map(call -> call.substring(call.indexOf(' ') + 1))
                .filter(url -> url.contains("/git/blobs/")).toList();
        assertThat(blobCalls).containsExactly(blobUrl(0), blobUrl(1), blobUrl(2), blobUrl(3));
    }

    @Test
    void failsWithTheFirstFailureInTreeOrderLikeTheSequentialReadDid() {
        stubTree(TREE_MAIN_URL, 5);
        stubBlob(0, 300);
        wireMock.stubFor(get(urlEqualTo(blobUrl(1))).willReturn(aResponse().withStatus(403)));
        stubBlob(2, 0);
        wireMock.stubFor(get(urlEqualTo(blobUrl(3))).willReturn(aResponse().withStatus(404)));
        stubBlob(4, 0);

        assertThatThrownBy(() -> adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main"))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void reportsAMissingBlobAsNotFound() {
        stubTree(TREE_MAIN_URL, 3);
        stubBlob(0, 0);
        wireMock.stubFor(get(urlEqualTo(blobUrl(1))).willReturn(aResponse().withStatus(404)));
        stubBlob(2, 0);

        assertThatThrownBy(() -> adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main"))
                .isInstanceOf(ProviderNotFoundException.class);
    }

    @Test
    void aBudgetedReviewStopsFetchingOnceTheFileLimitIsReached() {
        properties.setSubmissionMaxFiles(2);
        stubTree(TREE_FROZEN_URL, 4);
        for (int i = 0; i < 4; i++) {
            stubBlob(i, 0);
        }

        assertThatThrownBy(() -> adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, FROZEN_SHA))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException.class);

        wireMock.verify(0, getRequestedFor(urlEqualTo(blobUrl(2))));
    }

    @Test
    void servesBlobsAlreadyReadFromTheCacheByTheirSha() {
        stubTree(TREE_MAIN_URL, 3);
        for (int i = 0; i < 3; i++) {
            stubBlob(i, 0);
        }

        List<WorkspaceFile> first = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main");
        List<WorkspaceFile> second = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main");

        assertThat(second).isEqualTo(first);
        for (int i = 0; i < 3; i++) {
            wireMock.verify(1, getRequestedFor(urlEqualTo(blobUrl(i))));
        }
        // The branch moves, so its listing is read every time.
        wireMock.verify(2, getRequestedFor(urlEqualTo(TREE_MAIN_URL)));
    }

    @Test
    void neverServesStaleContentWhenABranchMovesToNewBlobs() {
        stubTree(TREE_MAIN_URL, 1);
        stubBlob(0, 0);
        assertThat(adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main"))
                .extracting(WorkspaceFile::content).containsExactly("content-0");

        wireMock.stubFor(get(urlEqualTo(TREE_MAIN_URL)).willReturn(okJson(
                "{\"tree\":[{\"path\":\"src/File0.java\",\"mode\":\"100644\",\"type\":\"blob\","
                        + "\"sha\":\"blob-new\"}]}")));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/blobs/blob-new")).willReturn(okJson(
                blobContentJson("edited"))));

        assertThat(adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "main"))
                .extracting(WorkspaceFile::content).containsExactly("edited");
    }

    @Test
    void cachesTheListingOfAFrozenCommitButNotOfABranch() {
        stubTree(TREE_FROZEN_URL, 2);
        stubBlob(0, 0);
        stubBlob(1, 0);

        adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, FROZEN_SHA);
        adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, FROZEN_SHA);

        wireMock.verify(1, getRequestedFor(urlEqualTo(TREE_FROZEN_URL)));
        wireMock.verify(1, getRequestedFor(urlEqualTo(blobUrl(0))));
    }

    @Test
    void doesNotCacheAnythingWhenTheCacheIsDisabled() {
        properties.setImmutableCacheMaxEntries(0);
        adapter.destroy();
        adapter = newAdapter();
        stubTree(TREE_FROZEN_URL, 1);
        stubBlob(0, 0);

        adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, FROZEN_SHA);
        adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, FROZEN_SHA);

        wireMock.verify(2, getRequestedFor(urlEqualTo(TREE_FROZEN_URL)));
        wireMock.verify(2, getRequestedFor(urlEqualTo(blobUrl(0))));
    }

    @Test
    void readsTheTreeOfAnImmutableCommitOnlyOnceWhenVerifyingSeveralWorkspaces() {
        String templateCommit = "a".repeat(40);
        String templateCommitUrl = "/repos/" + BASE_REPOSITORY + "/git/commits/" + templateCommit;
        wireMock.stubFor(get(urlEqualTo(templateCommitUrl))
                .willReturn(okJson("{\"sha\":\"" + templateCommit + "\",\"tree\":{\"sha\":\"tree-1\"}}")));
        wireMock.stubFor(get(urlEqualTo(MAIN_REF_URL)).willReturn(okJson(referenceJson("main", "ws-commit"))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/commits/ws-commit"))
                .willReturn(okJson("{\"sha\":\"ws-commit\",\"tree\":{\"sha\":\"tree-1\"}}")));
        WorkspaceRepository repository = new WorkspaceRepository(REPOSITORY_REFERENCE,
                "https://github.com/" + REPOSITORY_REFERENCE, "main", "ws-commit");
        CreateWorkspaceCommand command = new CreateWorkspaceCommand("https://github.com/" + BASE_REPOSITORY,
                REPOSITORY, "main", "student-1", AccessLevel.NONE, "course-1");

        adapter.verifyTemplateSnapshot(courseConfig(), command, repository, templateCommit);
        adapter.verifyTemplateSnapshot(courseConfig(), command, repository, templateCommit);

        wireMock.verify(1, getRequestedFor(urlEqualTo(templateCommitUrl)));
        wireMock.verify(1, getRequestedFor(urlEqualTo(REPOSITORY_URL + "/git/commits/ws-commit")));
        wireMock.verify(2, getRequestedFor(urlEqualTo(MAIN_REF_URL)));
    }

    private static String blobUrl(int index) {
        return REPOSITORY_URL + "/git/blobs/blob-" + index;
    }

    private void stubTree(String url, int files) {
        String entries = IntStream.range(0, files).mapToObj(i -> "{\"path\":\"src/File" + i
                + ".java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-" + i + "\"}")
                .collect(java.util.stream.Collectors.joining(","));
        wireMock.stubFor(get(urlEqualTo(url)).willReturn(okJson("{\"tree\":[" + entries + "]}")));
    }

    private void stubBlob(int index, int delayMillis) {
        wireMock.stubFor(get(urlEqualTo(blobUrl(index))).willReturn(okJson(blobContentJson("content-" + index))
                .withFixedDelay(delayMillis)));
    }

    private static String blobContentJson(String content) {
        return "{\"content\":\"" + Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8))
                + "\",\"encoding\":\"base64\"}";
    }

    // ---------------------------------------------------------------- helpers

    private void stubGeneration() {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson())));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(repositoryJson())));
    }

    private void stubAuth() {
        wireMock.stubFor(get(urlEqualTo("/app/installations"))
                .willReturn(okJson("[{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\""
                        + ORGANIZATION + "\"}}]")));
        wireMock.stubFor(post(urlEqualTo("/app/installations/" + INSTALLATION_ID + "/access_tokens"))
                .willReturn(okJson("{\"token\":\"ghs_token\",\"expires_at\":\""
                        + Instant.now().plusSeconds(3600) + "\"}")));
    }

    private GitCourseConfig courseConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }

    private CreateTemplateCommand templateCommand() {
        return new CreateTemplateCommand("https://github.com/" + BASE_REPOSITORY, ORGANIZATION, REPOSITORY,
                "Exercise template");
    }

    private CreateWorkspaceCommand studentCommand() {
        return new CreateWorkspaceCommand("https://github.com/" + BASE_REPOSITORY, REPOSITORY, "main",
                "student-1", AccessLevel.NONE, "course-1");
    }

    private void stubStudentTemplate() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + BASE_REPOSITORY)).willReturn(okJson(
                "{\"full_name\":\"" + BASE_REPOSITORY + "\",\"private\":true,\"is_template\":true}")));
    }

    private static String repositoryJson() {
        return "{\"full_name\":\"" + REPOSITORY_REFERENCE + "\",\"html_url\":\"https://github.com/"
                + REPOSITORY_REFERENCE + "\",\"default_branch\":\"main\"}";
    }

    private static String reusedRepositoryJson(boolean template) {
        return "{\"full_name\":\"" + REPOSITORY_REFERENCE + "\",\"html_url\":\"https://github.com/"
                + REPOSITORY_REFERENCE + "\",\"default_branch\":\"main\",\"is_template\":" + template + "}";
    }

    private static String referenceJson(String branch, String sha) {
        return "{\"ref\":\"refs/heads/" + branch + "\",\"object\":{\"sha\":\"" + sha + "\"}}";
    }

    /**
     * Clock that never sleeps: a sleep only advances the time it reports.
     */
    private static final class FakeClock implements PollingClock {

        private final List<Long> sleeps = new ArrayList<>();
        private long now;
        private long advancePerRead;
        private boolean interruptOnSleep;

        @Override
        public long nowMillis() {
            now += advancePerRead;
            return now;
        }

        @Override
        public void sleep(long millis) throws InterruptedException {
            if (interruptOnSleep) {
                throw new InterruptedException("test interruption");
            }
            sleeps.add(millis);
            now += millis;
        }
    }
}
