package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringDraftSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Stores private editor snapshots for production sandbox execution. */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
public class RefactoringPreviewSnapshotStore {

    /** Course Git configuration lookup. */
    private final CourseGitConfigPort configs;

    /** Git provider adapters. */
    private final GitProviderFactory providers;

    /** Private platform repository for ephemeral preview snapshots. */
    private final String repositoryName;

    /**
     * Creates the preview component with its required adapters.
     * @param courseConfigs course git configuration lookup
     * @param providerFactory git provider adapters
     * @param platformRepositoryName private snapshot repository
     */
    public RefactoringPreviewSnapshotStore(CourseGitConfigPort courseConfigs, GitProviderFactory providerFactory,
            @Value("${app.regrade.repository-name:regrades}") String platformRepositoryName) {
        this.configs = courseConfigs;
        this.providers = providerFactory;
        this.repositoryName = platformRepositoryName;
    }

    /**
     * Publishes a private immutable Git snapshot for sandbox execution.
     * @param run immutable execution inputs
     * @return the publish result
     */
    public Snapshot publish(RefactoringPreviewRun run) {
        GitCourseConfig config = resolveConfiguration(run.getCourseCohortId());
        GitProviderPort provider = providers.getProvider(config.providerType());
        WorkspaceRepository platform = provider.getOrCreatePlatformRepository(config, repositoryName);
        CommitResult commit = provider.commitToPlatformRepository(config, platform.id(),
                "refactoring-preview-" + run.getPreviewId(), run.getFiles(),
                "Refactoring preview " + run.getPreviewId());
        RepositorySlug slug = RepositorySlug.of(platform.httpUrl());
        return new Snapshot(slug.owner() + "/" + slug.name(), commit.commitSha());
    }

    /**
     * Publishes the complete draft as two private immutable commits: the project
     * (sources and visible tests) and the private tests with grading configuration.
     * @param run immutable execution inputs of a draft preview
     * @param draft validated complete editor snapshot
     * @return both commits
     */
    public DraftSnapshots publishDraft(RefactoringPreviewRun run, RefactoringDraftSnapshot draft) {
        GitCourseConfig config = resolveConfiguration(run.getCourseCohortId());
        GitProviderPort provider = providers.getProvider(config.providerType());
        WorkspaceRepository platform = provider.getOrCreatePlatformRepository(config, repositoryName);
        String branch = "refactoring-preview-" + run.getPreviewId();
        Snapshot source = commit(provider, config, platform, branch, draft.project(),
                "Refactoring preview " + run.getPreviewId());
        Snapshot tests = commit(provider, config, platform, branch + "-tests", draft.tests(),
                "Refactoring preview tests " + run.getPreviewId());
        return new DraftSnapshots(source, tests);
    }

    private static Snapshot commit(GitProviderPort provider, GitCourseConfig config, WorkspaceRepository platform,
            String branch, java.util.List<ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile> files, String message) {
        CommitResult commit = provider.commitToPlatformRepository(config, platform.id(), branch, files, message);
        RepositorySlug slug = RepositorySlug.of(platform.httpUrl());
        return new Snapshot(slug.owner() + "/" + slug.name(), commit.commitSha());
    }

    /**
     * Both commits of a complete draft.
     * @param source project commit
     * @param tests private tests commit
     */
    public record DraftSnapshots(Snapshot source, Snapshot tests) {
    }

    private GitCourseConfig resolveConfiguration(String cohortId) {
        try {
            return CourseGitConfigResolver.resolve(configs, cohortId)
                    .orElseThrow(() -> new WorkspaceNotConfiguredException("The preview cohort has no Git configuration"));
        } catch (RuntimeException failure) {
            throw new WorkspaceNotConfiguredException("The preview Git configuration could not be resolved", failure);
        }
    }

    /**
     * Immutable snapshot.
     * @param repository private repository slug
     * @param commitSha immutable snapshot commit
     */
    public record Snapshot(String repository, String commitSha) {
    }
}
