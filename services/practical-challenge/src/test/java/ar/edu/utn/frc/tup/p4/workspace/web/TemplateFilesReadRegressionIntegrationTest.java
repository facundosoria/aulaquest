package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.support.InMemoryGitProviderAdapter;
import ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests;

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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consumer regression of the template read API: a historical commit or an
 * explicit branch must serve its own immutable content, and a repository that
 * still carries only the legacy {@code test} branch must keep exposing its
 * private tests. It runs the real provisioning, the real authoring save and
 * the real read endpoint against a provider that retains every commit.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.challenges.provisioning.sweeper-interval=PT1H"
})
@AutoConfigureMockMvc
@Import(TemplateFilesReadRegressionIntegrationTest.HistoricalGitProviderConfiguration.class)
class TemplateFilesReadRegressionIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final Set<String> PROFESSOR_PERMISSIONS = Set.of(
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.challenge-authoring.read");

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private HistoricalGitProvider provider;

    @Autowired
    private WorkspaceSnapshotService snapshotService;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsTemplateFilePermissions() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            return new PermissionSnapshot(principalId, ORGANIZATION_ID, 1, PROFESSOR_PERMISSIONS);
        });
    }

    @Test
    void explicitBranchAndHistoricalCommitReadTheirOwnContent() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createReadyChallenge(professor);
        String repository = repositoryOf(challengeId);

        String firstRevision = save(challengeId, professor, "First");
        save(challengeId, professor, "Current");
        provider.seedBranch(repository, "feature/example", List.of(
                new WorkspaceFile("README.md", "# Feature"),
                new WorkspaceFile("pom.xml", "<project>feature</project>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Feature {}")));

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class Current {}")))
                .andExpect(content().string(containsString("hidden-marker-Current")))
                .andExpect(content().string(not(containsString("class First {}"))));

        mockMvc.perform(get(templateFiles(challengeId)).param("ref", firstRevision)
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class First {}")))
                .andExpect(content().string(not(containsString("class Current {}"))))
                .andExpect(content().string(not(containsString("hidden-marker-Current"))))
                .andExpect(content().string(not(containsString("hidden-marker-First"))));

        mockMvc.perform(get(templateFiles(challengeId)).param("ref", "feature/example")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class Feature {}")))
                .andExpect(content().string(not(containsString("class Current {}"))))
                .andExpect(content().string(not(containsString("hidden-marker-Current"))))
                .andExpect(content().string(not(containsString("hidden-marker-First"))));
    }

    @Test
    void theWorkspaceSnapshotReadsThePinnedHistoricalRevision() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createReadyChallenge(professor);

        String firstRevision = save(challengeId, professor, "First");
        save(challengeId, professor, "Current");

        PracticalChallengeEntity challenge = challengeRepository.findById(challengeId).orElseThrow();
        challenge.recordVersionCommitSha(firstRevision);
        challengeRepository.save(challenge);

        MockHttpServletRequest request = new MockHttpServletRequest();
        user(professor, "PROFESSOR").forEach((name, values) -> values.forEach(value -> request.addHeader(name, value)));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        WorkspaceSnapshotService.WorkspaceSnapshot snapshot;
        try {
            snapshot = snapshotService.snapshotFor(challenge, professor);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        assertThat(snapshot.baseRevision()).isEqualTo(firstRevision);
        assertThat(snapshot.files()).extracting(SnapshotFile::content)
                .contains("class First {}")
                .doesNotContain("class Current {}")
                .noneMatch(content -> content.contains("hidden-marker"));
    }

    @Test
    void aLegacyTestBranchStillSuppliesThePrivateTests() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createReadyChallenge(professor);
        String repository = repositoryOf(challengeId);

        save(challengeId, professor, "Legacy");
        provider.renameRef(repository, "refs/heads/tests", "refs/heads/test");

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class Legacy {}")))
                .andExpect(content().string(containsString("hidden-marker-Legacy")));
    }

    private String createReadyChallenge(String professor) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticalChallengeRequest(challengeId,
                                "Add two numbers", "Read two numbers and print their sum.", Difficulty.BASIC,
                                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA,
                                COURSE_ID))))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private String save(String challengeId, String professor, String version) throws Exception {
        HttpHeaders headers = user(professor, "PROFESSOR");
        MvcResult saved = mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TemplateSyncRequests.body(mockMvc, CHALLENGES, challengeId, headers,
                                completeContent(version))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(saved.getResponse().getContentAsString());
        return body.get("commit_sha").asText();
    }

    private String completeContent(String version) {
        return "["
                + file("README.md", "# " + version) + ","
                + file("pom.xml", "<project>" + version + "</project>") + ","
                + file("src/main/java/ar/edu/utn/Main.java", "class " + version + " {}") + ","
                + file("tests/grading.yml", "profile: java21-junit\\nsuites: []\\n# " + version) + ","
                + file("tests/src/test/java/ar/edu/utn/hidden/" + version + "Test.java",
                        "class " + version + "Test { /* hidden-marker-" + version + " */ }")
                + "]";
    }

    private static String file(String path, String content) {
        return "{\"path\":\"" + path + "\",\"content\":\"" + content + "\"}";
    }

    private String repositoryOf(String challengeId) {
        PracticalChallengeEntity challenge = challengeRepository.findById(challengeId).orElseThrow();
        return challenge.getRepositoryUrl();
    }

    private String templateFiles(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/template/files";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    /**
     * In-memory provider that keeps every immutable commit, so an explicit
     * branch or a historical sha can be read after the branch moved.
     */
    static final class HistoricalGitProvider extends InMemoryGitProviderAdapter {

        private final Map<String, Map<String, List<WorkspaceFile>>> commits = new ConcurrentHashMap<>();

        private final Map<String, Map<String, String>> refs = new ConcurrentHashMap<>();

        private final Map<String, Prepared> prepared = new ConcurrentHashMap<>();

        private final AtomicInteger sequence = new AtomicInteger();

        HistoricalGitProvider(String headCommitSha, String editorRoot) {
            super(headCommitSha, editorRoot);
        }

        @Override
        public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
                CreateTemplateCommand command) {
            WorkspaceRepository repository = super.createTemplateRepository(globalConfig, command);
            commit(repository.httpUrl(), repository.headCommitSha(),
                    List.of(new WorkspaceFile("template/Main.java", "class Main {}")));
            refs.computeIfAbsent(repository.httpUrl(), key -> new ConcurrentHashMap<>())
                    .put("refs/heads/main", repository.headCommitSha());
            return repository;
        }

        String seedBranch(String repository, String branch, List<WorkspaceFile> files) {
            String sha = nextSha();
            commits.computeIfAbsent(repository, key -> new ConcurrentHashMap<>()).put(sha, List.copyOf(files));
            refs.computeIfAbsent(repository, key -> new ConcurrentHashMap<>())
                    .put("refs/heads/" + branch, sha);
            return sha;
        }

        void renameRef(String repository, String from, String to) {
            Map<String, String> repositoryRefs = refs.get(repository);
            if (repositoryRefs != null) {
                String sha = repositoryRefs.remove(from);
                if (sha != null) {
                    repositoryRefs.put(to, sha);
                }
            }
        }

        @Override
        public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repository, String ref,
                boolean includeTestArtifacts) {
            return filesAt(repository, ref).stream()
                    .filter(file -> includeTestArtifacts || !isHidden(file.path()))
                    .toList();
        }

        @Override
        public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repository, String ref) {
            return filesAt(repository, ref);
        }

        @Override
        public ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repository, String ref) {
            String commit = resolve(repository, ref);
            return new ResolvedGitRef(commit, "tree-" + commit);
        }

        @Override
        public List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repository) {
            return refs.getOrDefault(repository, Map.of()).entrySet().stream()
                    .map(entry -> new GitBranchRef(entry.getKey(), entry.getValue()))
                    .toList();
        }

        @Override
        public PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repository, String baseRef,
                CommitCommand command) {
            String baseSha = resolve(repository, baseRef);
            Map<String, WorkspaceFile> resulting = new LinkedHashMap<>();
            filesAt(repository, baseSha).forEach(file -> resulting.put(file.path(), file));
            if (command.files() != null) {
                command.files().forEach(file -> resulting.put(file.path(), file));
            }
            if (command.deletedPaths() != null) {
                command.deletedPaths().forEach(resulting::remove);
            }
            String sha = nextSha();
            commit(repository, sha, List.copyOf(resulting.values()));
            prepared.put(sha, new Prepared(repository, command.branch()));
            return new PreparedCommit(sha, baseSha);
        }

        @Override
        public CommitResult updateRefCas(GitCourseConfig courseConfig, String repository, String branch,
                String expectedOldSha, String newSha) {
            String refName = "refs/heads/" + branch;
            String current = refs.computeIfAbsent(repository, key -> new ConcurrentHashMap<>()).get(refName);
            boolean absent = expectedOldSha == null || expectedOldSha.isBlank()
                    || expectedOldSha.chars().allMatch(character -> character == '0');
            if (absent ? current != null : !expectedOldSha.equals(current)) {
                throw new RepositoryConflictException("The branch " + branch + " moved from the expected base");
            }
            Prepared target = prepared.remove(newSha);
            if (target == null || !target.repository().equals(repository)) {
                throw new RepositoryConflictException("The prepared commit " + newSha + " is unknown");
            }
            refs.get(repository).put(refName, newSha);
            return new CommitResult(newSha, branch, Instant.now());
        }

        @Override
        public CommitResult commitCode(GitCourseConfig courseConfig, String repository, CommitCommand command) {
            return append(repository, command);
        }

        @Override
        public CommitResult commitBranch(GitCourseConfig courseConfig, String repository, CommitCommand command) {
            return append(repository, command);
        }

        private CommitResult append(String repository, CommitCommand command) {
            Map<String, WorkspaceFile> resulting = new LinkedHashMap<>();
            String current = resolve(repository, command.branch());
            if (current != null) {
                filesAt(repository, current).forEach(file -> resulting.put(file.path(), file));
            }
            if (command.files() != null) {
                command.files().forEach(file -> resulting.put(file.path(), file));
            }
            String sha = nextSha();
            commit(repository, sha, List.copyOf(resulting.values()));
            refs.computeIfAbsent(repository, key -> new ConcurrentHashMap<>())
                    .put("refs/heads/" + command.branch(), sha);
            return new CommitResult(sha, command.branch(), Instant.now());
        }

        private List<WorkspaceFile> filesAt(String repository, String ref) {
            String commit = resolve(repository, ref);
            if (commit == null) {
                return List.of(new WorkspaceFile("template/Main.java", "class Main {}"));
            }
            return commits.getOrDefault(repository, Map.of()).getOrDefault(commit, List.of());
        }

        private String resolve(String repository, String ref) {
            if (ref == null || ref.isBlank()) {
                return refs.getOrDefault(repository, Map.of()).get("refs/heads/main");
            }
            String branch = refs.getOrDefault(repository, Map.of()).get("refs/heads/" + ref);
            if (branch != null) {
                return branch;
            }
            return commits.getOrDefault(repository, Map.of()).containsKey(ref) ? ref : null;
        }

        private void commit(String repository, String sha, List<WorkspaceFile> files) {
            commits.computeIfAbsent(repository, key -> new ConcurrentHashMap<>()).put(sha, List.copyOf(files));
        }

        private String nextSha() {
            return String.format("c%039x", sequence.incrementAndGet());
        }

        private static boolean isHidden(String path) {
            String normalized = path == null ? "" : path.replace('\\', '/');
            return normalized.startsWith("tests/") || "grading.yml".equals(normalized)
                    || normalized.startsWith("src/test/java/ar/edu/utn/hidden/");
        }

        private record Prepared(String repository, String branch) {
        }
    }

    /**
     * Registers the history-aware provider for this test context only.
     */
    @TestConfiguration
    static class HistoricalGitProviderConfiguration {

        @Bean
        HistoricalGitProvider historicalGitProvider(WorkspaceGitProperties gitProperties) {
            return new HistoricalGitProvider(gitProperties.getGithub().getBaseTemplateCommitSha(),
                    gitProperties.getEditorRoot());
        }

        @Bean
        @org.springframework.context.annotation.Primary
        OrganizationGitRepositoryConfigPort historicalGlobalGitConfiguration() {
            return organizationId -> new OrganizationGitRepositoryConfig(GitProviderType.LOCAL, "org",
                    java.net.URI.create("local://global"), 42L);
        }
    }
}
