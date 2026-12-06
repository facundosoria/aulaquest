package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import java.time.Duration;
import java.util.Set;

/**
 * The session settings of the assessment module with their defaults, for tests that
 * build {@link AssessmentProperties} by hand.
 */
public final class SessionPropertiesFixture {

    private SessionPropertiesFixture() {
    }

    /**
     * Gives the default session settings.
     * @return token ttl 30 minutes, flush grace 10 minutes, major 1, ten requests a minute
     */
    public static AssessmentProperties.Session defaults() {
        return new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 20,
                Duration.ofMinutes(2), Set.of(1),
                new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X-Forwarded-For"));
    }
}
