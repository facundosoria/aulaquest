package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoint regression for the read compatibility of the professor template
 * files. It runs the real security chain, the real provisioning and the real
 * {@code WorkspaceService}, with a scriptable provider fixture that serves
 * distinct main, feature, historical and private-test trees.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.challenges.provisioning.sweeper-interval=PT1H"
})
@AutoConfigureMockMvc
@Import(TemplateReadCompatibilityIntegrationTest.FixtureConfiguration.class)
class TemplateReadCompatibilityIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final Set<String> PROFESSOR_PERMISSIONS = Set.of(
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.challenge-authoring.read");

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    private static final String MAIN_PATH = "src/main/java/Main.java";

    private static final String FEATURE_PATH = "src/main/java/Feature.java";

    private static final String CANONICAL_PRIVATE_PATH = "tests/private/CanonicalTest.java";

    private static final String LEGACY_PRIVATE_PATH = "tests/private/LegacyTest.java";

    private static final String GRADING_PATH = "tests/grading.yml";

    private static final String MAIN_MARKER = "main-content-marker";

    private static final String FEATURE_MARKER = "feature-content-marker";

    private static final String HISTORICAL_MARKER = "historical-content-marker";

    private static final String MOVED_MARKER = "moved-content-marker";

    private static final String CANONICAL_PRIVATE_MARKER = "canonical-private-marker";

    private static final String CANONICAL_GRADING_MARKER = "canonical-grading-marker";

    private static final String LEGACY_PRIVATE_MARKER = "legacy-private-marker";

    private static final String LEGACY_GRADING_MARKER = "legacy-grading-marker";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FixtureGitProvider provider;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsTemplateReadPermissions() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            return new PermissionSnapshot(principalId, ORGANIZATION_ID, 1, PROFESSOR_PERMISSIONS);
        });
    }

    @Test
    void aFeatureBranchReadsItsOwnFilesWithoutTheCurrentPrivateTests() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        String testsSha = provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        provider.seedBranch(repository, "feature/example", workspaceFiles(
                file(MAIN_PATH, FEATURE_MARKER), file(FEATURE_PATH, FEATURE_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, "feature/example");
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(FEATURE_MARKER);
        assertThat(contentOf(files, FEATURE_PATH)).isEqualTo(FEATURE_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isNull();
        assertThat(contentOf(files, GRADING_PATH)).isNull();
        assertThat(contentOf(files, LEGACY_PRIVATE_PATH)).isNull();
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isEqualTo(testsSha);
    }

    @Test
    void aHistoricalCommitReadsItsOwnFilesWithoutTheCurrentPrivateTests() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        String testsSha = provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        String historicalSha = provider.seedCommit(repository,
                workspaceFiles(file(MAIN_PATH, HISTORICAL_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, historicalSha);
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(HISTORICAL_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isNull();
        assertThat(contentOf(files, GRADING_PATH)).isNull();
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isEqualTo(testsSha);
    }

    @Test
    void anExistingFeatureBranchMoveDoesNotChangeTheCapturedRead() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        String testsSha = provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        provider.seedBranch(repository, "feature/example",
                workspaceFiles(file(FEATURE_PATH, FEATURE_MARKER)));
        String movedSha = provider.seedCommit(repository, workspaceFiles(file(FEATURE_PATH, MOVED_MARKER)));
        provider.moveBranchAfterNextList(repository, "feature/example", movedSha,
                workspaceFiles(file(FEATURE_PATH, MOVED_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, "feature/example");
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, FEATURE_PATH)).isEqualTo(FEATURE_MARKER);
        assertThat(contentOf(files, FEATURE_PATH)).isNotEqualTo(MOVED_MARKER);
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isEqualTo(testsSha);
    }

    @Test
    void anExistingMainMoveDoesNotChangeTheCapturedRead() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        String movedSha = provider.seedCommit(repository, workspaceFiles(file(MAIN_PATH, MOVED_MARKER)));
        provider.moveBranchAfterNextList(repository, "main", movedSha,
                workspaceFiles(file(MAIN_PATH, MOVED_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, null);
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isEqualTo(CANONICAL_PRIVATE_MARKER);
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
    }

    @Test
    void anExplicitMainReadStillMergesTheCapturedPrivateTests() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));

        JsonNode files = readFiles(challenge, professor, "main");

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isEqualTo(CANONICAL_PRIVATE_MARKER);
        assertThat(contentOf(files, GRADING_PATH)).isEqualTo(CANONICAL_GRADING_MARKER);
    }

    @Test
    void theDefaultReadMergesThePrivateTestsAndGradingOfTheCanonicalBranch() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        String testsSha = provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, null);

        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isEqualTo(CANONICAL_PRIVATE_MARKER);
        assertThat(contentOf(files, GRADING_PATH)).isEqualTo(CANONICAL_GRADING_MARKER);
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isEqualTo(testsSha);
    }

    @Test
    void theDefaultReadFallsBackToTheLegacyTestBranchAndItsGrading() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, null);
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, LEGACY_PRIVATE_PATH)).isEqualTo(LEGACY_PRIVATE_MARKER);
        assertThat(contentOf(files, GRADING_PATH)).isEqualTo(LEGACY_GRADING_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isNull();
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isNull();
    }

    @Test
    void theCanonicalTestsBranchWinsOverTheLegacyOne() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));

        JsonNode files = readFiles(challenge, professor, null);

        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isEqualTo(CANONICAL_PRIVATE_MARKER);
        assertThat(contentOf(files, GRADING_PATH)).isEqualTo(CANONICAL_GRADING_MARKER);
        assertThat(contentOf(files, LEGACY_PRIVATE_PATH)).isNull();
    }

    @Test
    void anEmptyCanonicalTestsBranchDoesNotFallBackToTheLegacyOne() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "tests", List.of());
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));

        JsonNode files = readFiles(challenge, professor, null);

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isNull();
        assertThat(contentOf(files, LEGACY_PRIVATE_PATH)).isNull();
        assertThat(contentOf(files, GRADING_PATH)).isNull();
    }

    @Test
    void aRepositoryWithoutPrivateTestsReadsOnlyThePublicFiles() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");

        JsonNode files = readFiles(challenge, professor, null);

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(files.size()).isEqualTo(1);
    }

    @Test
    void aConcurrentCanonicalBranchCreationDoesNotChangeTheCapturedRead() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        String mainSha = provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));
        String canonicalSha = provider.seedCommit(repository, workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        provider.addBranchAfterNextList(repository, "tests", canonicalSha,
                workspaceFiles(file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                        file(GRADING_PATH, CANONICAL_GRADING_MARKER)));

        MvcResult result = readFilesResult(challenge, professor, null);
        JsonNode files = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(contentOf(files, MAIN_PATH)).isEqualTo(MAIN_MARKER);
        assertThat(contentOf(files, LEGACY_PRIVATE_PATH)).isEqualTo(LEGACY_PRIVATE_MARKER);
        assertThat(contentOf(files, GRADING_PATH)).isEqualTo(LEGACY_GRADING_MARKER);
        assertThat(contentOf(files, CANONICAL_PRIVATE_PATH)).isNull();
        assertThat(result.getResponse().getHeader("X-Template-Main-Sha")).isEqualTo(mainSha);
        assertThat(result.getResponse().getHeader("X-Template-Tests-Sha")).isNull();
    }

    @Test
    void theSelectedCanonicalPrivateTestsReadFailureDoesNotFallBackToTheLegacyBranch() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "tests", workspaceFiles(
                file(CANONICAL_PRIVATE_PATH, CANONICAL_PRIVATE_MARKER),
                file(GRADING_PATH, CANONICAL_GRADING_MARKER)));
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));
        provider.failReads(repository, "tests");

        mockMvc.perform(get(templateFiles(challenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"));
    }

    @Test
    void theSelectedLegacyPrivateTestsReadFailureDoesNotFallBackToMain() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.removeBranch(repository, "tests");
        provider.removeBranch(repository, "test");
        provider.seedBranch(repository, "test", workspaceFiles(
                file(LEGACY_PRIVATE_PATH, LEGACY_PRIVATE_MARKER),
                file(GRADING_PATH, LEGACY_GRADING_MARKER)));
        provider.failReads(repository, "test");

        mockMvc.perform(get(templateFiles(challenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"));
    }

    @Test
    void anInvalidRefIsRejectedInsteadOfFallingBackToMain() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));

        mockMvc.perform(get(templateFiles(challenge)).param("ref", "feature branch")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-workspace-path"));
    }

    @Test
    void anUnknownRefIsReportedAsAProviderRejection() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));

        mockMvc.perform(get(templateFiles(challenge)).param("ref", "missing-branch")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"));
    }

    @Test
    void aProviderFailureOnTheRequestedRefIsNotHiddenByAFallbackToMain() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        String repository = repositoryUrl(challenge);
        provider.seedBranch(repository, "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));
        provider.seedBranch(repository, "feature/example", workspaceFiles(file(MAIN_PATH, FEATURE_MARKER)));
        provider.failReads(repository, "feature/example");

        mockMvc.perform(get(templateFiles(challenge)).param("ref", "feature/example")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"));
    }

    @Test
    void anotherProfessorCannotReadTheTemplateAndAnAnonymousCallerIsUnauthenticated() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        provider.seedBranch(repositoryUrl(challenge), "main", workspaceFiles(file(MAIN_PATH, MAIN_MARKER)));

        mockMvc.perform(get(templateFiles(challenge)).headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(templateFiles(challenge)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aChallengeThatIsNotReadyRefusesExplicitRefsAndServesTheSnapshotForMain() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        jdbcTemplate.update("update practical_challenges set provisioning_status = 'PROVISIONING', "
                        + "provisioning_claimed_until = ? where practical_challenge_id = ?",
                Timestamp.from(Instant.now().plusSeconds(3600)), challenge);

        mockMvc.perform(get(templateFiles(challenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Template-Source", "SNAPSHOT"));
        mockMvc.perform(get(templateFiles(challenge)).param("ref", "feature/example")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"));
    }

    @Test
    void aFailedChallengeRefusesBothDefaultAndExplicitReadsWithoutRetryAfter() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createReadyChallenge(professor);
        jdbcTemplate.update("update practical_challenges set provisioning_status = 'FAILED', "
                + "provisioning_claimed_until = null where practical_challenge_id = ?", challenge);

        mockMvc.perform(get(templateFiles(challenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("FAILED"));
        mockMvc.perform(get(templateFiles(challenge)).param("ref", "feature/example")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("FAILED"));
    }

    private String createReadyChallenge(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private String repositoryUrl(String challengeId) {
        return challenges.findById(challengeId)
                .orElseThrow(() -> new IllegalStateException("The challenge " + challengeId + " disappeared"))
                .getRepositoryUrl();
    }

    private String templateFiles(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/template/files";
    }

    private JsonNode readFiles(String challengeId, String professor, String ref) throws Exception {
        return objectMapper.readTree(readFilesResult(challengeId, professor, ref)
                .getResponse().getContentAsString());
    }

    private MvcResult readFilesResult(String challengeId, String professor, String ref) throws Exception {
        MockHttpServletRequestBuilder request = get(templateFiles(challengeId))
                .headers(user(professor, "PROFESSOR"));
        if (ref != null) {
            request.param("ref", ref);
        }
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn();
    }

    private static String contentOf(JsonNode files, String path) {
        for (JsonNode file : files) {
            if (path.equals(file.get("path").asText())) {
                return file.get("content").asText();
            }
        }
        return null;
    }

    private static WorkspaceFile file(String path, String content) {
        return new WorkspaceFile(path, content);
    }

    private static List<WorkspaceFile> workspaceFiles(WorkspaceFile... files) {
        return List.of(files);
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    /**
     * Wires the scriptable provider fixture and the student identity the full
     * context expects, without importing the shared in-memory adapter.
     */
    @TestConfiguration
    static class FixtureConfiguration {

        @Bean
        @Primary
        StudentIdentityProvider templateReadStudentIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", "test-login", "test@example.edu", null);
        }

        @Bean
        FixtureGitProvider templateReadGitProvider() {
            return new FixtureGitProvider();
        }

        @Bean
        @Primary
        ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort
                templateReadGlobalGitConfiguration() {
            return organizationId -> new OrganizationGitRepositoryConfig(GitProviderType.LOCAL, "org",
                    java.net.URI.create("local://global"), 42L);
        }
    }

    /**
     * Provider fixture with per-branch and per-commit trees, a legacy branch,
     * one-shot branches created after a ref listing and scripted read failures.
     */
    static final class FixtureGitProvider implements GitProviderPort {

        private static final String URL_SCHEME = "local://";

        private static final String MAIN_REF = "refs/heads/main";

        private static final String TESTS_BRANCH = "tests";

        private static final String TREE_SHA = "tree-of-the-template";

        private final Map<String, Repository> repositories = new ConcurrentHashMap<>();

        private final AtomicLong sequence = new AtomicLong();

        @Override
        public GitProviderType getProviderType() {
            return GitProviderType.LOCAL;
        }

        String seedBranch(String repositoryId, String branch, List<WorkspaceFile> files) {
            String sha = nextSha();
            seed(repositoryId, branch, sha, files);
            return sha;
        }

        String seedCommit(String repositoryId, List<WorkspaceFile> files) {
            String sha = nextSha();
            Repository repository = repository(repositoryId);
            repository.files.put(sha, List.copyOf(files));
            return sha;
        }

        void removeBranch(String repositoryId, String branch) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                return;
            }
            repository.branches.remove("refs/heads/" + branch);
            repository.files.remove(branch);
            repository.files.remove("refs/heads/" + branch);
        }

        void addBranchAfterNextList(String repositoryId, String branch, String sha, List<WorkspaceFile> files) {
            Repository repository = repository(repositoryId);
            repository.afterList.add(() -> seed(repositoryId, branch, sha, files));
        }

        void moveBranchAfterNextList(String repositoryId, String branch, String sha, List<WorkspaceFile> files) {
            Repository repository = repository(repositoryId);
            repository.afterList.add(() -> {
                List<WorkspaceFile> immutable = List.copyOf(files);
                synchronized (repository) {
                    repository.branches.put("refs/heads/" + branch, sha);
                    repository.files.put(sha, immutable);
                    repository.files.put(branch, immutable);
                    repository.files.put("refs/heads/" + branch, immutable);
                }
            });
        }

        void failReads(String repositoryId, String branch) {
            Repository repository = repositories.get(repositoryId);
            String sha = repository == null ? null : repository.branches.get("refs/heads/" + branch);
            repository.failingRefs.add(branch);
            repository.failingRefs.add("refs/heads/" + branch);
            if (sha != null) {
                repository.failingRefs.add(sha);
            }
        }

        @Override
        public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
                CreateTemplateCommand command) {
            return createTemplateRepository(globalConfig.asCourseConfig(), command);
        }

        @Override
        public WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig,
                CreateTemplateCommand command) {
            String url = URL_SCHEME + command.repositoryName();
            String sha = nextSha();
            Repository repository = new Repository();
            repositories.put(url, repository);
            seed(url, "main", sha, workspaceFiles(file("src/main/java/Main.java", "class Main {}")));
            return new WorkspaceRepository("repo-" + sequence.get(), url, "main", sha);
        }

        @Override
        public void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch,
                String sourceBranch) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null || repository.branches.containsKey("refs/heads/" + branch)) {
                return;
            }
            String sourceSha = repository.branches.get("refs/heads/" + sourceBranch);
            if (sourceSha != null) {
                seed(repositoryId, branch, sourceSha, repository.files.getOrDefault(sourceSha, List.of()));
            }
        }

        @Override
        public List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repositoryId) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                return List.of();
            }
            List<GitBranchRef> refs;
            synchronized (repository) {
                refs = repository.branches.entrySet().stream()
                        .map(entry -> new GitBranchRef(entry.getKey(), entry.getValue()))
                        .sorted(Comparator.comparing(GitBranchRef::refName))
                        .toList();
            }
            Runnable after = repository.afterList.poll();
            if (after != null) {
                after.run();
            }
            return refs;
        }

        @Override
        public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
                boolean includeTestArtifacts) {
            return read(repositoryId, ref);
        }

        @Override
        public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId,
                String ref) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                throw new ProviderNotFoundException("The repository " + repositoryId + " does not exist");
            }
            return read(repositoryId, ref);
        }

        @Override
        public ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repositoryId, String ref) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                return new ResolvedGitRef(ref, TREE_SHA);
            }
            String sha = repository.branches.getOrDefault("refs/heads/" + ref, ref);
            if (!repository.files.containsKey(sha)) {
                throw new ProviderNotFoundException("The ref " + ref + " does not exist in " + repositoryId);
            }
            return new ResolvedGitRef(sha, TREE_SHA);
        }

        @Override
        public WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig) {
            String organization = courseConfig == null ? null : courseConfig.organizationOrGroup();
            return new WorkspaceGitStatus(true, organization, null, Instant.now(), "The fixture provider is ready");
        }

        @Override
        public List<CommitSummary> getCommitHistory(GitCourseConfig courseConfig, String repositoryId, String ref,
                int limit) {
            return List.of();
        }

        @Override
        public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig,
                CreateWorkspaceCommand command) {
            throw new UnsupportedOperationException("The fixture does not create student repositories");
        }

        @Override
        public CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
            throw new UnsupportedOperationException("The fixture does not commit");
        }

        @Override
        public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig,
                String repositoryName) {
            throw new UnsupportedOperationException("The fixture does not create platform repositories");
        }

        @Override
        public CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId,
                String branch, List<WorkspaceFile> files, String message) {
            throw new UnsupportedOperationException("The fixture does not commit");
        }

        private List<WorkspaceFile> read(String repositoryId, String ref) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                return workspaceFiles(file("src/main/java/Main.java", "class Main {}"));
            }
            List<WorkspaceFile> files;
            synchronized (repository) {
                if (repository.failingRefs.remove(ref)) {
                    throw new ProviderClientException("The provider refused the read of " + ref);
                }
                files = repository.files.get(ref);
                if (files == null) {
                    String sha = repository.branches.get(ref.startsWith("refs/")
                            ? ref : "refs/heads/" + ref);
                    files = sha == null ? null : repository.files.get(sha);
                }
            }
            if (files == null) {
                throw new ProviderNotFoundException("The ref " + ref + " does not exist in " + repositoryId);
            }
            return files;
        }

        private void seed(String repositoryId, String branch, String sha, List<WorkspaceFile> files) {
            Repository repository = repository(repositoryId);
            List<WorkspaceFile> immutable = List.copyOf(files);
            synchronized (repository) {
                repository.branches.put("refs/heads/" + branch, sha);
                repository.files.put(branch, immutable);
                repository.files.put("refs/heads/" + branch, immutable);
                repository.files.put(sha, immutable);
            }
        }

        private Repository repository(String repositoryId) {
            return repositories.computeIfAbsent(repositoryId, key -> new Repository());
        }

        private String nextSha() {
            return String.format("%040x", sequence.incrementAndGet());
        }

        private static final class Repository {

            private final Map<String, String> branches = new ConcurrentHashMap<>();

            private final Map<String, List<WorkspaceFile>> files = new ConcurrentHashMap<>();

            private final ConcurrentLinkedQueue<Runnable> afterList = new ConcurrentLinkedQueue<>();

            private final java.util.Set<String> failingRefs = ConcurrentHashMap.newKeySet();
        }
    }
}
