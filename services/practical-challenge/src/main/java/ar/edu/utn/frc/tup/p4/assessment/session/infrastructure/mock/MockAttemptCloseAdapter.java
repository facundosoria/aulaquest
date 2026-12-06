package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Mock M8 of the attempt close: the earliest of a close recorded by the dev route
 * (a submit), the real submission of the attempt, and the deadline of M2 once it
 * has passed (an expiry at the deadline). It never writes to the attempt.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
public final class MockAttemptCloseAdapter implements AttemptClosePort {

    /** Closes recorded by hand, by attempt id. */
    private final Map<String, Instant> recorded = new ConcurrentHashMap<>();

    /** Deadline of the attempts (M2). */
    private final AttemptDeadlinePort deadlines;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the adapter.
     * @param deadlinePort deadline of the attempts
     * @param timeSource time source
     */
    public MockAttemptCloseAdapter(AttemptDeadlinePort deadlinePort, Clock timeSource) {
        this.deadlines = deadlinePort;
        this.clock = timeSource;
    }

    @Override
    public Optional<AttemptClose> closeOf(AttemptEntity attempt) {
        return Stream.of(
                        Optional.ofNullable(recorded.get(attempt.getId()))
                                .map(at -> new AttemptClose(at, SessionEndReason.SUBMIT)),
                        Optional.ofNullable(attempt.getSubmissionDatetime())
                                .map(at -> new AttemptClose(at, SessionEndReason.SUBMIT)),
                        deadlines.closeAtOf(attempt).filter(at -> !clock.instant().isBefore(at))
                                .map(at -> new AttemptClose(at, SessionEndReason.EXPIRED)))
                .flatMap(Optional::stream)
                .min((first, second) -> first.closedAt().compareTo(second.closedAt()));
    }

    /**
     * Records that the attempt was submitted now.
     * @param attemptId the attempt
     */
    public void recordSubmitNow(String attemptId) {
        recorded.put(attemptId, clock.instant());
    }
}
