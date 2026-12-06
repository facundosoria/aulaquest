package ar.edu.utn.frc.tup.p4.motor;

import lombok.NoArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Default adapter of {@link MotorAuthoringContextPort}: answers empty.
 *
 * <p>The import of a challenge from Motor only exists against a reachable
 * Motor, so with this adapter the import fails with the same unavailable
 * answer as an outage. Active unless {@code app.motor.verification.mode}
 * says otherwise, mirroring {@code NoopMotorAuthoringVerifier}.
 */
@Component
@ConditionalOnProperty(prefix = "app.motor.verification", name = "mode", havingValue = "noop", matchIfMissing = true)
@NoArgsConstructor
public class NoopMotorAuthoringContext implements MotorAuthoringContextPort {

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<MotorAuthoringContextResponse> fetch(String challengeId, UUID organizationId) {
        return Optional.empty();
    }
}
