package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionReviewBudget;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

/** Frozen submission diff use case; read-only, same guards as files. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptSubmissionDiffQueryService {
    /** Full Git commit sha, the only form accepted as a diff base or head. */
    private static final String COMMIT_SHA_PATTERN = "[0-9a-fA-F]{40}";
    /** Copies authorized context in a short read transaction. */
    private final AttemptSubmissionContextQuery contextQuery;
    /** Configured provider adapters reused for submission reads. */
    private final GitProviderFactory providers;
    /** Typed workspace settings including bounded submission review limits. */
    private final WorkspaceGitProperties properties;
    /** Existing bounded provider retry policy. */
    private final WorkspaceRetryPolicy retry;

    /**
     * Reads the allowed changes between the base and the submission.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param ms whether the caller is a microservice
     * @return the authorized diff result
     */
    public Diff diff(String attemptId, String callerId, boolean student, boolean ms) {
        return diffOf(contextQuery.read(attemptId, callerId, student, ms));
    }

    /**
     * Reads the allowed changes for a review session. The public review route has no gateway
     * organization headers, so the teaching assignment is checked from the review token instead of
     * the request-scoped tenant guard.
     * @param attemptId the attempt of the review session
     * @param teacherId the teacher of the review session
     * @return the authorized diff result
     */
    public Diff diffForReview(String attemptId, String teacherId) {
        return diffOf(contextQuery.readForReview(attemptId, teacherId));
    }

    private Diff diffOf(AttemptSubmissionContextQuery.Context context) {
        if (context.metadata().submittedAt() == null || context.metadata().submittedSha() == null) {
            throw new RepositoryConflictException("The attempt has no frozen submission");
        }
        if (!context.metadata().submittedSha().matches(COMMIT_SHA_PATTERN)) {
            throw new RepositoryConflictException("The frozen submission reference is invalid");
        }
        if (context.baseSha() == null || !context.baseSha().matches(COMMIT_SHA_PATTERN)) {
            throw new RepositoryConflictException("The attempt has no verified starting commit");
        }
        if (context.config() == null) {
            throw new WorkspaceNotConfiguredException("The frozen submission is unavailable for file review");
        }
        String baseSha = context.baseSha();
        String submittedSha = context.metadata().submittedSha();
        if (baseSha.equalsIgnoreCase(submittedSha)) {
            return new Diff(context.metadata().attemptId(), baseSha, submittedSha, false, List.of());
        }
        try {
            var provider = providers.getProvider(context.config().providerType());
            SubmissionDiff diff = retry.execute(() -> provider.compareSubmission(context.config(),
                    context.repositoryUrl(), baseSha, submittedSha));
            String root = EditorRootPath.resolve(properties);
            List<SubmissionFileChange> safe = diff.files().stream()
                    .filter(file -> AttemptSubmissionQueryService.safePath(root, file.path())
                            && (file.previousPath() == null
                                || AttemptSubmissionQueryService.safePath(root, file.previousPath())))
                    .toList();
            var budget = new SubmissionReviewBudget(properties.getSubmissionMaxFiles(),
                    properties.getSubmissionMaxFileBytes(), properties.getSubmissionMaxTotalBytes());
            // A missing patch consumes one file slot but zero bytes.
            safe.forEach(file -> budget.accept(file.patch() == null ? "" : file.patch()));
            return new Diff(context.metadata().attemptId(), baseSha, submittedSha, diff.truncated(), safe);
        } catch (WorkspaceException failure) {
            throw AttemptSubmissionQueryService.safeFailure(failure);
        }
    }

    /**
     * Allowed changes between the verified base and the submission.
     * @param attemptId the authorized attempt identifier
     * @param baseSha the verified starting commit
     * @param submittedSha the immutable submission commit
     * @param truncated whether GitHub stopped listing files at its cap
     * @param files the allowed changed files
     */
    public record Diff(String attemptId, String baseSha, String submittedSha, boolean truncated,
            List<SubmissionFileChange> files) {
    }
}
