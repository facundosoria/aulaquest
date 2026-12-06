package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.time.Instant;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory {@link GitProviderPort} of the demo mode: the repositories, their
 * files and their commits live in this object, so no Git host is ever
 * reached. Repository urls and commit shas are fake but well formed (the shas
 * fit the 40 characters the attempt columns allow). It implements the LOCAL
 * provider type, which is what the demo course configuration points at.
 *
 * <p>It behaves like Git where it matters to the attempts: every commit is an
 * immutable snapshot of the whole tree, identified by its sha, and a branch is
 * only a pointer to the sha of its latest commit. Reading a sha therefore
 * returns the content of that commit even after later commits, and the
 * branches of a repository (one per attempt) never overwrite each other.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DemoGitProviderAdapter implements GitProviderPort {

    /**
     * Scheme of the fake repository urls.
     */
    private static final String URL_SCHEME = "demo://git/";

    /**
     * Default branch of a template repository.
     */
    private static final String DEFAULT_BRANCH = "main";

    /**
     * Format of the fake commit shas: 40 hexadecimal characters.
     */
    private static final String SHA_FORMAT = "d3300000%032x";

    /**
     * Editor root the student projection starts from.
     */
    private final String editorRoot;

    /**
     * Repositories by their name, so provisioning is idempotent.
     */
    private final Map<String, WorkspaceRepository> repositoriesByName = new ConcurrentHashMap<>();

    /**
     * Git state of every repository, by its url.
     */
    private final Map<String, DemoRepository> stateByUrl = new ConcurrentHashMap<>();

    /**
     * Exact ownership marker of every repository created by the split source
     * and destination path.
     */
    private final Map<String, String> ownershipMarkers = new ConcurrentHashMap<>();

    /**
     * Source of the numbers behind repository ids and commit shas.
     */
    private final AtomicLong sequence = new AtomicLong();

    /**
     * Creates the adapter.
     * @param editorRootPath the editor root the student projection starts from
     */
    public DemoGitProviderAdapter(String editorRootPath) {
        this.editorRoot = editorRootPath;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GitProviderType getProviderType() {
        return GitProviderType.LOCAL;
    }

    /**
     * {@inheritDoc}
     * The new repository starts from the tree of the template's default branch.
     */
    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command) {
        WorkspaceRepository repository = repositoriesByName.computeIfAbsent(command.repositoryName(), name -> {
            Map<String, String> templateFiles = Optional.ofNullable(stateByUrl.get(command.templateRepository()))
                    .map(DemoRepository::defaultBranchFiles)
                    .orElseGet(() -> DemoSnapshotCopySupport.baseFiles(command.templateRepository()));
            return register(name, DEFAULT_BRANCH, templateFiles);
        });
        stateByUrl.get(repository.httpUrl()).ensureBranch(command.branch(), DEFAULT_BRANCH);
        return repository;
    }

    /**
     * {@inheritDoc}
     * The demo copies the exact immutable source snapshot and requires the
     * exact ownership marker before reusing an existing destination.
     */
    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        DemoSnapshotCopySupport.requireMarker(command.ownershipMarker(), "practical-attempt:");
        Map<String, String> expected = DemoSnapshotCopySupport.requireSnapshot(
                stateByUrl.get(command.templateRepository()), templateCommitSha);
        WorkspaceRepository existing = repositoriesByName.get(command.repositoryName());
        if (existing != null) {
            if (!command.ownershipMarker().equals(ownershipMarkers.get(command.repositoryName()))) {
                throw new RepositoryConflictException("The existing demo repository is not owned by this attempt");
            }
            DemoRepository state = stateByUrl.get(existing.httpUrl());
            if (state == null || !expected.equals(state.filesAt(command.branch()).orElse(Map.of()))) {
                throw new ChallengeTemplateNotReadyException(
                        "The existing demo repository does not match the template snapshot");
            }
            return existing;
        }
        WorkspaceRepository created = register(command.repositoryName(), command.branch(), expected);
        ownershipMarkers.put(command.repositoryName(), command.ownershipMarker());
        return created;
    }

    /** {@inheritDoc} */
    @Override
    public ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repositoryId, String ref) {
        DemoRepository repository = stateByUrl.get(repositoryId);
        if (repository == null) {
            throw new WorkspaceNotConfiguredException("The demo repository has no configured snapshot");
        }
        return repository.resolve(ref);
    }

    /** {@inheritDoc} */
    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command, WorkspaceRepository repository, String templateCommitSha) {
        DemoRepository template = stateByUrl.get(command.templateRepository());
        DemoRepository workspace = stateByUrl.get(repository.httpUrl());
        Map<String, String> expected = template == null ? null : template.commitSnapshot(templateCommitSha);
        if (expected == null || workspace == null) {
            throw new ChallengeTemplateNotReadyException("The demo template snapshot is unavailable");
        }
        return workspace.verify(command.branch(), templateCommitSha, expected);
    }

    /**
     * {@inheritDoc}
     * The demo reads the template commit from the supplied institutional source and
     * keeps the destination snapshot separate.
     */
    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        Map<String, String> expected = DemoSnapshotCopySupport.requireSnapshot(
                stateByUrl.get(command.templateRepository()), templateCommitSha);
        DemoRepository workspace = stateByUrl.get(repository.httpUrl());
        if (workspace == null) {
            throw new ChallengeTemplateNotReadyException("The demo workspace snapshot is unavailable");
        }
        return workspace.verify(command.branch(), templateCommitSha, expected);
    }

    /**
     * {@inheritDoc}
     * The demo creates the template in the institutional organization and requires the
     * exact ownership marker before reusing an existing one.
     */
    @Override
    public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
            CreateTemplateCommand command) {
        DemoSnapshotCopySupport.requireMarker(command.ownershipMarker(), "practical-template:");
        WorkspaceRepository existing = repositoriesByName.get(command.repositoryName());
        if (existing != null) {
            if (!command.ownershipMarker().equals(ownershipMarkers.get(command.repositoryName()))) {
                throw new RepositoryConflictException("The existing demo template is not owned by this challenge");
            }
            return existing;
        }
        WorkspaceRepository created = register(command.repositoryName(), DEFAULT_BRANCH,
                DemoSnapshotCopySupport.templateFiles(command.baseTemplateRepository()));
        ownershipMarkers.put(command.repositoryName(), command.ownershipMarker());
        return created;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig, CreateTemplateCommand command) {
        return repositoriesByName.computeIfAbsent(command.repositoryName(),
                name -> register(name, DEFAULT_BRANCH, DemoSnapshotCopySupport.templateFiles(
                        command.baseTemplateRepository())));
    }

    /**
     * {@inheritDoc}
     * The commit is a new immutable snapshot built on the head of the branch
     * (or, for a branch that does not exist yet, on the head of the default
     * branch, as the branch is created from it).
     */
    @Override
    public CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        DemoRepository repository = stateByUrl.computeIfAbsent(repositoryId,
                url -> new DemoRepository(DEFAULT_BRANCH, nextSha(), Map.of()));
        CommitResult result = new CommitResult(nextSha(), command.branch(), Instant.now());
        CommitSummary summary = new CommitSummary(result.commitSha(), command.message(), command.authorName(),
                result.committedAt());
        repository.commit(command, summary);
        return result;
    }

    @Override
    public CommitResult commitBranch(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        return commitCode(courseConfig, repositoryId, command);
    }

    /** {@inheritDoc} */
    @Override
    public boolean supportsPreparedRefUpdate() {
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repositoryId) {
        return stateByUrl.get(repositoryId).branchRefs();
    }

    /** {@inheritDoc} */
    @Override
    public PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repositoryId, String baseRef,
            CommitCommand command) {
        CommitSummary summary = new CommitSummary(nextSha(), command.message(), command.authorName(), Instant.now());
        return stateByUrl.get(repositoryId).prepare(baseRef, command, summary);
    }

    /** {@inheritDoc} */
    @Override
    public CommitResult updateRefCas(GitCourseConfig courseConfig, String repositoryId, String branch,
            String expectedOldSha, String newSha) {
        return stateByUrl.get(repositoryId).move(branch, expectedOldSha, newSha);
    }

    /**
     * {@inheritDoc}
     * The platform repository is kept apart from the student repositories by its own key.
     */
    @Override
    public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig, String repositoryName) {
        return repositoriesByName.computeIfAbsent("platform:" + repositoryName,
                key -> register(repositoryName, DEFAULT_BRANCH, Map.of("README.md", "")));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId, String branch,
            List<WorkspaceFile> files, String message) {
        return commitCode(courseConfig, repositoryId,
                new CommitCommand(branch, message, "demo", "demo@students.local", files, List.of()));
    }

    /**
     * {@inheritDoc}
     * The reference may be a commit sha or a branch; an unknown one reads as
     * an empty tree.
     */
    @Override
    public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
            boolean includeTestArtifacts) {
        return DemoSnapshotCopySupport.visibleFiles(stateByUrl.get(repositoryId), ref, editorRoot,
                includeTestArtifacts);
    }

    /**
     * {@inheritDoc}
     * The demo keeps no editor projection, so every file of the reference is returned.
     */
    @Override
    public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId, String ref) {
        return DemoSnapshotCopySupport.allFiles(stateByUrl.get(repositoryId), ref);
    }

    /**
     * {@inheritDoc}
     * The demo keeps only regular text files, so every entry is a {@code 100644} blob.
     */
    @Override
    public List<GitTreeEntry> listTree(GitCourseConfig courseConfig, String repositoryId, String commitSha) {
        return demoSnapshot(repositoryId, commitSha).entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new GitTreeEntry(entry.getKey(), "100644", GitTreeEntry.TYPE_BLOB,
                        (long) entry.getValue().getBytes(StandardCharsets.UTF_8).length, blobId(entry.getValue())))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, byte[]> readBlobs(GitCourseConfig courseConfig, String repositoryId, String commitSha,
            List<GitTreeEntry> entries, int maxBytesPerBlob) {
        Map<String, String> snapshot = demoSnapshot(repositoryId, commitSha);
        Map<String, byte[]> contents = new LinkedHashMap<>();
        for (GitTreeEntry entry : entries) {
            String text = snapshot.get(entry.path());
            if (text != null && entry.isRegularFile()) {
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                if (bytes.length <= maxBytesPerBlob) {
                    contents.put(entry.path(), bytes);
                }
            }
        }
        return contents;
    }

    private Map<String, String> demoSnapshot(String repositoryId, String commitSha) {
        Map<String, String> snapshot = Optional.ofNullable(stateByUrl.get(repositoryId))
                .map(repository -> repository.commitSnapshot(commitSha)).orElse(null);
        if (snapshot == null) {
            throw new ProviderNotFoundException("The demo commit " + commitSha + " does not exist");
        }
        return snapshot;
    }

    // Mismo id que calcula Git para un blob: sha1("blob <bytes>\0" + contenido).
    private static String blobId(String text) {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
            digest.update(("blob " + body.length + "\0").getBytes(StandardCharsets.US_ASCII));
            return java.util.HexFormat.of().formatHex(digest.digest(body));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-1 is not available", unavailable);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch, String sourceBranch) {
        DemoRepository repository = stateByUrl.get(repositoryId);
        if (repository == null) {
            throw new ProviderNotFoundException("The demo repository " + repositoryId + " does not exist");
        }
        repository.ensureBranch(branch, sourceBranch);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CommitSummary> getCommitHistory(GitCourseConfig courseConfig, String repositoryId, String ref,
            int limit) {
        List<CommitSummary> history = Optional.ofNullable(stateByUrl.get(repositoryId))
                .map(repository -> repository.historyOf(ref))
                .orElse(List.of());
        return List.copyOf(history.subList(0, Math.max(0, Math.min(limit, history.size()))));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig) {
        return new WorkspaceGitStatus(true, courseConfig.organizationOrGroup(), null, Instant.now(),
                "The demo Git provider lives in memory");
    }

    private WorkspaceRepository register(String name, String defaultBranch, Map<String, String> initialFiles) {
        String initialSha = nextSha();
        WorkspaceRepository created = new WorkspaceRepository("demo-repo-" + sequence.incrementAndGet(),
                URL_SCHEME + name, defaultBranch, initialSha);
        stateByUrl.put(created.httpUrl(), new DemoRepository(defaultBranch, initialSha, initialFiles));
        return created;
    }

    private String nextSha() {
        return String.format(SHA_FORMAT, sequence.incrementAndGet());
    }

    /**
     * Git state of one repository: the frozen tree of every commit by sha,
     * the sha each branch points to, and the history of each branch. Every
     * stored map and list is immutable; they are replaced, never changed, and
     * all access goes through methods that hold the monitor of this object.
     */
    static final class DemoRepository {

        /**
         * Branch that new branches are created from.
         */
        private final String defaultBranch;

        /**
         * Frozen tree (path to content, sorted by path) of each commit, by sha.
         */
        private final Map<String, Map<String, String>> snapshotsBySha = new HashMap<>();

        /**
         * Sha of the latest commit of each branch.
         */
        private final Map<String, String> headByBranch = new HashMap<>();

        /**
         * Immutable history ending at each commit, newest first.
         */
        private final Map<String, List<CommitSummary>> historyBySha = new HashMap<>();

        /**
         * Creates a repository whose default branch starts at an initial commit.
         * @param branch the default branch
         * @param initialSha the sha of the initial commit
         * @param initialFiles the tree of the initial commit
         */
        DemoRepository(String branch, String initialSha, Map<String, String> initialFiles) {
            this.defaultBranch = branch;
            snapshotsBySha.put(initialSha, freeze(initialFiles));
            headByBranch.put(branch, initialSha);
            historyBySha.put(initialSha, List.of());
        }

        /**
         * Gets the tree at the head of the default branch.
         * @return the frozen tree
         */
        synchronized Map<String, String> defaultBranchFiles() {
            return snapshotsBySha.get(headByBranch.get(defaultBranch));
        }

        /**
         * Reads only an immutable commit; mutable branch names are not accepted.
         * @param commitSha expected commit
         * @return complete frozen files, or null for an unknown commit
         */
        synchronized Map<String, String> commitSnapshot(String commitSha) {
            return snapshotsBySha.get(commitSha);
        }

        /**
         * Creates a new branch from the head of the source branch without
         * replacing an existing branch.
         * @param branch the branch to create
         * @param sourceBranch the branch whose head the new branch starts from
         */
        synchronized void ensureBranch(String branch, String sourceBranch) {
            if (!headByBranch.containsKey(branch)) {
                headByBranch.put(branch, resolve(sourceBranch).commitSha());
            }
        }

        /**
         * Compares complete immutable demo snapshots under the repository monitor.
         * @param branch attempt branch
         * @param templateCommit expected template version
         * @param expected complete expected files
         * @return facts about the observed demo commit
         */
        synchronized VerifiedTemplateSnapshot verify(String branch, String templateCommit, Map<String, String> expected) {
            String head = headByBranch.get(branch);
            Map<String, String> actual = snapshotsBySha.get(head);
            if (actual == null || !actual.equals(expected)) {
                throw new ChallengeTemplateNotReadyException("The demo attempt does not match the template snapshot");
            }
            return new VerifiedTemplateSnapshot(templateCommit, head, treeSha(actual));
        }

        /**
         * Resolves an existing branch or immutable snapshot under the repository monitor.
         * @param ref branch name or immutable commit
         * @return the observed commit and tree identifiers
         */
        synchronized ResolvedGitRef resolve(String ref) {
            String commit = headByBranch.getOrDefault(ref, ref);
            Map<String, String> files = snapshotsBySha.get(commit);
            if (files == null) {
                throw new ChallengeTemplateNotReadyException("The demo Git reference is unavailable");
            }
            return new ResolvedGitRef(commit, treeSha(files));
        }

        private static String treeSha(Map<String, String> files) {
            StringBuilder canonical = new StringBuilder();
            files.forEach((path, content) -> canonical.append(path.length()).append(':').append(path)
                    .append(content.length()).append(':').append(content));
            try {
                return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1")
                        .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (java.security.NoSuchAlgorithmException unavailable) {
                throw new IllegalStateException("SHA-1 is unavailable", unavailable);
            }
        }

        /**
         * Gets the frozen tree a reference points to.
         * @param ref a commit sha or a branch name
         * @return the tree, or empty when the reference is unknown
         */
        synchronized Optional<Map<String, String>> filesAt(String ref) {
            Map<String, String> bySha = snapshotsBySha.get(ref);
            if (bySha != null) {
                return Optional.of(bySha);
            }
            return Optional.ofNullable(headByBranch.get(ref)).map(snapshotsBySha::get);
        }

        /**
         * Gets the commits of a branch.
         * @param branch the branch name
         * @return the commits, newest first; empty for an unknown branch
         */
        synchronized List<CommitSummary> historyOf(String branch) {
            return historyBySha.getOrDefault(headByBranch.get(branch), List.of());
        }

        /**
         * Records a commit on a branch: a new frozen tree built on the head
         * of the branch, which then points to it.
         * @param command the files to write and the paths to delete
         * @param summary the commit being recorded, whose sha names the new tree
         */
        synchronized void commit(CommitCommand command, CommitSummary summary) {
            String branch = command.branch();
            String parent = headByBranch.getOrDefault(branch, headByBranch.get(defaultBranch));
            prepare(parent, command, summary);
            headByBranch.put(branch, summary.sha());
        }

        /**
         * Lists a consistent complete branch snapshot.
         * @return every branch and its current commit
         */
        synchronized List<GitBranchRef> branchRefs() {
            return headByBranch.entrySet().stream()
                    .map(entry -> new GitBranchRef("refs/heads/" + entry.getKey(), entry.getValue())).toList();
        }

        /**
         * Builds an immutable candidate without changing any branch.
         * @param baseRef the immutable base or a branch
         * @param command the files and deletions
         * @param summary the candidate metadata
         * @return the detached candidate and its parent
         */
        synchronized PreparedCommit prepare(String baseRef, CommitCommand command, CommitSummary summary) {
            String parent = headByBranch.getOrDefault(baseRef, baseRef);
            if (!snapshotsBySha.containsKey(parent)) {
                throw new RepositoryConflictException("The demo base commit is unknown");
            }
            Map<String, String> tree = new HashMap<>(snapshotsBySha.get(parent));
            if (command.files() != null) {
                command.files().forEach(file -> tree.put(file.path(), file.content()));
            }
            if (command.deletedPaths() != null) {
                command.deletedPaths().forEach(tree::remove);
            }
            List<CommitSummary> history = new ArrayList<>();
            history.add(summary);
            history.addAll(historyBySha.getOrDefault(parent, List.of()));
            snapshotsBySha.put(summary.sha(), freeze(tree));
            historyBySha.put(summary.sha(), List.copyOf(history));
            return new PreparedCommit(summary.sha(), parent);
        }

        /**
         * Moves a branch under the same monitor used by ordinary demo commits.
         * @param branch the branch name
         * @param expectedOldSha the observed commit, or null/zero for an absent branch
         * @param newSha the candidate, or null to delete
         * @return the resulting branch update
         */
        synchronized CommitResult move(String branch, String expectedOldSha, String newSha) {
            String expected = expectedOldSha == null || expectedOldSha.matches("0+") ? null : expectedOldSha;
            if (!java.util.Objects.equals(headByBranch.get(branch), expected)) {
                throw new RepositoryConflictException("The demo branch moved from the expected base");
            }
            if (newSha == null) {
                headByBranch.remove(branch);
            } else {
                if (!snapshotsBySha.containsKey(newSha)) {
                    throw new RepositoryConflictException("The demo candidate commit is unknown");
                }
                headByBranch.put(branch, newSha);
            }
            return new CommitResult(newSha, branch, Instant.now());
        }

        private static Map<String, String> freeze(Map<String, String> tree) {
            return Collections.unmodifiableMap(new TreeMap<>(tree));
        }
    }
}
