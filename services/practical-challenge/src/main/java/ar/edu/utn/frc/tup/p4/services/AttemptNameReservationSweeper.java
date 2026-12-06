package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Periodically releases attempt repository-name reservations that never got their attempt row.
 *
 * <p>It is the recovery path of a failed attempt opening: without it the reserved name keeps the
 * ordinal busy and every retry answers a conflict. It only deletes reservations older than the
 * grace that still have no committed attempt, so the age filter is what protects an opening in
 * flight. Every pass after startup looks back {@code app.attempts.name-reservation.max-age}; the
 * first pass after startup looks the whole history back, so an orphan created while the service was
 * down is still healed.
 *
 * <p>A misconfigured grace fails the start of the application instead of quietly releasing live
 * names: the same guarantee the attempt wait already has with its own bound.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.attempts.name-reservation", name = "sweep-enabled",
        havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class AttemptNameReservationSweeper {

    /** Lookback of the first pass after startup: the whole practical history of the platform. */
    static final Duration FIRST_PASS_LOOKBACK = Duration.ofDays(36_500);

    /** Orphan reservation recovery. */
    private final AttemptNameReservationRecovery recovery;
    /** Minimum age before a reservation is considered abandoned. */
    private final Duration grace;
    /** How far back every pass after the first one looks. */
    private final Duration maxAge;
    /** Whether the first pass of this instance still owes the full history. */
    private boolean firstPass = true;

    /**
     * Creates the scheduled adapter.
     * @param reservationRecovery recovery service
     * @param orphanGrace minimum age before a reservation is released
     * @param orphanMaxAge how far back every pass after the first one looks
     */
    public AttemptNameReservationSweeper(AttemptNameReservationRecovery reservationRecovery,
            @Value("${app.attempts.name-reservation.orphan-grace:2m}") Duration orphanGrace,
            @Value("${app.attempts.name-reservation.max-age:24h}") Duration orphanMaxAge) {
        recovery = reservationRecovery;
        grace = AttemptNameReservationRecovery.requireSafeGrace(orphanGrace);
        AttemptNameReservationRecovery.requirePositive("app.attempts.name-reservation.max-age", orphanMaxAge);
        maxAge = orphanMaxAge;
    }

    /** Runs one pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.attempts.name-reservation.sweep-ms:60000}",
            initialDelayString = "${app.attempts.name-reservation.sweep-initial-delay-ms:45000}")
    public void releaseOrphans() {
        try {
            recovery.releaseOrphans(grace, firstPass ? FIRST_PASS_LOOKBACK : maxAge);
            firstPass = false;
        } catch (RuntimeException failure) {
            log.warn("ATTEMPT_NAME_RESERVATION_SWEEP_FAILED ({}: {})",
                    failure.getClass().getSimpleName(), failure.getMessage());
        }
    }
}
