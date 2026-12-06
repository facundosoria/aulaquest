package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

/**
 * Thrown when an operation needs the template repository of a challenge that
 * does not have one yet: it is still being created, or its creation failed.
 * The raw 404/500 the provider would answer is replaced by this failure, whose
 * message names the provisioning status, so the caller waits or retries
 * instead of mistaking a missing repository for a missing challenge.
 */
public class ChallengeProvisioningException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Challenge whose repository is not available.
     */
    private final String challengeId;

    /**
     * Provisioning status the challenge had when the operation was refused.
     */
    private final ProvisioningStatus status;

    /**
     * Seconds the caller should wait before trying again, or 0 when waiting is
     * pointless because the provisioning already failed.
     */
    private final int retryAfterSeconds;

    /**
     * Creates the exception.
     * @param challenge the challenge id
     * @param provisioningStatus the provisioning status, PROVISIONING or FAILED
     * @param seconds seconds of {@code Retry-After}, 0 when none applies
     */
    public ChallengeProvisioningException(String challenge, ProvisioningStatus provisioningStatus, int seconds) {
        super(message(challenge, provisioningStatus));
        this.challengeId = challenge;
        this.status = provisioningStatus;
        this.retryAfterSeconds = seconds;
    }

    /**
     * Returns the challenge id.
     * @return the challenge id
     */
    public String getChallengeId() {
        return challengeId;
    }

    /**
     * Returns the provisioning status that refused the operation.
     * @return the status, never null
     */
    public ProvisioningStatus getStatus() {
        return status;
    }

    /**
     * Returns the seconds of the {@code Retry-After} hint.
     * @return the seconds, or 0 when waiting does not help
     */
    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    private static String message(String challengeId, ProvisioningStatus status) {
        if (status == ProvisioningStatus.FAILED) {
            return "The template repository of challenge " + challengeId
                    + " could not be created; retry the provisioning first";
        }
        return "The template repository of challenge " + challengeId
                + " is still being created; try again once it is ready";
    }
}
