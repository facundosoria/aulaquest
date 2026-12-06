package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;

import org.springframework.stereotype.Component;

/**
 * Refuses every operation that needs the template repository of a challenge
 * that does not have one yet: it is still being created or its creation failed. The refusal happens before
 * anything is read or written, so a challenge that is still being provisioned
 * never produces a partial commit, a confusing 404 or a raw provider 500.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeProvisioningGuard {

    /** Configuration, source of the {@code Retry-After} hint. */
    private final ChallengeProvisioningProperties properties;

    /**
     * Creates the guard.
     * @param provisioningProperties the provisioning configuration
     */
    public ChallengeProvisioningGuard(ChallengeProvisioningProperties provisioningProperties) {
        this.properties = provisioningProperties;
    }

    /**
     * Creates a guard with the default configuration, for collaborators that
     * were built without Spring: it refuses the same rows and answers the
     * default {@code Retry-After} hint.
     * @return a guard with the default configuration
     */
    public static ChallengeProvisioningGuard withDefaultHint() {
        return new ChallengeProvisioningGuard(new ChallengeProvisioningProperties());
    }

    /**
     * Requires the template repository of a challenge to exist: a row without a
     * repository is refused, because there is nothing to read or write.
     * @param challenge the challenge about to be read or written
     * @throws ChallengeProvisioningException when the repository is being created or failed
     */
    public void requireReady(PracticalChallengeEntity challenge) {
        if (challenge.isReady()) {
            return;
        }
        throw refusal(challenge);
    }

    /**
     * Builds the refusal for a challenge whose repository is not available.
     * @param challenge the challenge that is not READY
     * @return the exception to throw
     */
    public ChallengeProvisioningException refusal(PracticalChallengeEntity challenge) {
        ProvisioningStatus status = challenge.getProvisioningStatus();
        int retryAfter = status == ProvisioningStatus.PROVISIONING
                ? Math.max(1, properties.getRetryAfterSeconds()) : 0;
        return new ChallengeProvisioningException(challenge.getId(), status, retryAfter);
    }
}
