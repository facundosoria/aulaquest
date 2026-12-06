package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


/** Stores private editor snapshots for production sandbox execution. */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
public class BugFixPreviewSnapshotStore {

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
    public BugFixPreviewSnapshotStore(CourseGitConfigPort courseConfigs, GitProviderFactory providerFactory,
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
    public Snapshot publish(BugFixPreviewRun run) {
        return commit(target(run), "bug-fix-preview-" + run.getPreviewId(), run.getFiles(),
                "Bug-fix preview " + run.getPreviewId());
    }

    /**
     * Publishes a complete draft as two private immutable commits: the project
     * with its visible tests, and the private tests under their {@code tests/}
     * wrapper. The saved challenge branches are never touched.
     * @param run immutable execution inputs of a draft preview
     * @return both commits
     */
    public DraftSnapshots publishDraft(BugFixPreviewRun run) {
        Target target = target(run);
        DraftSnapshot draft = DraftSnapshot.of(DraftLayout.forLanguage(run.getLanguage()).orElse(DraftLayout.JAVA),
                run.getFiles());
        List<WorkspaceFile> project = new ArrayList<>(draft.production());
        project.addAll(draft.visibleTests());
        String branch = "bug-fix-preview-" + run.getPreviewId();
        Snapshot source = commit(target, branch, project, "Bug-fix preview " + run.getPreviewId());
        Snapshot tests = commit(target, branch + "-tests", draft.privateTests(),
                "Bug-fix preview tests " + run.getPreviewId());
        return new DraftSnapshots(source, tests);
    }

    private Target target(BugFixPreviewRun run) {
        GitCourseConfig config = resolveConfiguration(run.getCourseCohortId());
        GitProviderPort provider = providers.getProvider(config.providerType());
        return new Target(config, provider, provider.getOrCreatePlatformRepository(config, repositoryName));
    }

    private static Snapshot commit(Target target, String branch, List<WorkspaceFile> files, String message) {
        CommitResult commit = target.provider().commitToPlatformRepository(target.config(), target.repository().id(),
                branch, files, message);
        RepositorySlug slug = RepositorySlug.of(target.repository().httpUrl());
        return new Snapshot(slug.owner() + "/" + slug.name(), commit.commitSha());
    }

    /**
     * Resolved Git destination of a snapshot.
     * @param config course Git configuration
     * @param provider Git provider adapter
     * @param repository private platform repository
     */
    private record Target(GitCourseConfig config, GitProviderPort provider, WorkspaceRepository repository) { }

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
    public record Snapshot(String repository, String commitSha) { }

    /**
     * Immutable commits of a complete draft.
     * @param source project and visible tests
     * @param tests private tests and grading configuration
     */
    public record DraftSnapshots(Snapshot source, Snapshot tests) { }

}
