package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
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

import java.util.List;
import java.util.UUID;

/**
 * Commits the copy of a teacher re-correction to the platform repository of the attempt cohort organization,
 * on a branch of its own. The student repository is never written: the platform repository is looked
 * up or created, private and without collaborators, by the Git provider, and the commit is made with a
 * token restricted to that one repository.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class RegradeSnapshotStore {

    /** Prefix of the branch that holds one re-correction copy. */
    private static final String BRANCH_PREFIX = "regrade-";

    /** Resolves the Git configuration of the course, the same way the workspace does. */
    private final CourseGitConfigPort courseGitConfigPort;

    /** Git providers by type. */
    private final GitProviderFactory providers;

    /** Name of the platform repository, configured by the deployment. */
    private final String repositoryName;

    /**
     * Creates the store.
     * @param gitConfigPort the course Git configuration port
     * @param gitProviders the Git providers
     * @param platformRepositoryName the platform repository name
     */
    public RegradeSnapshotStore(CourseGitConfigPort gitConfigPort, GitProviderFactory gitProviders,
            @Value("${app.regrade.repository-name:regrades}") String platformRepositoryName) {
        this.courseGitConfigPort = gitConfigPort;
        this.providers = gitProviders;
        this.repositoryName = platformRepositoryName;
    }

    /**
     * Commits the copy to its own branch of the platform repository.
     * @param attempt the attempt the copy re-corrects, which gives the course
     * @param regradeId the re-correction, which names the branch
     * @param files the copy with the suggestions applied
     * @return the platform repository and the commit with the copy
     * @throws WorkspaceNotConfiguredException if the course has no Git configuration
     */
    public RegradeSnapshot publish(AttemptEntity attempt, UUID regradeId, List<SourceFile> files) {
        GitCourseConfig config = CourseGitConfigResolver.resolve(courseGitConfigPort,
                        attempt.getCourseCohortId())
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git configuration of the attempt's cohort is missing"));
        GitProviderPort provider = providers.getProvider(config.providerType());
        WorkspaceRepository platform = provider.getOrCreatePlatformRepository(config, repositoryName);
        List<WorkspaceFile> copy = files.stream()
                .map(file -> new WorkspaceFile(file.getPath(), file.getContent())).toList();
        CommitResult commit = provider.commitToPlatformRepository(config, platform.id(),
                BRANCH_PREFIX + regradeId, copy, "Regrade " + regradeId + " of attempt " + attempt.getId());
        RepositorySlug slug = RepositorySlug.of(platform.httpUrl());
        return new RegradeSnapshot(slug.owner() + "/" + slug.name(), commit.commitSha());
    }
}
