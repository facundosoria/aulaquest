package ar.edu.utn.frc.tup.p4.workspace.support;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.time.Instant;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory {@link GitProviderPort} used by the integration tests so they
 * never touch a real Git host. It implements the LOCAL provider type and
 * generates deterministic local URLs from the repository names. It keeps the
 * committed files in memory, so a student repository generated from a
 * template starts with the files the professor authored on that template.
 */
public class InMemoryGitProviderAdapter implements GitProviderPort {

    private final Map<String, String> observedHeads = new ConcurrentHashMap<>();

    /** Optional hook a test runs right after creating a student repository. */
    private volatile Runnable afterStudentRepositoryCreated;

    /**
     * Scheme of the generated local repository URLs.
     */
    private static final String URL_SCHEME = "local://";

    /**
     * Default branch reported for a generated template repository.
     */
    private static final String DEFAULT_BRANCH = "main";

    /**
     * Path of the file every generated repository starts with.
     */
    private static final String DEFAULT_FILE_PATH = "template/Main.java";

    /**
     * Content of the file every generated repository starts with.
     */
    private static final String DEFAULT_FILE_CONTENT = "class Main {}";

    /**
     * Directory the editor projection hides from the student, mirroring the
     * real adapter.
     */
    private static final String TESTS_DIRECTORY = "tests";

    /**
     * Canonical branch that carries the private evaluation content. Every other
     * ref names a student tree, so reads must honor it instead of always
     * serving the main branch.
     */
    private static final String TESTS_BRANCH = "tests";

    private static final String GRADING_FILE = "grading.yml";

    /**
     * Number of commits of the deterministic history every repository reports.
     */
    private static final int FIXED_HISTORY_SIZE = 150;

    /**
     * Deterministic commit history, newest first, shared by every repository so
     * the integration tests never depend on a real Git host.
     */
    private static final List<CommitSummary> FIXED_HISTORY = buildFixedHistory();

    /**
     * Sha reported as the head of the default branch of a local repository.
     */
    private final String headCommitSha;

    /**
     * Editor root the projection starts from, mirroring the real adapter.
     */
    private final String editorRoot;

    private final Map<String, WorkspaceRepository> repositories = new ConcurrentHashMap<>();

    private final Map<String, Map<String, String>> filesByRepository = new ConcurrentHashMap<>();

    /** Exact ownership marker of every repository created by the split path. */
    private final Map<String, String> ownershipMarkers = new ConcurrentHashMap<>();

    private final Map<String, Map<String, String>> hiddenFilesByRepository = new ConcurrentHashMap<>();

    /**
     * Attempt branches this adapter was asked to ensure, grouped by student
     * repository name, so an integration test can assert a single branch per
     * attempt. It is scoped by repository name because the adapter bean is
     * shared across every test of the cached Spring context.
     */
    private final Map<String, Set<String>> branchesByRepository = new ConcurrentHashMap<>();

    private final AtomicInteger sequence = new AtomicInteger();

    /** Branch heads by repository and full ref name, for the ledger CAS tests. */
    private final Map<String, Map<String, String>> refHeadsByRepository = new ConcurrentHashMap<>();

    /** Immutable commit candidates prepared but not yet applied to a ref. */
    private final Map<String, PreparedFiles> preparedCommits = new ConcurrentHashMap<>();

    /**
     * Creates the adapter with the head commit sha every local repository
     * reports and the editor root the student projection starts from.
     * @param headCommitSha the sha reported as the head of the default branch
     * @param editorRoot the editor root of the module properties
     */
    public InMemoryGitProviderAdapter(String headCommitSha, String editorRoot) {
        this.headCommitSha = headCommitSha;
        this.editorRoot = editorRoot;
    }

