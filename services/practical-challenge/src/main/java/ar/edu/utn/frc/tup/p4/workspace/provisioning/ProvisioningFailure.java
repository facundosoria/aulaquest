package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Classification of a failure of the background provisioning of a template
 * repository. The code is one of the existing {@link PracticalErrorCode} values,
 * the same ones the synchronous endpoints answer with for the same provider
 * failure, so the stored {@code provisioning_error_code} needs no registry of
 * its own.
 *
 * @param code the stable error code stored on the challenge
 * @param retryable whether trying again may succeed without anyone changing anything
 * @param retryAfterSeconds the provider hint of how long to wait, 0 when it gave none
 * @param fields the bounded names of the facts that changed in a context conflict, else empty
 */
@SuppressWarnings("PMD.CommentSize")
public record ProvisioningFailure(PracticalErrorCode code, boolean retryable, long retryAfterSeconds,
        List<String> fields) {

    /**
     * Codes whose cause is expected to go away on its own: a rejected credential
     * that may be rotated, a rate limit, a provider outage, or a race with a
     * concurrent creation.
     */
    private static final Set<PracticalErrorCode> RETRYABLE = EnumSet.of(
            PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED,
            PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED,
            PracticalErrorCode.SERVICE_UNAVAILABLE,
            PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT);

    /**
     * Classifies a failure of a provisioning attempt. A repository the provider
     * cannot find right after generating it is a readiness lag, so it counts as
     * unavailable; every other rejection of the provider is permanent.
     * @param failure what the provisioning step threw
     * @return the code to store and whether a retry may help
     */
    public static ProvisioningFailure of(RuntimeException failure) {
        if (failure instanceof ProviderRateLimitException rateLimit) {
            return new ProvisioningFailure(PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED, true,
                    Math.max(0L, rateLimit.getRetryAfterSeconds()));
        }
        PracticalErrorCode code = codeOf(failure);
        List<String> fields = failure instanceof AttemptContextChangedException changed
                ? changed.getFields() : List.of();
        return new ProvisioningFailure(code, RETRYABLE.contains(code), 0L, fields);
    }

    /**
     * Tells whether a stored code is one a retry may fix, so the status payload
     * can mark the failure as retryable.
     * @param code the stored {@code provisioning_error_code}, may be null
     * @return {@code true} for the credential, rate limit, outage and race codes
     */
    public static boolean isRetryable(String code) {
        return code != null && RETRYABLE.stream().anyMatch(retryable -> retryable.code().equals(code));
    }

    private static PracticalErrorCode codeOf(RuntimeException failure) {
        if (failure instanceof AttemptProvisioningJob.PreparationExpiredException) {
            return PracticalErrorCode.PRACTICAL_PREPARATION_TIMEOUT;
        }
        if (failure instanceof ProviderAuthException) {
            return PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED;
        }
        if (failure instanceof ProviderTransientException || failure instanceof ProviderNotFoundException) {
            return PracticalErrorCode.SERVICE_UNAVAILABLE;
        }
        if (failure instanceof RepositoryConflictException) {
            return PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT;
        }
        if (failure instanceof AttemptContextChangedException) {
            // The prepared snapshot is obsolete: retrying the same job can never match the challenge again.
            return PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED;
        }
        if (failure instanceof ProviderClientException) {
            return PracticalErrorCode.BAD_GATEWAY;
        }
        if (failure instanceof ChallengeTemplateNotReadyException) {
            return PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY;
        }
        if (failure instanceof HiddenTestRelocationConflictException) {
            return PracticalErrorCode.PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT;
        }
        if (failure instanceof WorkspaceNotConfiguredException) {
            return PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED;
        }
        return PracticalErrorCode.INTERNAL_ERROR;
    }

    /**
     * Creates a classified failure without field detail.
     * @param nextCode stable code
     * @param mayRetry whether a retry may succeed
     * @param hintSeconds provider hint, 0 when none
     */
    public ProvisioningFailure(PracticalErrorCode nextCode, boolean mayRetry, long hintSeconds) {
        this(nextCode, mayRetry, hintSeconds, List.of());
    }
}
