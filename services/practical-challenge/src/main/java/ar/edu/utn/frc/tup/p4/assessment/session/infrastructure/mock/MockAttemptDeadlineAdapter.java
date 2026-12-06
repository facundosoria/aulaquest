package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mock M2 of the attempt deadline (T03): the creation time plus
 * {@code app.assessment.mock.attempt-duration}, used when Motor sent no deadline
 * (see {@code RecordedAttemptDeadlineAdapter}). A deadline can be moved per
 * attempt, which the dev-only endpoint uses to demonstrate an expired attempt.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
public final class MockAttemptDeadlineAdapter implements AttemptDeadlinePort {

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Deadlines moved by hand, by attempt id. */
    private final Map<String, Instant> overrides = new ConcurrentHashMap<>();

    /**
     * Creates the adapter.
     * @param assessmentProperties module configuration
     */
    public MockAttemptDeadlineAdapter(AssessmentProperties assessmentProperties) {
        this.properties = assessmentProperties;
    }

    @Override
    public Optional<Instant> deadlineOf(AttemptEntity attempt) {
        return Optional.of(overrides.getOrDefault(attempt.getId(),
                attempt.getCreationDatetime().plus(properties.mock().attemptDuration())));
    }

    /**
     * Gives the deadline moved by hand for one attempt, if any.
     * @param attemptId the attempt
     * @return the moved deadline, or empty when it was never moved
     */
    public Optional<Instant> overrideOf(String attemptId) {
        return Optional.ofNullable(overrides.get(attemptId));
    }

    /**
     * Moves the deadline of one attempt.
     * @param attemptId the attempt
     * @param deadline the new deadline
     */
    public void override(String attemptId, Instant deadline) {
        overrides.put(attemptId, deadline);
    }
}
