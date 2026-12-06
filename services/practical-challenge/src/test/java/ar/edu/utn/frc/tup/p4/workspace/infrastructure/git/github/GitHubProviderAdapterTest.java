package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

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
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.unauthorized;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitHubProviderAdapterTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "attempt-repo";
    private static final String REPOSITORY_REFERENCE = ORGANIZATION + "/" + REPOSITORY;
    private static final String BASE_REPOSITORY = "Acme/attempt-template";
    private static final String BRANCH = "main";
    private static final long INSTALLATION_ID = 4242L;
    private static final String INSTALLATIONS_URL = "/app/installations";
    private static final String TOKEN_URL = "/app/installations/" + INSTALLATION_ID + "/access_tokens";
    private static final String REPOSITORY_URL = "/repos/" + REPOSITORY_REFERENCE;
    private static final String TEMPLATE_URL = "/repos/" + BASE_REPOSITORY;
    private static final String GENERATE_URL = "/repos/" + BASE_REPOSITORY + "/generate";
    private static final String HEAD_REF_URL = REPOSITORY_URL + "/git/ref/heads/" + BRANCH;
    private static final String DEFAULT_HEAD_REF_URL = REPOSITORY_URL + "/git/ref/heads/main";
    private static final String UPDATE_REF_URL = REPOSITORY_URL + "/git/refs/heads/" + BRANCH;
    private static final String HIDDEN_HEAD_REF_URL = REPOSITORY_URL + "/git/ref/heads/tests";
    private static final String HIDDEN_UPDATE_REF_URL = REPOSITORY_URL + "/git/refs/heads/tests";
    private static final String CREATE_REF_URL = REPOSITORY_URL + "/git/refs";
    private static final String BLOBS_URL = REPOSITORY_URL + "/git/blobs";
    private static final String TREES_URL = REPOSITORY_URL + "/git/trees";
    private static final String COMMITS_URL = REPOSITORY_URL + "/git/commits";
    private static final String HISTORY_URL = REPOSITORY_URL + "/commits";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static String privateKeyPem;

    private GitHubProviderAdapter adapter;
    private WorkspaceGitProperties properties;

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
        properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(5000);
        properties.setGenerateReadyDelayMs(1);
        properties.setEditorRoot("template");
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKeyRef("test:app-key");
        properties.getGithub().setOrganization(ORGANIZATION);
        SecretStore secretStore = reference -> Optional.of(privateKeyPem);
        GitHubInstallationTokenProvider tokenProvider = new GitHubInstallationTokenProvider(
                RestClient.builder(), properties, new GitCredentialResolver(secretStore));
        adapter = new GitHubProviderAdapter(RestClient.builder(), properties, tokenProvider);
    }

    @Test
    void returnsAnExistingRepositoryAndUsesMainAsItsDefaultBranch() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("existing-head"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
        assertThat(repository.httpUrl()).isEqualTo("https://github.com/" + REPOSITORY_REFERENCE);
        assertThat(repository.defaultBranch()).isEqualTo("main");
        assertThat(repository.headCommitSha()).isEqualTo("existing-head");
        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(getRequestedFor(urlEqualTo(REPOSITORY_URL))
                .withHeader("Accept", equalTo("application/vnd.github+json"))
                .withHeader("X-GitHub-Api-Version", equalTo("2022-11-28"))
                .withHeader("Authorization", matching("Bearer .+")));
    }

    @Test
    void verifiesMatchingTreesDespiteDifferentCommitIdentities() {
        stubSnapshot("shared-tree", "shared-tree");
        var snapshot = adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                snapshotRepository(), "a".repeat(40));
        assertThat(snapshot.templateCommitSha()).isEqualTo("a".repeat(40));
        assertThat(snapshot.workspaceCommitSha()).isEqualTo("branch-commit");
        assertThat(snapshot.treeSha()).isEqualTo("shared-tree");
        wireMock.verify(1, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
        assertThat(wireMock.getAllServeEvents()).allMatch(event ->
                !event.getRequest().getMethod().getName().equals("PATCH"));
        wireMock.verify(0, postRequestedFor(urlPathMatching(".*/git/refs")));
    }

    @Test
    void rejectsDriftInsteadOfRepairingStudentFiles() {
        stubSnapshot("expected-tree", "modified-tree");
        assertThatThrownBy(() -> adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                snapshotRepository(), "a".repeat(40)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo(TREES_URL)));
        wireMock.verify(0, patchRequestedFor(urlEqualTo(UPDATE_REF_URL)));
    }

    @Test
    void rejectsBlankTreesEvenWhenTheyMatch() {
        stubSnapshot("", "");
        assertThatThrownBy(() -> adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                snapshotRepository(), "a".repeat(40)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
    }

    @Test
    void rejectsMutableOrMissingTemplateReferencesBeforeCallingGitHub() {
        for (String ref : java.util.Arrays.asList(null, "", "main", "short-sha")) {
            assertThatThrownBy(() -> adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                    snapshotRepository(), ref)).isInstanceOf(ChallengeTemplateNotReadyException.class);
        }
        assertThat(wireMock.getAllServeEvents()).isEmpty();
    }

    @Test
    void doesNotReportVerificationWhenTheProviderOmitsTheTree() {
        stubSnapshot("expected-tree", "expected-tree");
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/branch-commit")).willReturn(okJson("{}")));
        assertThatThrownBy(() -> adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                snapshotRepository(), "a".repeat(40)))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException.class);
    }

    @Test
    void propagatesProviderAuthenticationFailuresDuringVerification() {
        stubSnapshot("expected-tree", "expected-tree");
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(unauthorized()));
        assertThatThrownBy(() -> adapter.verifyTemplateSnapshot(courseConfig(), workspaceCommand(),
                snapshotRepository(), "a".repeat(40))).isInstanceOf(ProviderAuthException.class);
    }

    private void stubSnapshot(String templateTree, String workspaceTree) {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson(referenceJson("branch-commit"))));
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL + "/git/commits/" + "a".repeat(40)))
                .willReturn(okJson("{\"tree\":{\"sha\":\"" + templateTree + "\"}}")));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/branch-commit"))
                .willReturn(okJson("{\"tree\":{\"sha\":\"" + workspaceTree + "\"}}")));
    }

    private ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository snapshotRepository() {
        return new WorkspaceRepository(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE,
                "main", "irrelevant-default-head");
    }

    @Test
    void doesNotCreateAnAttemptBranchOnAnExistingRepository() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.headCommitSha()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(0, postRequestedFor(urlPathMatching(".*/git/refs")));
    }

    @Test
    void generatesAMissingRepositoryWithoutCreatingAnotherBranch() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(okJson(templateJson(true, true))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
        assertThat(repository.defaultBranch()).isEqualTo("main");
        assertThat(repository.headCommitSha()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        wireMock.verify(postRequestedFor(urlEqualTo(GENERATE_URL))
                .withRequestBody(matchingJsonPath("$.include_all_branches", equalTo("false"))));
        wireMock.verify(0, postRequestedFor(urlPathMatching(".*/git/refs")));
    }

    @Test
    void returnsAnExistingTemplateRepositoryAsIs() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE,
                        "https://github.com/" + REPOSITORY_REFERENCE, true))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .willReturn(okJson(referenceJson("existing-template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
        assertThat(repository.headCommitSha()).isEqualTo("existing-template-head");
        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
        wireMock.verify(0, patchRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void createsTheTemplateRepositoryAndRecordsItsHeadAsTheVersionSha() {
        stubAuth();
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
        assertThat(repository.httpUrl()).isEqualTo("https://github.com/" + REPOSITORY_REFERENCE);
        assertThat(repository.defaultBranch()).isEqualTo("main");
        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(postRequestedFor(urlEqualTo(GENERATE_URL))
                .withRequestBody(matchingJsonPath("$.include_all_branches", equalTo("true"))));
        wireMock.verify(patchRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void retriesTheTemplateHeadLookupWhileTheGeneratedRepositoryIsNotReadyYet() {
        stubAuth();
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .inScenario("generate-ready")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409))
                .willSetStateTo("ready"));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .inScenario("generate-ready")
                .whenScenarioStateIs("ready")
                .willReturn(okJson(referenceJson("template-head"))));

        WorkspaceRepository repository = adapter.createTemplateRepository(courseConfig(), templateCommand());

        assertThat(repository.headCommitSha()).isEqualTo("template-head");
        wireMock.verify(2, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
    }

    @Test
    void givesUpOnTheTemplateHeadLookupAfterExhaustingTheReadyRetries() {
        stubAuth();
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(patch(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> adapter.createTemplateRepository(courseConfig(), templateCommand()))
                .isInstanceOf(RepositoryConflictException.class);

        wireMock.verify(5, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
    }

    @Test
    void retriesTheStudentHeadLookupWhileTheGeneratedRepositoryIsNotReadyYet() {
        stubAuth();
        stubStudentGeneration();
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .inScenario("student-ready")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(404))
                .willSetStateTo("second"));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .inScenario("student-ready")
                .whenScenarioStateIs("second")
                .willReturn(aResponse().withStatus(409))
                .willSetStateTo("ready"));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .inScenario("student-ready")
                .whenScenarioStateIs("ready")
                .willReturn(okJson(referenceJson("student-head"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.headCommitSha()).isEqualTo("student-head");
        wireMock.verify(3, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
        wireMock.verify(1, postRequestedFor(urlEqualTo(GENERATE_URL)));
    }

    @Test
    void givesUpOnTheStudentHeadLookupAfterExhaustingTheReadyRetries() {
        stubAuth();
        stubStudentGeneration();
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ProviderNotFoundException.class);

        wireMock.verify(5, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
    }

    private void stubStudentGeneration() {
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(okJson(templateJson(true, true))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
    }

    @Test
    void readsTheMainBranchOfTheGeneratedRepository() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(okJson(templateJson(true, true))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo(GENERATE_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.headCommitSha()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        wireMock.verify(0, postRequestedFor(urlPathMatching(".*/git/refs")));
    }

    @Test
    void failsWhenTheChallengeTemplateRepositoryDoesNotExist() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(notFound()));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("does not exist");

        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
    }

    @Test
    void failsWhenTheChallengeTemplateRepositoryIsNotPrivate() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(okJson(templateJson(false, true))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("not private");

        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
    }

    @Test
    void failsWhenTheChallengeTemplateRepositoryIsNotMarkedAsATemplate() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(TEMPLATE_URL)).willReturn(okJson(templateJson(true, false))));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(notFound()));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("not marked as a template");

        wireMock.verify(0, postRequestedFor(urlEqualTo(GENERATE_URL)));
    }

    @Test
    void failsWithAConflictOnTheFirstAttemptWithNoRetry() {
        // The adapter no longer retries a conflict itself: retrying belongs to
        // WorkspaceService, which owns the attempt lock the retry runs under
        // (see WorkspaceServiceTest#syncRetriesOnceWhenTheProviderReportsAConflict).
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/head-1")).willReturn(okJson(commitJson("head-1", "tree-1"))));
        wireMock.stubFor(post(urlEqualTo(BLOBS_URL)).willReturn(okJson(blobJson("blob-1"))));
        wireMock.stubFor(post(urlEqualTo(TREES_URL)).willReturn(okJson(treeJson("tree-2"))));
        wireMock.stubFor(post(urlEqualTo(COMMITS_URL)).willReturn(okJson(commitJson("commit-2", "tree-2"))));
        wireMock.stubFor(patch(urlEqualTo(UPDATE_REF_URL)).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> adapter.commitCode(courseConfig(), REPOSITORY_REFERENCE, commitCommand()))
                .isInstanceOf(RepositoryConflictException.class);

        assertThat(mutationCalls()).containsExactly(BLOBS_URL, TREES_URL, COMMITS_URL, UPDATE_REF_URL);
        wireMock.verify(1, getRequestedFor(urlEqualTo(HEAD_REF_URL)));
        wireMock.verify(1, patchRequestedFor(urlEqualTo(UPDATE_REF_URL)));
    }

    @Test
    void createsTheHiddenTestsBranchFromTheGeneratedTemplateMainBranch() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HIDDEN_HEAD_REF_URL))
                .inScenario("hidden-branch-created")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(notFound())
                .willSetStateTo("created"));
        wireMock.stubFor(get(urlEqualTo(HIDDEN_HEAD_REF_URL))
                .inScenario("hidden-branch-created")
                .whenScenarioStateIs("created")
                .willReturn(okJson(referenceJson("tests-head"))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL))
                .willReturn(okJson(referenceJson("main-head"))));
        wireMock.stubFor(post(urlEqualTo(CREATE_REF_URL))
                .willReturn(okJson(referenceJson("main-head"))));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/tests-head"))
                .willReturn(okJson(commitJson("tests-head", "main-tree"))));
        wireMock.stubFor(post(urlEqualTo(BLOBS_URL)).willReturn(okJson(blobJson("hidden-blob"))));
        wireMock.stubFor(post(urlEqualTo(TREES_URL)).willReturn(okJson(treeJson("tests-tree"))));
        wireMock.stubFor(post(urlEqualTo(COMMITS_URL)).willReturn(okJson(commitJson("tests-commit", "tests-tree"))));
        wireMock.stubFor(patch(urlEqualTo(HIDDEN_UPDATE_REF_URL))
                .willReturn(okJson(referenceJson("tests-commit"))));

        CommitResult result = adapter.commitBranch(courseConfig(), REPOSITORY_REFERENCE,
                new CommitCommand("tests", "Add hidden tests", "teacher", "teacher@example.edu",
                        List.of(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                                "class HiddenTest {}")), List.of()));

        assertThat(result.branch()).isEqualTo("tests");
        wireMock.verify(postRequestedFor(urlEqualTo(CREATE_REF_URL))
                .withRequestBody(matchingJsonPath("$.ref", equalTo("refs/heads/tests")))
                .withRequestBody(matchingJsonPath("$.sha", equalTo("main-head"))));
        wireMock.verify(patchRequestedFor(urlEqualTo(HIDDEN_UPDATE_REF_URL)));
    }

    @Test
    void servesOnlyTheFilesInsideTheEditorRoot() {
        stubAuth();
        String content = Base64.getEncoder().encodeToString("package ar.edu.utn; class Main {}"
                .getBytes(StandardCharsets.UTF_8));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + BRANCH + "?recursive=1"))
                .willReturn(okJson(treeListingJson())));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-main"))
                .willReturn(okJson(blobContentJson(content))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-pom"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "<project/>".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-readme"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "# Challenge".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-public"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "class PublicTest {}".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-grading"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "# fixture only; no Sandbox settings asserted".getBytes(StandardCharsets.UTF_8))))));

        List<WorkspaceFile> files = adapter.getFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH, false);

        assertThat(files).extracting(WorkspaceFile::path).containsExactlyInAnyOrder(
                "template/src/main/java/ar/edu/utn/Main.java", "template/pom.xml", "template/README.md",
                "template/src/test/java/ar/edu/utn/visible/PublicTest.java");
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-test")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-other")));
    }

    @Test
    void frozenSubmissionExcludesSymlinksAndProtectedFilesBeforeFetchingBlobs() {
        stubAuth();
        String sha = "a".repeat(40);
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + sha + "?recursive=1"))
                .willReturn(okJson("""
                        {"tree":[
                          {"path":"template/Main.java","mode":"100644","type":"blob","sha":"blob-main"},
                          {"path":"template/link","mode":"120000","type":"blob","sha":"blob-link"},
                          {"path":"template/tests/Test.java","mode":"100644","type":"blob","sha":"blob-test"},
                          {"path":"template/grading.yml","mode":"100644","type":"blob","sha":"blob-grade"},
                          {"path":"template/../private","mode":"100644","type":"blob","sha":"blob-private"}
                        ]}
                        """)));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-main"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder()
                        .encodeToString("class Main {}".getBytes(StandardCharsets.UTF_8))))));
        assertThat(adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, sha))
                .containsExactly(new WorkspaceFile("template/Main.java", "class Main {}"));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-link")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-test")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-grade")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-private")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(HEAD_REF_URL)));
    }

    @Test
    void servesTheTestsFolderWhenTheCallerAsksForIt() {
        stubAuth();
        String content = Base64.getEncoder().encodeToString("package ar.edu.utn; class Main {}"
                .getBytes(StandardCharsets.UTF_8));
        String testContent = Base64.getEncoder().encodeToString("class MainTest {}".getBytes(StandardCharsets.UTF_8));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + BRANCH + "?recursive=1"))
                .willReturn(okJson(treeListingJson())));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-main"))
                .willReturn(okJson(blobContentJson(content))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-test"))
                .willReturn(okJson(blobContentJson(testContent))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-pom"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "<project/>".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-readme"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "# Challenge".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-public"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "class PublicTest {}".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-grading"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "# fixture only; no Sandbox settings asserted".getBytes(StandardCharsets.UTF_8))))));

        List<WorkspaceFile> files = adapter.getFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH, true);

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactlyInAnyOrder("template/src/main/java/ar/edu/utn/Main.java", "template/pom.xml",
                        "template/README.md", "template/src/test/java/ar/edu/utn/visible/PublicTest.java",
                        "template/tests/grading.yml",
                        "template/tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void frozenSubmissionStopsFetchingAfterTheCumulativeBudgetIsExceeded() {
        stubAuth();
        properties.setSubmissionMaxFileBytes(8);
        properties.setSubmissionMaxTotalBytes(6);
        String sha = "a".repeat(40);
        wireMock.stubFor(get(urlEqualTo(TREES_URL + "/" + sha + "?recursive=1")).willReturn(okJson("""
                {"tree":[
                  {"path":"template/A.java","mode":"100644","type":"blob","sha":"blob-a"},
                  {"path":"template/B.java","mode":"100644","type":"blob","sha":"blob-b"},
                  {"path":"template/C.java","mode":"100644","type":"blob","sha":"blob-c"}
                ]}
                """)));
        for (String blob : List.of("blob-a", "blob-b", "blob-c")) {
            wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/" + blob)).willReturn(okJson(blobContentJson(
                    Base64.getEncoder().encodeToString("abcd".getBytes(StandardCharsets.UTF_8))))));
        }
        assertThatThrownBy(() -> adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, sha))
                .isInstanceOf(SubmissionReviewTooLargeException.class);
        wireMock.verify(1, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-a")));
        wireMock.verify(1, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-b")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-c")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(HEAD_REF_URL)));
    }

    @Test
    void failsClosedOnATruncatedRecursiveListingAndNeverCachesThePartialTree() {
        stubAuth();
        String sha = "b".repeat(40);
        String treeUrl = TREES_URL + "/" + sha + "?recursive=1";
        wireMock.stubFor(get(urlEqualTo(treeUrl))
                .inScenario("truncated-certification-listing")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("""
                        {"tree":[
                          {"path":"template/README.md","mode":"100644","type":"blob","sha":"blob-readme"}
                        ],"truncated":true}
                        """))
                .willSetStateTo("complete"));
        wireMock.stubFor(get(urlEqualTo(treeUrl))
                .inScenario("truncated-certification-listing")
                .whenScenarioStateIs("complete")
                .willReturn(okJson("""
                        {"tree":[
                          {"path":"template/README.md","mode":"100644","type":"blob","sha":"blob-readme"}
                        ],"truncated":false}
                        """)));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-readme"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "# Challenge".getBytes(StandardCharsets.UTF_8))))));

        assertThatThrownBy(() -> adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, sha))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        wireMock.verify(0, getRequestedFor(urlEqualTo(BLOBS_URL + "/blob-readme")));

        assertThat(adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, sha))
                .containsExactly(new WorkspaceFile("template/README.md", "# Challenge"));
        wireMock.verify(2, getRequestedFor(urlEqualTo(treeUrl)));
    }

    @Test
    void editorReadsDoNotApplySubmissionReviewBudgets() {
        properties.setSubmissionMaxTotalBytes(0);
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(TREES_URL + "/" + BRANCH + "?recursive=1"))
                .willReturn(okJson("{\"tree\":[]}")));
        assertThat(adapter.getFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH, true)).isEmpty();
    }

    @Test
    void readsTheCommitHistoryOfTheRequestedBranchAndClampsThePageSize() {
        stubAuth();
        wireMock.stubFor(get(urlPathEqualTo(HISTORY_URL)).willReturn(okJson(historyJson())));

        List<CommitSummary> history = adapter.getCommitHistory(courseConfig(), REPOSITORY_REFERENCE, BRANCH, 5);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).sha()).isEqualTo("commit-sha-1");
        assertThat(history.get(0).message()).isEqualTo("Save attempt " + BRANCH);
        assertThat(history.get(0).authorName()).isEqualTo("student-1");
        assertThat(history.get(0).committedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        wireMock.verify(getRequestedFor(urlPathEqualTo(HISTORY_URL))
                .withQueryParam("sha", equalTo(BRANCH))
                .withQueryParam("per_page", equalTo("5")));
    }

    @Test
    void capsTheCommitHistoryPageSizeAtTheProviderMaximum() {
        stubAuth();
        wireMock.stubFor(get(urlPathEqualTo(HISTORY_URL)).willReturn(okJson("[]")));

        adapter.getCommitHistory(courseConfig(), REPOSITORY_REFERENCE, BRANCH, 500);

        wireMock.verify(getRequestedFor(urlPathEqualTo(HISTORY_URL))
                .withQueryParam("sha", equalTo(BRANCH))
                .withQueryParam("per_page", equalTo("100")));
    }

    @Test
    void reportsThePreFlightStatusThroughTheInstallationTokenProvider() {
        stubAuth();

        WorkspaceGitStatus status = adapter.checkStatus(courseConfig());

        assertThat(status.authorized()).isTrue();
        assertThat(status.organization()).isEqualTo(ORGANIZATION);
        assertThat(status.installationId()).isEqualTo(INSTALLATION_ID);
        assertThat(status.checkedAt()).isNotNull();
    }

    @Test
    void mapsUnauthorizedToAnAuthException() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(unauthorized()));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ProviderAuthException.class);
    }

    @Test
    void mapsRateLimitToARateLimitExceptionWithTheRetryAfterSeconds() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "42")));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ProviderRateLimitException.class)
                .satisfies(ex -> assertThat(((ProviderRateLimitException) ex).getRetryAfterSeconds()).isEqualTo(42L));
    }

    @Test
    void mapsServerErrorsToATransientException() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(serverError()));

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand()))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void readsEveryFileOfTheReferenceWithoutTheEditorProjection() {
        stubAuth();
        String content = Base64.getEncoder().encodeToString("class Main {}".getBytes(StandardCharsets.UTF_8));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/tests?recursive=1"))
                .willReturn(okJson(treeListingJson())));
        wireMock.stubFor(get(urlMatching(BLOBS_URL + "/blob-.*"))
                .willReturn(okJson(blobContentJson(content))));

        List<WorkspaceFile> files = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, "tests");

        assertThat(files).extracting(WorkspaceFile::path).containsExactlyInAnyOrder(
                "template/src/main/java/ar/edu/utn/Main.java", "template/pom.xml", "template/README.md",
                "template/src/test/java/ar/edu/utn/visible/PublicTest.java", "template/tests/grading.yml",
                "template/tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "other/File.java");
    }

    @Test
    void createsTheTestsBranchFromTheHeadOfMainWhenItDoesNotExist() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/ref/heads/test")).willReturn(notFound()));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("main-head"))));
        wireMock.stubFor(post(urlEqualTo(REPOSITORY_URL + "/git/refs")).willReturn(okJson(referenceJson("main-head"))));

        adapter.ensureBranch(courseConfig(), REPOSITORY_REFERENCE, "test", "main");

        wireMock.verify(postRequestedFor(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .withRequestBody(equalToJson("{\"ref\":\"refs/heads/test\",\"sha\":\"main-head\"}")));
    }

    @Test
    void leavesAnExistingTestsBranchUntouched() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/ref/heads/test"))
                .willReturn(okJson(referenceJson("test-head"))));

        adapter.ensureBranch(courseConfig(), REPOSITORY_REFERENCE, "test", "main");

        wireMock.verify(0, postRequestedFor(urlEqualTo(REPOSITORY_URL + "/git/refs")));
        wireMock.verify(0, getRequestedFor(urlEqualTo(DEFAULT_HEAD_REF_URL)));
    }

    @Test
    void comparesTheStartingCommitWithTheSubmissionAndMapsEveryChangeStatus() {
        stubAuth();
        String base = "b".repeat(40);
        String head = "a".repeat(40);
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/compare/" + base + "..." + head)).willReturn(okJson("""
                {"status":"ahead","files":[
                  {"filename":"template/Added.java","status":"added","additions":3,"deletions":0,"patch":"@@ +a"},
                  {"filename":"template/Copied.java","status":"copied","additions":1,"deletions":0},
                  {"filename":"template/Changed.java","status":"changed","additions":1,"deletions":1,"patch":"@@ c"},
                  {"filename":"template/Modified.java","status":"modified","additions":2,"deletions":2,"patch":"@@ m"},
                  {"filename":"template/Removed.java","status":"removed","additions":0,"deletions":4,"patch":"@@ r"},
                  {"filename":"template/New.java","previous_filename":"template/Old.java","status":"renamed",
                   "additions":0,"deletions":0},
                  {"filename":"template/Same.java","status":"unchanged","additions":0,"deletions":0},
                  {"filename":"template/Binary.png","status":"modified","additions":0,"deletions":0}
                ]}
                """)));
        SubmissionDiff diff = adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, base, head);
        assertThat(diff.truncated()).isFalse();
        assertThat(diff.files()).containsExactly(
                new SubmissionFileChange("template/Added.java", null, SubmissionFileChangeStatus.ADDED, 3, 0, "@@ +a"),
                new SubmissionFileChange("template/Copied.java", null, SubmissionFileChangeStatus.ADDED, 1, 0, null),
                new SubmissionFileChange("template/Changed.java", null, SubmissionFileChangeStatus.MODIFIED, 1, 1, "@@ c"),
                new SubmissionFileChange("template/Modified.java", null, SubmissionFileChangeStatus.MODIFIED, 2, 2, "@@ m"),
                new SubmissionFileChange("template/Removed.java", null, SubmissionFileChangeStatus.REMOVED, 0, 4, "@@ r"),
                new SubmissionFileChange("template/New.java", "template/Old.java", SubmissionFileChangeStatus.RENAMED,
                        0, 0, null),
                new SubmissionFileChange("template/Binary.png", null, SubmissionFileChangeStatus.MODIFIED, 0, 0, null));
    }

    @Test
    void comparisonDropsHiddenPathsAndRenamesFromThemBecomeAdded() {
        stubAuth();
        String base = "b".repeat(40);
        String head = "a".repeat(40);
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/compare/" + base + "..." + head)).willReturn(okJson("""
                {"files":[
                  {"filename":"template/tests/Test.java","status":"modified","additions":1,"deletions":0,"patch":"+t"},
                  {"filename":"template/grading.yml","status":"modified","additions":1,"deletions":0,"patch":"+g"},
                  {"filename":".github/workflows/ci.yml","status":"added","additions":1,"deletions":0,"patch":"+c"},
                  {"filename":"src/test/Main.java","status":"added","additions":1,"deletions":0,"patch":"+m"},
                  {"filename":"template/Renamed.java","previous_filename":"template/tests/Old.java",
                   "status":"renamed","additions":1,"deletions":0,"patch":"+r"}
                ]}
                """)));
        SubmissionDiff diff = adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, base, head);
        assertThat(diff.files()).containsExactly(new SubmissionFileChange("template/Renamed.java", null,
                SubmissionFileChangeStatus.ADDED, 1, 0, null));
        assertThat(diff.files().get(0).patch()).isNull();
    }

    @Test
    void comparisonReportsTruncationAtTheProviderFileCap() {
        stubAuth();
        String base = "b".repeat(40);
        String head = "a".repeat(40);
        String files = IntStream.range(0, 300)
                .mapToObj(index -> "{\"filename\":\"template/F" + index + ".java\",\"status\":\"modified\","
                        + "\"additions\":1,\"deletions\":0,\"patch\":\"+x\"}")
                .collect(Collectors.joining(","));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/compare/" + base + "..." + head))
                .willReturn(okJson("{\"files\":[" + files + "]}")));
        SubmissionDiff diff = adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, base, head);
        assertThat(diff.truncated()).isTrue();
        assertThat(diff.files()).hasSize(300);
    }

    @Test
    void comparisonRejectsReferencesThatAreNotFullCommitShasBeforeCallingGitHub() {
        assertThatThrownBy(() -> adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, "main",
                "a".repeat(40))).isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThatThrownBy(() -> adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, "b".repeat(40),
                "HEAD")).isInstanceOf(WorkspaceNotConfiguredException.class);
        wireMock.verify(0, getRequestedFor(urlPathMatching(".*/compare/.*")));
    }

    @Test
    void cleanupPreservesWhenReferenceEvidenceIsMissing() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs")).willReturn(okJson("null")));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, null);

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        assertThat(result.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.OWNERSHIP_UNPROVEN);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupPreservesWhenTheGeneratedHeadWasNeverPersisted() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"head-sha\"}}]")));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, null);

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        assertThat(result.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.HAS_STUDENT_WORK);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupPreservesMalformedReferenceEvidence() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\"}]")));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, "head-sha");

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        assertThat(result.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.HAS_STUDENT_WORK);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupPreservesAnExtraBranchEvenAtThePersistedHead() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs")).willReturn(okJson("["
                + "{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"head-sha\"}},"
                + "{\"ref\":\"refs/heads/student\",\"object\":{\"sha\":\"head-sha\"}}]")));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, "head-sha");

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        assertThat(result.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.HAS_STUDENT_WORK);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupDeletesARepositoryWithNoReferences() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs")).willReturn(okJson("[]")));
        wireMock.stubFor(delete(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(204)));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, null);

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.DELETED);
    }

    @Test
    void cleanupPreservesAnExtraEmptyOrRevertedCommit() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"head-sha\"}}]")));
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/commits/head-sha"))
                .willReturn(okJson(commitJson("head-sha", "template-tree"))));
        wireMock.stubFor(get(urlPathEqualTo(HISTORY_URL)).willReturn(okJson("[" + appCommit("head-sha",
                "Save attempt main") + "," + appCommit("parent-sha", "Initialize workspace from template "
                + "a".repeat(40)) + "," + appCommit("base-sha", "Initialize the repository for the workspace "
                + "snapshot") + "]")));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, "generated-head");

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        assertThat(result.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.HAS_STUDENT_WORK);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupDeletesAnExactPersistedGeneratedHeadSnapshot() {
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"head-sha\"}}]")));
        wireMock.stubFor(delete(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(204)));

        var result = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, "head-sha");

        assertThat(result.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.DELETED);
        wireMock.verify(deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));
    }

    @Test
    void cleanupPreservesAnOwnershipMismatchAndDeletesAnExactBoundHead() {
        stubAuth();
        stubCleanupRepository("practical-attempt:another-attempt");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"bound-head\"}}]")));

        var mismatch = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, null);
        assertThat(mismatch.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.PRESERVED);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(REPOSITORY_URL)));

        wireMock.resetAll();
        stubAuth();
        stubCleanupRepository("practical-attempt:attempt-1");
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/refs"))
                .willReturn(okJson("[{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"bound-head\"}}]")));
        wireMock.stubFor(delete(urlEqualTo(REPOSITORY_URL)).willReturn(aResponse().withStatus(204)));

        var bound = adapter.deleteOwnedStudentRepository(courseConfig(), REPOSITORY,
                "practical-attempt:attempt-1", null, "bound-head");
        assertThat(bound.status()).isEqualTo(
                ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult.Status.DELETED);
    }

    private void stubCleanupRepository(String description) {
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(okJson("{\"full_name\":\"" + REPOSITORY_REFERENCE
                + "\",\"html_url\":\"https://github.com/" + REPOSITORY_REFERENCE
                + "\",\"default_branch\":\"main\",\"private\":true,\"description\":\"" + description
                + "\"}")));
    }

    private static String appCommit(String sha, String message) {
        return "{\"sha\":\"" + sha + "\",\"commit\":{\"message\":\"" + message
                + "\",\"author\":{\"name\":\"practical-challenge-service\","
                + "\"email\":\"practical-challenge-service@students.local\","
                + "\"date\":\"2026-01-01T00:00:00Z\"}}}";
    }

    private void stubAuth() {
        wireMock.stubFor(get(urlEqualTo(INSTALLATIONS_URL))
                .willReturn(okJson("[{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION + "\"}}]")));
        wireMock.stubFor(post(urlEqualTo(TOKEN_URL))
                .willReturn(okJson("{\"token\":\"ghs_token\",\"expires_at\":\""
                        + Instant.now().plusSeconds(3600) + "\"}")));
    }

    private List<String> mutationCalls() {
        List<String> calls = new ArrayList<>();
        for (ServeEvent event : wireMock.getAllServeEvents()) {
            String method = event.getRequest().getMethod().getName();
            String url = event.getRequest().getUrl();
            boolean mutation = "POST".equals(method) || "PATCH".equals(method);
            boolean relevant = url.equals(BLOBS_URL) || url.equals(TREES_URL)
                    || url.equals(COMMITS_URL) || url.equals(UPDATE_REF_URL);
            if (mutation && relevant) {
                calls.add(url);
            }
        }
        Collections.reverse(calls);
        return calls;
    }

    private GitCourseConfig courseConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }

    private CreateWorkspaceCommand workspaceCommand() {
        return new CreateWorkspaceCommand("https://github.com/" + BASE_REPOSITORY, REPOSITORY, BRANCH,
                "student-1", AccessLevel.NONE, "course-1");
    }

    private CreateTemplateCommand templateCommand() {
        return new CreateTemplateCommand("https://github.com/" + BASE_REPOSITORY, ORGANIZATION, REPOSITORY,
                "Exercise template");
    }

    private CommitCommand commitCommand() {
        return new CommitCommand(BRANCH, "Save attempt " + BRANCH, "student-1", "student-1@students.local",
                List.of(new WorkspaceFile("template/Main.java", "class Main {}")), List.of());
    }

    private static String repositoryJson(String fullName, String htmlUrl) {
        return repositoryJson(fullName, htmlUrl, false);
    }

    private static String repositoryJson(String fullName, String htmlUrl, boolean template) {
        return "{\"full_name\":\"" + fullName + "\",\"html_url\":\"" + htmlUrl
                + "\",\"default_branch\":\"main\",\"is_template\":" + template + "}";
    }

    private static String templateJson(boolean privateRepository, boolean template) {
        return "{\"full_name\":\"" + BASE_REPOSITORY + "\",\"default_branch\":\"main\",\"private\":"
                + privateRepository + ",\"is_template\":" + template + "}";
    }

    private static String referenceJson(String sha) {
        return "{\"ref\":\"refs/heads/" + BRANCH + "\",\"object\":{\"sha\":\"" + sha + "\"}}";
    }

    private static String commitJson(String sha, String treeSha) {
        return "{\"sha\":\"" + sha + "\",\"tree\":{\"sha\":\"" + treeSha + "\"}}";
    }

    private static String blobJson(String sha) {
        return "{\"sha\":\"" + sha + "\"}";
    }

    private static String treeJson(String sha) {
        return "{\"sha\":\"" + sha + "\"}";
    }

    private static String blobContentJson(String content) {
        return "{\"content\":\"" + content + "\",\"encoding\":\"base64\"}";
    }

    private static String historyJson() {
        return "[{\"sha\":\"commit-sha-1\",\"commit\":{\"message\":\"Save attempt " + BRANCH + "\","
                + "\"author\":{\"name\":\"student-1\",\"email\":\"student-1@students.local\","
                + "\"date\":\"2026-01-01T00:00:00Z\"}}}]";
    }

    private static String treeListingJson() {
        return "{\"tree\":["
                + "{\"path\":\"template/src/main/java/ar/edu/utn/Main.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-main\"},"
                + "{\"path\":\"template/pom.xml\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-pom\"},"
                + "{\"path\":\"template/README.md\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-readme\"},"
                + "{\"path\":\"template/src/test/java/ar/edu/utn/visible/PublicTest.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-public\"},"
                + "{\"path\":\"template/tests/grading.yml\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-grading\"},"
                + "{\"path\":\"template/tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-test\"},"
                + "{\"path\":\"template\",\"mode\":\"040000\",\"type\":\"tree\",\"sha\":\"tree-root\"},"
                + "{\"path\":\"other/File.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-other\"}"
                + "]}";
    }

    @Test
    void commitsCodeAndReturnsTheNewCommitOfTheAttemptBranch() {
        stubSuccessfulCommit();

        CommitResult result = adapter.commitCode(courseConfig(), REPOSITORY_REFERENCE, commitCommand());

        assertThat(result.commitSha()).isEqualTo("commit-2");
        assertThat(result.branch()).isEqualTo(BRANCH);
        assertThat(result.committedAt()).isNotNull();
        wireMock.verify(patchRequestedFor(urlEqualTo(UPDATE_REF_URL)));
    }

    @Test
    void commitsOnAnExistingBranchWithoutRecreatingIt() {
        stubSuccessfulCommit();

        CommitResult result = adapter.commitBranch(courseConfig(), REPOSITORY_REFERENCE, commitCommand());

        assertThat(result.commitSha()).isEqualTo("commit-2");
        wireMock.verify(0, postRequestedFor(urlEqualTo(CREATE_REF_URL)));
    }

    @Test
    void writesDeletedPathTreeEntriesWithANullSha() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/head-1")).willReturn(okJson(commitJson("head-1", "tree-1"))));
        wireMock.stubFor(post(urlEqualTo(TREES_URL)).willReturn(okJson(treeJson("tree-2"))));
        wireMock.stubFor(post(urlEqualTo(COMMITS_URL)).willReturn(okJson(commitJson("commit-2", "tree-2"))));
        wireMock.stubFor(patch(urlEqualTo(UPDATE_REF_URL)).willReturn(okJson(referenceJson("commit-2"))));

        adapter.commitCode(courseConfig(), REPOSITORY_REFERENCE, new CommitCommand(BRANCH, "Delete file",
                "student-1", "student-1@students.local", List.of(), List.of("template/Deleted.java")));

        assertThat(requestBodyTo(TREES_URL))
                .contains("\"path\":\"template/Deleted.java\"").contains("\"sha\":null");
        wireMock.verify(0, postRequestedFor(urlEqualTo(BLOBS_URL)));
    }

    @Test
    void failsWhenTheHeadReferenceCarriesNoSha() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson("{\"ref\":\"refs/heads/main\"}")));

        assertThatThrownBy(() -> adapter.commitCode(courseConfig(), REPOSITORY_REFERENCE, commitCommand()))
                .isInstanceOf(ProviderClientException.class);
    }

    @Test
    void readsABlobWithAnEmptyBodyAndOneWithoutBase64Encoding() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + BRANCH + "?recursive=1"))
                .willReturn(okJson("{\"tree\":["
                        + "{\"path\":\"a.txt\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-null\"},"
                        + "{\"path\":\"b.txt\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-raw\"},"
                        + "{\"path\":\"c.txt\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-noenc\"}]}")));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-null")).willReturn(okJson("{}")));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-raw"))
                .willReturn(okJson("{\"content\":\"plain text\",\"encoding\":\"utf-8\"}")));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-noenc"))
                .willReturn(okJson("{\"content\":\"no encoding\"}")));

        List<WorkspaceFile> files = adapter.getRepositoryFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH);

        assertThat(files).containsExactlyInAnyOrder(
                new WorkspaceFile("a.txt", ""),
                new WorkspaceFile("b.txt", "plain text"),
                new WorkspaceFile("c.txt", "no encoding"));
    }


    @Test
    void supportsReadingFrozenSubmissions() {
        assertThat(adapter.supportsSubmissionRead()).isTrue();
    }

    @Test
    void rejectsASubmissionShaThatIsNotACompleteCommit() {
        assertThatThrownBy(() -> adapter.getSubmissionFiles(courseConfig(), REPOSITORY_REFERENCE, "not-a-sha"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void servesTheSandboxTestsWrapperAndSkipsNullTreeEntries() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + BRANCH + "?recursive=1"))
                .willReturn(okJson("{\"tree\":[null,"
                        + "{\"path\":\"template/Main.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-main\"},"
                        + "{\"path\":\"tests/grading.yml\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"blob-grading\"}]}")));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-main"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "class Main {}".getBytes(StandardCharsets.UTF_8))))));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-grading"))
                .willReturn(okJson(blobContentJson(Base64.getEncoder().encodeToString(
                        "suite: sumas".getBytes(StandardCharsets.UTF_8))))));

        List<WorkspaceFile> files = adapter.getFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH, true);

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactlyInAnyOrder("template/Main.java", "tests/grading.yml");
    }

    @Test
    void servesEveryFileWhenTheEditorRootIsNotConfigured() {
        stubAuth();
        properties.setEditorRoot(null);
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/git/trees/" + BRANCH + "?recursive=1"))
                .willReturn(okJson("{\"tree\":[{\"path\":\"lib/Foo.java\",\"mode\":\"100644\","
                        + "\"type\":\"blob\",\"sha\":\"blob-foo\"}]}")));
        wireMock.stubFor(get(urlEqualTo(BLOBS_URL + "/blob-foo")).willReturn(okJson(blobContentJson(
                Base64.getEncoder().encodeToString("class Foo {}".getBytes(StandardCharsets.UTF_8))))));

        assertThat(adapter.getFiles(courseConfig(), REPOSITORY_REFERENCE, BRANCH, false))
                .extracting(WorkspaceFile::path).containsExactly("lib/Foo.java");
    }

    @Test
    void fallsBackToTheConfiguredOrganizationWhenTheCourseDoesNotPinOne() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL))
                .willReturn(okJson(repositoryJson(REPOSITORY_REFERENCE, "https://github.com/" + REPOSITORY_REFERENCE))));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(
                new GitCourseConfig(GitProviderType.GITHUB, null, wireMock.baseUrl()), workspaceCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
    }

    @Test
    void failsWhenNeitherTheCourseNorTheConfigurationNamesAnOrganization() {
        properties.getGithub().setOrganization(null);

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(
                new GitCourseConfig(GitProviderType.GITHUB, null, wireMock.baseUrl()), workspaceCommand()))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void fallsBackToOwnerAndNameAndMainWhenTheRepositoryPayloadOmitsThem() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL)).willReturn(okJson(
                "{\"html_url\":\"https://github.com/" + REPOSITORY_REFERENCE + "\"}")));
        wireMock.stubFor(get(urlEqualTo(DEFAULT_HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));

        WorkspaceRepository repository = adapter.getOrCreateStudentRepository(courseConfig(), workspaceCommand());

        assertThat(repository.id()).isEqualTo(REPOSITORY_REFERENCE);
        assertThat(repository.defaultBranch()).isEqualTo("main");
        assertThat(repository.headCommitSha()).isEqualTo("head-1");
    }

    @Test
    void summarizesHistoryCommitsWithMissingAuthorOrAnInvalidDate() {
        stubAuth();
        wireMock.stubFor(get(urlPathEqualTo(HISTORY_URL)).willReturn(okJson("["
                + "{\"sha\":\"commit-1\"},"
                + "{\"sha\":\"commit-2\",\"commit\":{}},"
                + "{\"sha\":\"commit-3\",\"commit\":{\"message\":\"msg\","
                + "\"author\":{\"name\":\"author-3\",\"date\":\"not-a-date\"}}}"
                + "]")));

        List<CommitSummary> history = adapter.getCommitHistory(courseConfig(), REPOSITORY_REFERENCE, BRANCH, 5);

        assertThat(history).hasSize(3);
        assertThat(history.get(0).message()).isNull();
        assertThat(history.get(0).authorName()).isNull();
        assertThat(history.get(0).committedAt()).isNull();
        assertThat(history.get(1).message()).isNull();
        assertThat(history.get(1).authorName()).isNull();
        assertThat(history.get(2).message()).isEqualTo("msg");
        assertThat(history.get(2).authorName()).isEqualTo("author-3");
        assertThat(history.get(2).committedAt()).isNull();
    }

    @Test
    void commitsWithoutEntriesWhenFilesAndDeletedPathsAreNull() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/head-1")).willReturn(okJson(commitJson("head-1", "tree-1"))));
        wireMock.stubFor(post(urlEqualTo(TREES_URL)).willReturn(okJson(treeJson("tree-2"))));
        wireMock.stubFor(post(urlEqualTo(COMMITS_URL)).willReturn(okJson(commitJson("commit-2", "tree-2"))));
        wireMock.stubFor(patch(urlEqualTo(UPDATE_REF_URL)).willReturn(okJson(referenceJson("commit-2"))));

        CommitResult result = adapter.commitCode(courseConfig(), REPOSITORY_REFERENCE,
                new CommitCommand(BRANCH, "Empty commit", "student-1", "student-1@students.local", null, null));

        assertThat(result.commitSha()).isEqualTo("commit-2");
        wireMock.verify(0, postRequestedFor(urlEqualTo(BLOBS_URL)));
        assertThat(requestBodyTo(TREES_URL)).contains("\"tree\":[]");
    }

    private void stubSuccessfulCommit() {
        stubAuth();
        wireMock.stubFor(get(urlEqualTo(HEAD_REF_URL)).willReturn(okJson(referenceJson("head-1"))));
        wireMock.stubFor(get(urlEqualTo(COMMITS_URL + "/head-1")).willReturn(okJson(commitJson("head-1", "tree-1"))));
        wireMock.stubFor(post(urlEqualTo(BLOBS_URL)).willReturn(okJson(blobJson("blob-1"))));
        wireMock.stubFor(post(urlEqualTo(TREES_URL)).willReturn(okJson(treeJson("tree-2"))));
        wireMock.stubFor(post(urlEqualTo(COMMITS_URL)).willReturn(okJson(commitJson("commit-2", "tree-2"))));
        wireMock.stubFor(patch(urlEqualTo(UPDATE_REF_URL)).willReturn(okJson(referenceJson("commit-2"))));
    }

    private String requestBodyTo(String url) {
        return wireMock.getAllServeEvents().stream()
                .filter(event -> url.equals(event.getRequest().getUrl()))
                .filter(event -> "POST".equals(event.getRequest().getMethod().getName()))
                .reduce((first, second) -> second)
                .map(event -> event.getRequest().getBodyAsString())
                .orElseThrow();
    }
    @Test
    void comparisonIncludesFrontendWithBackendAtRepositoryRootAndKeepsProtectedFilesHidden() {
        properties.setEditorRoot("");
        stubAuth();
        String base = "b".repeat(40);
        String head = "a".repeat(40);
        wireMock.stubFor(get(urlEqualTo(REPOSITORY_URL + "/compare/" + base + "..." + head)).willReturn(okJson("""
                {"files":[
                  {"filename":"src/main/java/Main.java","status":"modified","additions":1,"deletions":0,"patch":"+java"},
                  {"filename":"frontend/src/app.ts","status":"modified","additions":1,"deletions":0,"patch":"+ts"},
                  {"filename":"frontend/package.json","status":"added","additions":1,"deletions":0,"patch":"+{}"},
                  {"filename":"frontend/old.js","status":"removed","additions":0,"deletions":1,"patch":"-old"},
                  {"filename":"frontend/.env","status":"added","additions":1,"deletions":0,"patch":"TOKEN=hidden"},
                  {"filename":"frontend/tests/app.ts","status":"modified","additions":1,"deletions":0,"patch":"hidden"},
                  {"filename":"frontend/new.ts","previous_filename":"frontend/.env","status":"renamed","additions":1,"deletions":0,
                   "patch":"hidden"}
                ]}
                """)));
        SubmissionDiff diff = adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, base, head);
        assertThat(diff.files()).extracting(SubmissionFileChange::path).containsExactly(
                "src/main/java/Main.java", "frontend/src/app.ts", "frontend/package.json",
                "frontend/old.js", "frontend/new.ts");
        assertThat(diff.files().get(4).previousPath()).isNull();
        assertThat(diff.files().get(4).patch()).isNull();
        assertThat(diff.files().get(4).status()).isEqualTo(SubmissionFileChangeStatus.ADDED);
        properties.setEditorRoot("template");
        assertThat(adapter.compareSubmission(courseConfig(), REPOSITORY_REFERENCE, base, head).files()).isEmpty();
    }
}
