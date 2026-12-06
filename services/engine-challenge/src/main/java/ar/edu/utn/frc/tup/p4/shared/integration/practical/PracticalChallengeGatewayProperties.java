package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Gateway settings for practical attempt provisioning in Tema 05.
 *
 * @param attemptCreationPath Tema 05 attempt creation route
 * @param attemptProvisioningStatusPath Tema 05 attempt status route
 * @param attemptActivationPath Tema 05 idempotent activation route
 * @param attemptAbortPath Tema 05 idempotent technical-abort route
 * @param serviceId Tema 05 service audience
 * @param scope authorization scope for attempt creation and challenge copy
 * @param challengeCopyPath Tema 05 M2M challenge-copy route
 * @param copyScope authorization scope of the challenge copy, distinct from the read scope
 */
@ConfigurationProperties(prefix = "app.practical-challenge")
@SuppressWarnings("PMD.CommentSize")
public record PracticalChallengeGatewayProperties(
        String attemptCreationPath,
        String attemptProvisioningStatusPath,
        String attemptActivationPath,
        String attemptAbortPath,
        String serviceId,
        String scope,
        String challengeCopyPath,
        String copyScope) {

    /** Binds the canonical record constructor when compatibility constructors also exist. */
    @ConstructorBinding
    public PracticalChallengeGatewayProperties {
    }

    /** Creates the settings without the additive activation and copy routes. */
    public PracticalChallengeGatewayProperties(
            String creationPath, String provisioningStatusPath, String targetServiceId, String targetScope) {
        this(creationPath, provisioningStatusPath, null, null, targetServiceId, targetScope, null, null);
    }

    /** Creates the settings with activation routes but without the copy route. */
    public PracticalChallengeGatewayProperties(
            String creationPath, String provisioningStatusPath, String activationPath, String abortPath,
            String targetServiceId, String targetScope) {
        this(creationPath, provisioningStatusPath, activationPath, abortPath, targetServiceId, targetScope, null, null);
    }
}
