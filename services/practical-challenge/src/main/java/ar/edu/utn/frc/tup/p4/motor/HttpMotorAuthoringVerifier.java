package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Best-effort verification of complete challenge payloads using the same
 * authenticated Gateway context read as the Motor hand-off. A mismatch or
 * unavailable context is logged without aborting complete-payload creation.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.motor.verification", name = "mode", havingValue = "http")
public class HttpMotorAuthoringVerifier implements MotorAuthoringVerificationPort {

    /** Shared Gateway authoring-context boundary. */
    private final MotorAuthoringContextPort contexts;

    /**
     * Creates a verifier without a separate HTTP client or authentication path.
     * @param authoringContexts authenticated Gateway context reader
     */
    public HttpMotorAuthoringVerifier(MotorAuthoringContextPort authoringContexts) {
        this.contexts = authoringContexts;
    }

    /** {@inheritDoc} */
    @Override
    public void verify(String challengeId, UUID organizationId, String title, Difficulty difficulty) {
        try {
            contexts.fetch(challengeId, organizationId).ifPresentOrElse(context -> {
                if (!Objects.equals(title, context.getTitle()) || difficulty != context.getDifficulty()) {
                    log.warn("Authoring drift detected for challenge {}: metadata differs from Motor", challengeId);
                }
            }, () -> log.warn("Motor answered no authoring context for challenge {}; verification skipped", challengeId));
        } catch (RuntimeException failure) {
            log.warn("Could not verify challenge {} through the Gateway: {}",
                    challengeId, failure.getClass().getSimpleName());
        }
    }
}
