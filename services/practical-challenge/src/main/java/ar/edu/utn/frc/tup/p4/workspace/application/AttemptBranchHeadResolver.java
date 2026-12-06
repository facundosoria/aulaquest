package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Reads the head commit of the delivery branch ({@code main}) of an attempt straight from the Git
 * provider, never from the cached {@code head_sha}: the freeze of an attempt that was not
 * submitted (SES-015) takes the delivery from what the provider holds at that moment. It is a
 * read only use case that takes no lock and writes nothing; the provider call runs outside any
 * database transaction.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptBranchHeadResolver {

    /** Delivery branch of an attempt repository. */
    private static final String DELIVERY_BRANCH = "main";

    /** Only the newest commit is needed. */
    private static final int HEAD_ONLY = 1;

    /** Attempt repository. */
    private final AttemptJpaRepository attempts;

    /** Per-course Git configuration. */
    private final CourseGitConfigPort courseConfigs;

    /** Resolves the provider adapter of a course. */
    private final GitProviderFactory providers;

    /** Retry policy of the provider calls. */
    private final WorkspaceRetryPolicy retryPolicy;

    /**
     * Creates the resolver.
     * @param attemptRepository attempt repository
     * @param courseConfigPort per-course Git configuration
     * @param providerFactory resolves the provider adapter of a course
     * @param workspaceRetryPolicy retry policy of the provider calls
     */
    public AttemptBranchHeadResolver(AttemptJpaRepository attemptRepository, CourseGitConfigPort courseConfigPort,
            GitProviderFactory providerFactory, WorkspaceRetryPolicy workspaceRetryPolicy) {
        this.attempts = attemptRepository;
        this.courseConfigs = courseConfigPort;
        this.providers = providerFactory;
        this.retryPolicy = workspaceRetryPolicy;
    }

    /**
     * Resolves the head of the delivery branch of an attempt.
     * @param attemptId the attempt
     * @return the sha of the newest commit of {@code main}, or empty when the branch has no commit
     * @throws AttemptNotFoundException when the attempt does not exist
     * @throws WorkspaceNotConfiguredException when the Git workspace of its cohort is not configured
     */
    public Optional<String> resolveHead(String attemptId) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        GitCourseConfig courseConfig = CourseGitConfigResolver.resolve(courseConfigs,
                attempt.getCourseCohortId())
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of attempt " + attemptId + " is not configured"));
        GitProviderPort provider = providers.getProvider(courseConfig.providerType());
        List<CommitSummary> history = retryPolicy.execute(() -> provider.getCommitHistory(courseConfig,
                attempt.getRepositoryUrl(), DELIVERY_BRANCH, HEAD_ONLY));
        return history.stream().findFirst().map(CommitSummary::sha);
    }
}
