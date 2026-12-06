package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import lombok.NoArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Default adapter of {@link MotorAuthoringVerificationPort}: does nothing.
 * This is a new integration against a service (Motor) that may not be
 * reachable yet in every environment, so the default has to be permissive:
 * local runs and the existing test suite must not break just because this
 * verification exists. Active unless {@code app.motor.verification.mode}
 * says otherwise.
 */
@Component
@ConditionalOnProperty(prefix = "app.motor.verification", name = "mode", havingValue = "noop", matchIfMissing = true)
@NoArgsConstructor
public class NoopMotorAuthoringVerifier implements MotorAuthoringVerificationPort {

    /**
     * {@inheritDoc}
     */
    @Override
    public void verify(String challengeId, UUID organizationId, String title, Difficulty difficulty) {
        // Intentionally does nothing: see the class Javadoc.
    }
}