    @Override
    public GitProviderType getProviderType() {
        return GitProviderType.LOCAL;
    }

    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command) {
        WorkspaceRepository student = repositories.computeIfAbsent(command.repositoryName(), name -> {
            WorkspaceRepository created = new WorkspaceRepository("repo-" + sequence.incrementAndGet(),
                    URL_SCHEME + name, "main", headCommitSha);
            String template = command.templateRepository();
            Map<String, String> templateFiles = template == null
                    ? defaultFiles()
                    : filesByRepository.getOrDefault(template, defaultFiles());
            filesByRepository.put(created.httpUrl(), new ConcurrentHashMap<>(withoutTestsBranch(templateFiles)));
            return created;
        });
        branchesByRepository.computeIfAbsent(command.repositoryName(), name -> ConcurrentHashMap.newKeySet())
                .add("main");
        return student;
    }

    /**
     * {@inheritDoc}
     * The fixture copies the immutable source commit and requires the exact
     * ownership marker before reusing an existing destination.
     */
    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        requireTestMarker(command.ownershipMarker(), "practical-attempt:");
        Map<String, String> expected = sourceSnapshot(command.templateRepository(), templateCommitSha);
        WorkspaceRepository existing = repositories.get(command.repositoryName());
        if (existing != null) {
            if (!command.ownershipMarker().equals(ownershipMarkers.get(command.repositoryName()))
                    || !withoutTestsBranch(expected).equals(filesByRepository.get(existing.httpUrl()))) {
                throw new ChallengeTemplateNotReadyException(
                        "The existing local repository does not match the template snapshot");
            }
            return existing;
        }
        WorkspaceRepository created = new WorkspaceRepository("repo-" + sequence.incrementAndGet(),
                URL_SCHEME + command.repositoryName(), command.branch(), templateCommitSha);
        repositories.put(command.repositoryName(), created);
        filesByRepository.put(created.httpUrl(), new ConcurrentHashMap<>(withoutTestsBranch(expected)));
        observedHeads.put(created.httpUrl(), templateCommitSha);
        ownershipMarkers.put(command.repositoryName(), command.ownershipMarker());
        branchesByRepository.computeIfAbsent(command.repositoryName(), name -> ConcurrentHashMap.newKeySet())
                .add(command.branch());
        Runnable hook = afterStudentRepositoryCreated;
        if (hook != null) {
            hook.run();
        }
        return created;
    }

    /**
     * Installs a hook the test runs right after a student repository is created, so a fact can change
     * between the binding preparation and its completion.
     * @param hook the hook, or null to remove it
     */
    public void afterStudentRepositoryCreated(Runnable hook) {
        this.afterStudentRepositoryCreated = hook;
    }

    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command, WorkspaceRepository repository, String templateCommitSha) {
        String expected = observedHeads.getOrDefault(command.templateRepository(), headCommitSha);
        Map<String, String> template = withoutTestsBranch(
                filesByRepository.getOrDefault(command.templateRepository(), defaultFiles()));
        Map<String, String> actual = filesByRepository.get(repository.httpUrl());
        if (!java.util.Objects.equals(expected, templateCommitSha) || !template.equals(actual)) {
            throw new ChallengeTemplateNotReadyException("The test workspace does not match its template fixture");
        }
        return new VerifiedTemplateSnapshot(expected, observedHeads.getOrDefault(repository.httpUrl(), expected),
                "test-tree-" + Integer.toHexString(template.hashCode()));
    }

    /**
     * {@inheritDoc}
     * The fixture compares the destination tree with the exact immutable source
     * commit under separate source and destination semantics.
     */
    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        Map<String, String> expected = withoutTestsBranch(
                sourceSnapshot(command.templateRepository(), templateCommitSha));
        Map<String, String> actual = filesByRepository.get(repository.httpUrl());
        if (!expected.equals(actual) || !templateCommitSha.equals(observedHeads.get(repository.httpUrl()))) {
            throw new ChallengeTemplateNotReadyException(
                    "The test workspace does not match its template fixture");
        }
        return new VerifiedTemplateSnapshot(templateCommitSha, templateCommitSha,
                "test-tree-" + Integer.toHexString(expected.hashCode()));
    }

    /**
     * {@inheritDoc}
     * It reads the branch the caller asked for: the canonical tests branch
     * carries the private evaluation content, every other ref the student tree.
     * Ignoring the ref made the whole-context tests blind to the tests branch
     * that the real adapter actually serves.
     */
    @Override
    public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId, String ref) {
        Map<String, String> files = isTestsRef(repositoryId, ref)
                ? hiddenFilesByRepository.getOrDefault(repositoryId, Map.of())
                : filesByRepository.getOrDefault(repositoryId, Map.of());
        return files.entrySet().stream()
                .map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * {@inheritDoc}
     * It lists the branch the commit belongs to, as {@link #getRepositoryFiles} reads it. Every entry is a regular
     * text file: the fixture keeps no modes.
     */
    @Override
    public List<GitTreeEntry> listTree(GitCourseConfig courseConfig, String repositoryId, String commitSha) {
        return branchFiles(repositoryId, commitSha).entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new GitTreeEntry(entry.getKey(), "100644", GitTreeEntry.TYPE_BLOB,
                        (long) entry.getValue().getBytes(StandardCharsets.UTF_8).length,
                        Integer.toHexString(entry.getValue().hashCode())))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, byte[]> readBlobs(GitCourseConfig courseConfig, String repositoryId, String commitSha,
            List<GitTreeEntry> entries, int maxBytesPerBlob) {
        Map<String, String> files = branchFiles(repositoryId, commitSha);
        Map<String, byte[]> contents = new HashMap<>();
        for (GitTreeEntry entry : entries) {
            String text = files.get(entry.path());
            if (text != null && text.getBytes(StandardCharsets.UTF_8).length <= maxBytesPerBlob) {
                contents.put(entry.path(), text.getBytes(StandardCharsets.UTF_8));
            }
        }
        return contents;
    }

    private Map<String, String> branchFiles(String repositoryId, String commitSha) {
        return isTestsRef(repositoryId, commitSha)
                ? hiddenFilesByRepository.getOrDefault(repositoryId, Map.of())
                : filesByRepository.getOrDefault(repositoryId, defaultFiles());
    }

    private boolean isTestsRef(String repositoryId, String ref) {
        return TESTS_BRANCH.equals(ref) || ref != null
                && ref.equals(observedHeads.get(repositoryId + "#tests"));
    }

    /**
     * {@inheritDoc}
     * A branch resolves to the fixture head; any other reference is its own commit.
     * The tree sha is derived from the files of the repository.
     */
    @Override
    public ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repositoryId, String ref) {
        // main resolves to where the branch points now, as the real provider does, so a commit made by the
        // provisioning (the seeded bug-fixing starter) is the one the challenge is pinned to.
        String commit = DEFAULT_BRANCH.equals(ref) ? currentRef(repositoryId, DEFAULT_BRANCH) : ref;
        return new ResolvedGitRef(commit, "test-tree-" + Integer.toHexString(
                filesByRepository.getOrDefault(repositoryId, defaultFiles()).hashCode()));
    }

    @Override
    public boolean supportsPreparedRefUpdate() {
        return true;
    }

    /**
     * Reports the branches the fixture holds: main plus every branch a commit
     * created, and tests once private content exists.
     */
    @Override
    public List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repositoryId) {
        Map<String, String> refs = new HashMap<>(refHeadsByRepository.getOrDefault(repositoryId, Map.of()));
        if (!refs.containsKey("refs/heads/main")) {
            refs.put("refs/heads/main", observedHeads.getOrDefault(repositoryId, headCommitSha));
        }
        if (!refs.containsKey("refs/heads/tests")
                && !hiddenFilesByRepository.getOrDefault(repositoryId, Map.of()).isEmpty()) {
            refs.put("refs/heads/tests", observedHeads.getOrDefault(repositoryId + "#tests", headCommitSha));
        }
        return refs.entrySet().stream().map(entry -> new GitBranchRef(entry.getKey(), entry.getValue())).toList();
    }

    /**
     * Prepares the resulting files without moving the branch, mirroring the real
     * adapter's immutable commit object.
     */
    @Override
    public PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repositoryId, String baseRef,
            CommitCommand command) {
        boolean tests = TESTS_BRANCH.equals(baseRef) || TESTS_BRANCH.equals(command.branch());
        Map<String, String> source = tests
                ? hiddenFilesByRepository.computeIfAbsent(repositoryId, key -> new ConcurrentHashMap<>())
                : filesByRepository.computeIfAbsent(repositoryId, key -> new ConcurrentHashMap<>());
        Map<String, String> resulting = new HashMap<>(source);
        if (command.files() != null) {
            command.files().forEach(file -> resulting.put(file.path(), file.content()));
        }
        if (command.deletedPaths() != null) {
            command.deletedPaths().forEach(resulting::remove);
        }
        String baseSha = currentRef(repositoryId, command.branch());
        String sha = nextSha("b10b");
        preparedCommits.put(sha, new PreparedFiles(resulting, tests));
        return new PreparedCommit(sha, baseSha);
    }

    /**
     * Applies a prepared commit only when the branch still points where the
     * caller expects, mirroring the provider's non-forced ref patch.
     */
    @Override
    public CommitResult updateRefCas(GitCourseConfig courseConfig, String repositoryId, String branch,
            String expectedOldSha, String newSha) {
        String current = currentRef(repositoryId, branch);
        boolean expectedAbsent = expectedOldSha == null || expectedOldSha.isBlank()
                || expectedOldSha.chars().allMatch(character -> character == '0');
        if (expectedAbsent ? current != null : !expectedOldSha.equals(current)) {
            throw new RepositoryConflictException("The branch " + branch + " moved from the expected base");
        }
        PreparedFiles prepared = preparedCommits.remove(newSha);
        if (prepared == null) {
            throw new RepositoryConflictException("The prepared commit " + newSha + " is unknown");
        }
        if (prepared.tests()) {
            hiddenFilesByRepository.put(repositoryId, prepared.files());
            observedHeads.put(repositoryId + "#tests", newSha);
        } else {
            filesByRepository.put(repositoryId, prepared.files());
            observedHeads.put(repositoryId, newSha);
        }
        refHeadsByRepository.computeIfAbsent(repositoryId, key -> new ConcurrentHashMap<>())
                .put("refs/heads/" + branch, newSha);
        return new CommitResult(newSha, branch, Instant.now());
    }

    private String currentRef(String repositoryId, String branch) {
        Map<String, String> refs = refHeadsByRepository.getOrDefault(repositoryId, Map.of());
        String full = "refs/heads/" + branch;
        if (refs.containsKey(full)) {
            return refs.get(full);
        }
        if (TESTS_BRANCH.equals(branch)) {
            return hiddenFilesByRepository.getOrDefault(repositoryId, Map.of()).isEmpty()
                    ? null : observedHeads.get(repositoryId + "#tests");
        }
        return observedHeads.getOrDefault(repositoryId, headCommitSha);
    }

    private record PreparedFiles(Map<String, String> files, boolean tests) {
    }

    /**
     * The fixture keeps a single tree per repository, so a branch carries no
     * state of its own and creating it is a no-op.
     */
    @Override
    public void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch, String sourceBranch) {
        // Intentionally empty: see the class note on the single tree per repository.
    }

    /**
     * A student repository is generated from the main branch only, so the
     * tests branch files, which live at the root of the template, never reach it.
     */
    private static Map<String, String> withoutTestsBranch(Map<String, String> templateFiles) {
        Map<String, String> mainOnly = new HashMap<>();
        templateFiles.forEach((path, content) -> {
            if (!path.startsWith(TESTS_DIRECTORY + "/") && !path.equals(GRADING_FILE)) {
                mainOnly.put(path, content);
            }
        });
        return mainOnly;
    }

    /**
     * Reports whether the adapter holds a repository for the given name.
     * @param repositoryName the student repository name
     * @return the number of repositories stored for that name
     */
    public int repositoryCount(String repositoryName) {
        return repositories.containsKey(repositoryName) ? 1 : 0;
    }

    /** Returns the number of distinct provisioned student repositories. */
    public int repositoryCount() {
        return repositories.size();
    }

    /**
     * Reads the URL of the repository the adapter holds for the given name, so
     * a test can assert it did not move across preparations.
     * @param repositoryName the student repository name
     * @return the repository HTML URL, or {@code null} when it does not exist
     */
    public String repositoryUrl(String repositoryName) {
        WorkspaceRepository repository = repositories.get(repositoryName);
        return repository == null ? null : repository.httpUrl();
    }

    /**
     * Counts the distinct attempt branches the adapter was asked to ensure for
     * the given repository.
     * @param repositoryName the student repository name
     * @return the number of distinct branches of that repository
     */
    public int branchCount(String repositoryName) {
        Set<String> branches = branchesByRepository.get(repositoryName);
        return branches == null ? 0 : branches.size();
    }

    /**
     * {@inheritDoc}
     * The fixture creates the template only with the exact ownership marker.
     */
    @Override
    public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
            CreateTemplateCommand command) {
        requireTestMarker(command.ownershipMarker(), "practical-template:");
        WorkspaceRepository existing = repositories.get(command.repositoryName());
        if (existing != null) {
            if (!command.ownershipMarker().equals(ownershipMarkers.get(command.repositoryName()))) {
                throw new RepositoryConflictException("The existing local template is not owned by this challenge");
            }
            return existing;
        }
        WorkspaceRepository template = new WorkspaceRepository("repo-" + sequence.incrementAndGet(),
                URL_SCHEME + command.repositoryName(), DEFAULT_BRANCH, headCommitSha);
        repositories.put(command.repositoryName(), template);
        filesByRepository.put(template.httpUrl(), new ConcurrentHashMap<>(defaultFiles()));
        observedHeads.put(template.httpUrl(), headCommitSha);
        ownershipMarkers.put(command.repositoryName(), command.ownershipMarker());
        return template;
    }

    @Override
    public WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig, CreateTemplateCommand command) {
        return repositories.computeIfAbsent(command.repositoryName(), name -> {
            WorkspaceRepository template = new WorkspaceRepository("repo-" + sequence.incrementAndGet(),
                    URL_SCHEME + name, DEFAULT_BRANCH, headCommitSha);
            filesByRepository.put(template.httpUrl(), new ConcurrentHashMap<>(defaultFiles()));
            return template;
        });
    }

    @Override
    public CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        // A commit to the hidden tests branch moves that branch, as the real provider does, not main.
        if (TESTS_BRANCH.equals(command.branch())) {
            return commitBranch(courseConfig, repositoryId, command);
        }
        Map<String, String> files = filesByRepository.computeIfAbsent(repositoryId,
                key -> new ConcurrentHashMap<>());
        if (command.files() != null) {
            command.files().forEach(file -> files.put(file.path(), file.content()));
        }
        if (command.deletedPaths() != null) {
            command.deletedPaths().forEach(files::remove);
        }
        String sha = nextSha("10ca15");
        observedHeads.put(repositoryId, sha);
        refHeadsByRepository.computeIfAbsent(repositoryId, key -> new ConcurrentHashMap<>())
                .put("refs/heads/" + command.branch(), sha);
        return new CommitResult(sha, command.branch(), Instant.now());
    }

    @Override
    public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig, String repositoryName) {
        return repositories.computeIfAbsent("platform:" + repositoryName, key -> new WorkspaceRepository(
                "repo-" + sequence.incrementAndGet(), "https://in-memory.local/" + repositoryName, "main",
                "sha-" + sequence.get()));
    }

    @Override
    public CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId, String branch,
            List<WorkspaceFile> files, String message) {
        return commitCode(courseConfig, repositoryId,
                new CommitCommand(branch, message, "in-memory", "in-memory@students.local", files, List.of()));
    }

    @Override
    public CommitResult commitBranch(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        Map<String, String> files = hiddenFilesByRepository.computeIfAbsent(repositoryId,
                key -> new ConcurrentHashMap<>());
        if (command.files() != null) {
            command.files().forEach(file -> files.put(file.path(), file.content()));
        }
        if (command.deletedPaths() != null) {
            command.deletedPaths().forEach(files::remove);
        }
        String sha = nextSha("10ca15");
        observedHeads.put(repositoryId + "#tests", sha);
        refHeadsByRepository.computeIfAbsent(repositoryId, key -> new ConcurrentHashMap<>())
                .put("refs/heads/" + command.branch(), sha);
        return new CommitResult(sha, command.branch(), Instant.now());
    }

    /**
     * {@inheritDoc}
     * It mirrors the projection of the real adapter: the editor read sees the
     * editor root without any tests directory and the authoring read sees that
     * same root with them. Ignoring the flag made the whole-context tests blind
     * to the projection, which is exactly the seam a real provider exposes.
     */
    @Override
    public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
            boolean includeTestArtifacts) {
        Map<String, String> files = isTestsRef(repositoryId, ref)
                ? hiddenFilesByRepository.getOrDefault(repositoryId, Map.of())
                : filesByRepository.getOrDefault(repositoryId, defaultFiles());
        return files.entrySet().stream()
                .filter(entry -> isVisible(entry.getKey(), includeTestArtifacts))
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue()))
                .toList();
    }

    private boolean isVisible(String path, boolean includeTestArtifacts) {
        String normalized = path.replace('\\', '/');
        boolean insideEditorRoot = editorRoot == null || editorRoot.isBlank()
                || normalized.equals(editorRoot) || normalized.startsWith(editorRoot + "/");
        boolean insideSandboxTestsWrapper = includeTestArtifacts && normalized.startsWith("tests/");
        return (insideEditorRoot || insideSandboxTestsWrapper)
                && (includeTestArtifacts || !hasTestsSegment(normalized));
    }

    private static boolean hasTestsSegment(String path) {
        return Arrays.stream(path.split("/")).anyMatch(TESTS_DIRECTORY::equalsIgnoreCase);
    }

    /**
     * {@inheritDoc}
     * The local provider ignores the repository and the ref: every repository
     * reports the same deterministic history, truncated to the requested limit.
     */
    @Override
    public List<CommitSummary> getCommitHistory(GitCourseConfig courseConfig, String repositoryId, String ref, int limit) {
        int bounded = Math.max(0, Math.min(limit, FIXED_HISTORY.size()));
        return new ArrayList<>(FIXED_HISTORY.subList(0, bounded));
    }

    private static List<CommitSummary> buildFixedHistory() {
        List<CommitSummary> history = new ArrayList<>(FIXED_HISTORY_SIZE);
        Instant newest = Instant.parse("2026-01-01T00:00:00Z");
        for (int index = 0; index < FIXED_HISTORY_SIZE; index++) {
            history.add(new CommitSummary(
                    String.format("local-commit-%03d", index),
                    "Local commit " + index,
                    "student-local",
                    newest.minusSeconds(index)));
        }
        return List.copyOf(history);
    }

    /**
     * {@inheritDoc}
     * The local provider holds no credentials, so it reports an authorized
     * status for the organization of the course. A course without organization
     * is a deployment error and fails as not configured, exactly like the
     * GitHub provider, which keeps the integration tests on the same path.
     */
    @Override
    public WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig) {
        String organization = courseConfig == null ? null : courseConfig.organizationOrGroup();
        if (organization == null || organization.isBlank()) {
            throw new WorkspaceNotConfiguredException(
                    "The Git provider organization of the course is not configured");
        }
        return new WorkspaceGitStatus(true, organization, null, Instant.now(),
                "The local Git provider is authorized for " + organization);
    }

    private Map<String, String> sourceSnapshot(String repositoryUrl, String templateCommitSha) {
        String observed = observedHeads.getOrDefault(repositoryUrl, headCommitSha);
        if (!observed.equals(templateCommitSha)) {
            throw new ChallengeTemplateNotReadyException("The local template commit is not the expected immutable one");
        }
        return filesByRepository.getOrDefault(repositoryUrl, defaultFiles());
    }

    private static void requireTestMarker(String marker, String prefix) {
        if (marker == null || marker.isBlank() || !marker.startsWith(prefix)) {
            throw new WorkspaceNotConfiguredException("The local repository ownership marker is required");
        }
    }

    private String nextSha(String prefix) {
        int digits = 40 - prefix.length();
        return prefix + String.format("%0" + digits + "x", sequence.incrementAndGet());
    }

    private static Map<String, String> defaultFiles() {
        return Map.of(DEFAULT_FILE_PATH, DEFAULT_FILE_CONTENT);
    }
}
