package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionReviewBudget;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

/** Independent read use case; no locks, writes, provisioning or evaluation. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptSubmissionQueryService {
    /** Copies authorized context in a short read transaction. */
    private final AttemptSubmissionContextQuery contextQuery;
    /** Configured provider adapters reused for submission reads. */
    private final GitProviderFactory providers;
    /** Typed workspace settings including bounded submission review limits. */
    private final WorkspaceGitProperties properties;
    /** Existing bounded provider retry policy. */
    private final WorkspaceRetryPolicy retry;

    /**
     * Reads frozen submission metadata without contacting Git.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param ms whether the authenticated caller is a microservice
     * @return the authorized read result
     */
    public AttemptSubmissionResponse metadata(String attemptId, String callerId, boolean student, boolean ms) {
        return contextQuery.read(attemptId, callerId, student, ms).metadata();
    }

    /**
     * Reads metadata for a public review exchange.
     * The signed ticket binds the teacher, so no request organization is needed.
     * @param attemptId the attempt
     * @param teacherId the teacher of the review session
     * @return the submission metadata
     */
    public AttemptSubmissionResponse metadataForReview(String attemptId, String teacherId) {
        return contextQuery.readForReview(attemptId, teacherId).metadata();
    }

    /**
     * Reads only authorized textual files from the immutable submission commit.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param ms whether the authenticated caller is a microservice
     * @return the authorized read result
     */
    public Files files(String attemptId, String callerId, boolean student, boolean ms) {
        return readFiles(contextQuery.read(attemptId, callerId, student, ms));
    }

    /**
     * Reads the bounded, secret-excluding snapshot for a review session. The public review route
     * has no gateway organization headers, so the teaching assignment is checked from the review
     * token instead of the request-scoped tenant guard.
     * @param attemptId the attempt of the review session
     * @param teacherId the teacher of the review session
     * @return the authorized read result
     */
    public Files filesForReview(String attemptId, String teacherId) {
        return readFiles(contextQuery.readForReview(attemptId, teacherId));
    }

    /**
     * Reads the same bounded, secret-excluding snapshot for the evaluator.
     * Internal background use only: no end-user caller is authorized here.
     * @param attemptId attempt being graded
     * @return allowed files of the frozen commit
     */
    public Files filesForEvaluation(String attemptId) {
        return readFiles(contextQuery.readForEvaluation(attemptId));
    }

    private Files readFiles(AttemptSubmissionContextQuery.Context context) {
        if (context.metadata().submittedAt() == null || context.metadata().submittedSha() == null) {
            throw new RepositoryConflictException("The attempt has no frozen submission");
        }
        if (!context.metadata().submittedSha().matches("[0-9a-fA-F]{40}")) {
            throw new RepositoryConflictException("The frozen submission reference is invalid");
        }
        if (context.config() == null) {
            throw new WorkspaceNotConfiguredException("The frozen submission is unavailable for file review");
        }
        try {
            var provider = providers.getProvider(context.config().providerType());
            List<WorkspaceFile> files = retry.execute(() -> provider.getSubmissionFiles(context.config(),
                    context.repositoryUrl(), context.metadata().submittedSha()));
            String root = EditorRootPath.resolve(properties);
            List<WorkspaceFile> safe = files.stream().filter(file -> safePath(root, file.path()))
                    .filter(file -> file.content() != null && file.content().indexOf('\0') < 0
                            && file.content().indexOf('\uFFFD') < 0).toList();
            var budget = new SubmissionReviewBudget(properties.getSubmissionMaxFiles(),
                    properties.getSubmissionMaxFileBytes(), properties.getSubmissionMaxTotalBytes());
            safe.forEach(file -> budget.accept(file.content()));
            return new Files(context.metadata().attemptId(), context.metadata().submittedSha(), safe);
        } catch (WorkspaceException failure) {
            throw safeFailure(failure);
        }
    }

    static WorkspaceException safeFailure(WorkspaceException failure) {
        if (failure instanceof SubmissionReviewTooLargeException) {
            return failure;
        }
        if (failure instanceof ProviderNotFoundException) {
            return new RepositoryConflictException("The frozen submission is no longer available", failure);
        }
        if (failure instanceof ProviderClientException) {
            return new ProviderClientException("The provider rejected the frozen submission read", failure);
        }
        if (failure instanceof WorkspaceNotConfiguredException) {
            return new WorkspaceNotConfiguredException("The frozen submission reader is not configured", failure);
        }
        return new ProviderTransientException("The frozen submission files could not be loaded", failure);
    }

    /**
     * Tells whether a reviewer may see a path under the configured root.
     * @param path the repository-relative file path
     * @return whether the configured policy allows this path
     */
    public boolean isSafePath(String path) {
        return safePath(EditorRootPath.resolve(properties), path);
    }

    /**
     * Checks a path against the editor root and protected-file exclusions.
     * @param root the configured editor root
     * @param path the repository-relative file path
     * @return whether this path is allowed
     */
    public static boolean safePath(String root, String path) {
        if (path == null || path.startsWith("/") || path.startsWith("\\") || path.contains(":")) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        for (String segment : normalized.split("/", -1)) {
            String lower = segment.toLowerCase(java.util.Locale.ROOT);
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)
                    || "test".equals(lower) || "tests".equals(lower) || "grading.yml".equals(lower)
                    || lower.startsWith(".") || lower.endsWith(".pem") || lower.endsWith(".key")
                    || lower.contains("secret") || lower.contains("credential")) {
                return false;
            }
        }
        return EditorRootPath.isInside(root, normalized);
    }

    public record Files(String attemptId, String submittedSha, List<WorkspaceFile> files) {
    }
}
