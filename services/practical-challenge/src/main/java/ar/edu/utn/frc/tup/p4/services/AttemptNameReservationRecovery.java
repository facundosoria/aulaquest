package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.repositories.RepositoryNameReservationJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Releases attempt repository-name reservations whose attempt row never materialized.
 *
 * <p>The name is reserved in one transaction and the attempt row is written in another, so any
 * failure between them leaves the name taken with no owner: every later attempt of the same
 * student gets the same ordinal and the creation answers a conflict that never resolves.
 *
 * <p>The age of the reservation is the only bound that separates an abandoned reservation from an
 * opening that committed its name and has not inserted its attempt row yet: the same-statement
 * check against {@code attempts} only sees committed rows, never one still being written. The
 * grace is therefore the guard of an opening in flight, and a grace below
 * {@link #MINIMUM_GRACE} is rejected instead of configured, because a short value would turn this
 * pass into "release the names of openings in flight".
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptNameReservationRecovery {

    /**
     * Lowest grace accepted: well above the time the attempt insert can take, including a long wait
     * on the challenge row lock, a GC stall or a database hiccup between the two transactions.
     */
    public static final Duration MINIMUM_GRACE = Duration.ofSeconds(30);

    /** Durable reservations shared by templates and attempts. */
    private final RepositoryNameReservationJpaRepository reservations;
    /** Shared time source. */
    private final Clock clock;

    /**
     * Releases the orphan attempt reservations inside the window.
     * @param grace minimum age before a reservation is considered abandoned, at least
     *     {@link #MINIMUM_GRACE}
     * @param maxAge how far back the pass looks; older reservations are left for a manual follow-up
     * @return number of released reservations
     */
    @Transactional
    public int releaseOrphans(Duration grace, Duration maxAge) {
        requireSafeGrace(grace);
        requirePositive("The reservation max age", maxAge);
        Instant cutoff = clock.instant().minus(grace);
        Instant floor = cutoff.minus(maxAge);
        int released = reservations.deleteOrphanAttemptReservations(cutoff, floor);
        if (released > 0) {
            log.info("ATTEMPT_NAME_RESERVATIONS_RELEASED released={} cutoff={} floor={}", released, cutoff, floor);
        }
        return released;
    }

    /**
     * Validates the grace that protects an opening in flight.
     * @param grace configured grace
     * @return the same grace, when it is safe
     * @throws IllegalArgumentException when it is missing or below {@link #MINIMUM_GRACE}
     */
    static Duration requireSafeGrace(Duration grace) {
        if (grace == null || grace.compareTo(MINIMUM_GRACE) < 0) {
            throw new IllegalArgumentException("The reservation grace must be at least " + MINIMUM_GRACE
                    + " so an attempt opening in flight is never released");
        }
        return grace;
    }

    /**
     * Validates a duration that must be positive.
     * @param name the bound being validated, used in the message
     * @param value configured duration
     * @throws IllegalArgumentException when it is missing, zero or negative
     */
    static void requirePositive(String name, Duration value) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
