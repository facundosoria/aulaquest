package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.util.List;

/**
 * Translates the stable failure code a background provisioning left on an
 * attempt back into the exception the synchronous start always threw for the
 * same cause, so a caller that waited for the outcome of {@code POST /attempts}
 * is answered with the same status and problem as before the generation moved
 * to the background. It is the inverse of {@link ProvisioningFailure}. The
 * messages are fixed: the provider detail was logged by the job and is never
 * returned.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StartFailures {

    /** Seconds a rate limited caller is told to wait; the original hint is not stored on the row. */
    private static final long RATE_LIMIT_RETRY_AFTER_SECONDS = 5L;

    private StartFailures() {
    }

    /**
     * Builds the exception of a failed provisioning.
     * @param errorCode the stored {@code provisioning_error_code}, may be null
     * @return the exception to throw; an unknown or missing code is an unexpected error (500)
     */
    public static RuntimeException of(String errorCode) {
        return of(errorCode, List.of());
    }

    /**
     * Builds the exception of a failed provisioning with the stored field detail.
     * @param errorCode the stored {@code provisioning_error_code}, may be null
     * @param fields the stored names of the facts that changed, never null
     * @return the exception to throw; an unknown or missing code is an unexpected error (500)
     */
    public static RuntimeException of(String errorCode, List<String> fields) {
        String message = "The student workspace could not be prepared";
        if (PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED.code().equals(errorCode)) {
            return new ProviderAuthException(message);
        }
        if (PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED.code().equals(errorCode)) {
            return new ProviderRateLimitException(message, RATE_LIMIT_RETRY_AFTER_SECONDS);
        }
        if (PracticalErrorCode.SERVICE_UNAVAILABLE.code().equals(errorCode)) {
            return new ProviderTransientException(message);
        }
        if (PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT.code().equals(errorCode)) {
            return new RepositoryConflictException(message);
        }
        if (PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED.code().equals(errorCode)) {
            String detail = fields.isEmpty() ? "" : ": " + String.join(", ", fields);
            return new AttemptContextChangedException(
                    "The challenge changed during attempt preparation" + detail, fields);
        }
        if (PracticalErrorCode.BAD_GATEWAY.code().equals(errorCode)) {
            return new ProviderClientException(message);
        }
        if (PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY.code().equals(errorCode)) {
            return new ChallengeTemplateNotReadyException(message);
        }
        if (PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED.code().equals(errorCode)) {
            return new WorkspaceNotConfiguredException(message);
        }
        return new IllegalStateException(message + " (" + errorCode + ")");
    }
}
