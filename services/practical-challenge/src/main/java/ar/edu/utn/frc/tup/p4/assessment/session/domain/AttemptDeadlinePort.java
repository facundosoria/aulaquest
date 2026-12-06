package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.time.Instant;
import java.util.Optional;

/**
 * Gives the deadline of an attempt. Motor (T03) owns it and may send it
 * when it opens the attempt; {@code RecordedAttemptDeadlineAdapter} reads
 * it and falls back to the mocked deadline (M2) in the dev profile while
 * Motor does not send it. An attempt without a deadline is unlimited
 * (Motor HU39): an empty answer means nothing closes the attempt by
 * expiry, and every consumer treats it as still open.
 */
public interface AttemptDeadlinePort {

    /**
     * Resolves the deadline of an attempt.
     * @param attempt the attempt
     * @return the instant after which the attempt is no longer in progress,
     *         or empty when the attempt has no deadline and is unlimited
     */
    Optional<Instant> deadlineOf(AttemptEntity attempt);

    /**
     * Resolves the instant the attempt stops accepting work: its late
     * close when it accepts a late delivery ({@code MARK_LATE}), otherwise
     * its deadline. The deadline itself stays the academic one.
     * @param attempt the attempt
     * @return the effective close, or empty when the attempt is unlimited
     */
    default Optional<Instant> closeAtOf(AttemptEntity attempt) {
        if (attempt.getLateCloseAt() != null) {
            return Optional.of(attempt.getLateCloseAt());
        }
        return deadlineOf(attempt);
    }
}
