package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Read side of the attempt close (CON-301): a submitted attempt is closed by {@code SUBMIT}
 * at its stored submission instant, and an attempt without a submission is closed by
 * {@code EXPIRED} once its deadline has passed. The write side (the freeze, SES-015, is in
 * {@code DeadlineFreezeService}; an attempt it froze closes as {@code EXPIRED} at the
 * deadline, never later than its freeze, and not as a {@code SUBMIT}; the deadline
 * job that records the close) belongs to HU-25 and HU-26, and the deadline itself to T03;
 * this adapter never writes to the attempt.
 *
 * <p>A present submission short-circuits before the deadline port on purpose: CON-301 makes
 * the submit the close of the attempt and does not order a submit against the deadline, so
 * a submitted attempt stays resolvable even while T03 is missing. The expiry path delegates
 * to {@link AttemptDeadlinePort}; an attempt without a deadline is unlimited and is never
 * reported closed by expiry.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false",
        matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public final class AttemptCloseAdapter implements AttemptClosePort {

    /** Deadline of the attempts (T03). */
    private final AttemptDeadlinePort deadlines;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the adapter.
     * @param deadlinePort deadline of the attempts
     * @param timeSource time source
     */
    public AttemptCloseAdapter(AttemptDeadlinePort deadlinePort, Clock timeSource) {
        this.deadlines = deadlinePort;
        this.clock = timeSource;
    }

    @Override
    public Optional<AttemptClose> closeOf(AttemptEntity attempt) {
        Instant submittedAt = attempt.getSubmissionDatetime();
        if (submittedAt != null && attempt.isFrozenByDeadline()) {
            Instant closedAt = deadlines.closeAtOf(attempt)
                    .map(deadline -> deadline.isBefore(submittedAt) ? deadline : submittedAt)
                    .orElse(submittedAt);
            return Optional.of(new AttemptClose(closedAt, SessionEndReason.EXPIRED));
        }
        if (submittedAt != null) {
            return Optional.of(new AttemptClose(submittedAt, SessionEndReason.SUBMIT));
        }
        return deadlines.closeAtOf(attempt)
                .filter(deadline -> !clock.instant().isBefore(deadline))
                .map(deadline -> new AttemptClose(deadline, SessionEndReason.EXPIRED));
    }
}
