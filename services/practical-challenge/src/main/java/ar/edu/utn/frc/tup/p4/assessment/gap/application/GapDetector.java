package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;

/**
 * Pure gap rules of ING-006, without I/O. A missing seq range is a gap, never a chain break
 * (CON-108); a silence is a gap once three heartbeat intervals pass without a signal, the same
 * offline threshold SES-008 uses (CON-204).
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GapDetector {

    /** Heartbeat intervals without a signal before the silence is a gap (CON-204). */
    private static final int MISSED_INTERVALS = 3;

    /** First seq of a client stream (CON-001). */
    private static final long FIRST_SEQ = 1L;

    /**
     * Finds the contiguous seq ranges missing from a stream.
     *
     * @param sortedSeqs received client seqs, strictly ascending
     * @param head highest seq the session is known to have reached; seqs above the last received
     *             one and up to it are missing too
     * @return the missing ranges in ascending order, empty when the stream is complete
     * @throws IllegalArgumentException when the seqs are not strictly ascending
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public List<SeqRange> missingRanges(List<Long> sortedSeqs, long head) {
        List<SeqRange> missing = new ArrayList<>();
        long expected = FIRST_SEQ;
        long previous = 0;
        for (long seq : sortedSeqs) {
            if (seq <= previous) {
                throw new IllegalArgumentException("Client seqs must be strictly ascending");
            }
            if (seq > expected) {
                missing.add(new SeqRange(expected, seq - 1));
            }
            expected = seq + 1;
            previous = seq;
        }
        if (head >= expected) {
            missing.add(new SeqRange(expected, head));
        }
        return missing;
    }

    /**
     * Finds an unexplained heartbeat silence.
     *
     * @param lastSignalAt last signal of the app, or null when it never signalled
     * @param now the current moment
     * @param heartbeatInterval heartbeat interval agreed with the app
     * @return the silence from the last signal up to now, when it reached three intervals
     */
    public Optional<SilenceInterval> silence(Instant lastSignalAt, Instant now, Duration heartbeatInterval) {
        if (lastSignalAt == null
                || now.isBefore(lastSignalAt.plus(heartbeatInterval.multipliedBy(MISSED_INTERVALS)))) {
            return Optional.empty();
        }
        return Optional.of(new SilenceInterval(lastSignalAt, now));
    }
}
