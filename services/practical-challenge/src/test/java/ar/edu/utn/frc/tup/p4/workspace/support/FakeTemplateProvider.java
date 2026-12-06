package ar.edu.utn.frc.tup.p4.workspace.support;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Scriptable GitHub-like provider for the template snapshot tests: public files
 * per (repository, ref), a tests branch per repository, resolved refs, call
 * counters, a gate that holds a read open and a failure switch.
 */
public class FakeTemplateProvider implements GitProviderPort {

    private final Map<String, Map<String, List<WorkspaceFile>>> publicFiles = new HashMap<>();

    private final Map<String, List<WorkspaceFile>> testsBranch = new HashMap<>();

    private final Map<String, Map<String, ResolvedGitRef>> refs = new HashMap<>();

    /** Number of {@code getFiles} calls. */
    public final AtomicInteger fileReads = new AtomicInteger();

    /** Number of {@code getRepositoryFiles} calls. */
    public final AtomicInteger testsReads = new AtomicInteger();

    /** Number of {@code resolveRef} calls. */
    public final AtomicInteger refResolutions = new AtomicInteger();

    /** Configuration seen by the last read. */
    public volatile GitCourseConfig lastConfig;

    /** When positive, this many public reads fail before reads succeed again. */
    public final AtomicInteger failingReads = new AtomicInteger();

    /** When set, a public read waits on it until it is released. */
    public volatile CountDownLatch gate;

    /** Latch released when a public read reaches the gate. */
    public final CountDownLatch readStarted = new CountDownLatch(1);

    /**
     * Seeds the public files of a repository at a ref.
     * @param repository the repository
     * @param ref the branch or commit
     * @param files the files
     */
    public synchronized void seedFiles(String repository, String ref, List<WorkspaceFile> files) {
        publicFiles.computeIfAbsent(repository, key -> new HashMap<>()).put(ref, files);
    }

    /**
     * Seeds the tests branch of a repository.
     * @param repository the repository
     * @param files the files of the tests branch
     */
    public synchronized void seedTests(String repository, List<WorkspaceFile> files) {
        testsBranch.put(repository, files);
    }

    /**
     * Seeds what a ref resolves to.
     * @param repository the repository
     * @param ref the branch or commit
     * @param resolved the commit and tree
     */
    public synchronized void seedRef(String repository, String ref, ResolvedGitRef resolved) {
        refs.computeIfAbsent(repository, key -> new HashMap<>()).put(ref, resolved);
    }

    @Override
    public GitProviderType getProviderType() {
        return GitProviderType.GITHUB;
    }

    @Override
    public List<WorkspaceFile> getFiles(GitCourseConfig config, String repositoryId, String ref,
            boolean includeTestArtifacts) {
        fileReads.incrementAndGet();
        lastConfig = config;
        CountDownLatch held = gate;
        if (held != null) {
            readStarted.countDown();
            await(held);
        }
        if (failingReads.getAndUpdate(count -> Math.max(0, count - 1)) > 0) {
            throw new ProviderClientException("provider refused the read");
        }
        synchronized (this) {
            List<WorkspaceFile> files = publicFiles.getOrDefault(repositoryId, Map.of()).get(ref);
            if (files == null) {
                throw new ProviderNotFoundException("no files for " + repositoryId + "@" + ref);
            }
            return files;
        }
    }

    @Override
    public synchronized List<WorkspaceFile> getRepositoryFiles(GitCourseConfig config, String repositoryId,
            String ref) {
        testsReads.incrementAndGet();
        List<WorkspaceFile> files = "tests".equals(ref) ? testsBranch.get(repositoryId) : null;
        if (files == null) {
            throw new ProviderNotFoundException("no branch " + ref + " in " + repositoryId);
        }
        return files;
    }

    @Override
    public ResolvedGitRef resolveRef(GitCourseConfig config, String repositoryId, String ref) {
        refResolutions.incrementAndGet();
        lastConfig = config;
        synchronized (this) {
            ResolvedGitRef resolved = refs.getOrDefault(repositoryId, Map.of()).get(ref);
            if (resolved == null) {
                throw new ProviderNotFoundException("unknown ref " + ref + " in " + repositoryId);
            }
            return resolved;
        }
    }

    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig config, CreateWorkspaceCommand command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig config,
            CreateTemplateCommand command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WorkspaceRepository createTemplateRepository(GitCourseConfig config, CreateTemplateCommand command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommitResult commitCode(GitCourseConfig config, String repositoryId, CommitCommand command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig config, String repositoryName) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommitResult commitToPlatformRepository(GitCourseConfig config, String repositoryId, String branch,
            List<WorkspaceFile> files, String message) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void ensureBranch(GitCourseConfig config, String repositoryId, String branch, String sourceBranch) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<CommitSummary> getCommitHistory(GitCourseConfig config, String repositoryId, String ref, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WorkspaceGitStatus checkStatus(GitCourseConfig config) {
        throw new UnsupportedOperationException();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
