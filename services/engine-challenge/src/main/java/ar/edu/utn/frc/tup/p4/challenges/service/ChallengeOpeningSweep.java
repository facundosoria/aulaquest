package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/** Publishes every draft whose content is already available, one transaction per challenge. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengeOpeningSweep {
    /** Failure logger for per-challenge isolation. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeOpeningSweep.class);
    /** Largest batch handled per run; the rest waits for the next one. */
    public static final int BATCH = 50;

    /** Source of drafts awaiting publication. */
    private final ChallengeRepository challenges;
    /** Isolated publication of one challenge. */
    private final ChallengeLifecycle lifecycle;
    /** Application clock. */
    private final Clock clock;
    /** How long a draft that is not ready waits before it is tried again. */
    private final Duration retryDelay;

    /** Creates the sweep.
     * @param challengeRepository draft query
     * @param challengeLifecycle publication operation
     * @param timeSource application clock
     * @param retryDelayMs milliseconds a not-ready draft waits before the next try
     */
    public ChallengeOpeningSweep(ChallengeRepository challengeRepository, ChallengeLifecycle challengeLifecycle,
            Clock timeSource, @Value("${app.challenge.opening.retry-delay-ms:300000}") long retryDelayMs) {
        challenges = challengeRepository;
        lifecycle = challengeLifecycle;
        clock = timeSource;
        retryDelay = Duration.ofMillis(retryDelayMs);
    }

    /** Publishes every draft whose content is confirmed, whatever its opening date; the others stay
     * drafts and are retried after the backoff. A draft without an opening date is reconciled too,
     * so a content confirmation lost on the bus never leaves it unpublished.
     * @return number of challenges published
     */
    public int publishDue() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<UUID> due = challenges.findDueForPublication(ChallengeStatus.DRAFT, now, PageRequest.of(0, BATCH));
        LocalDateTime retryAt = now.plus(retryDelay);
        int published = 0;
        for (UUID id : due) {
            try {
                if (lifecycle.publishDue(id, retryAt)) {
                    published++;
                }
            } catch (RuntimeException failure) {
                LOGGER.warn("CHALLENGE_OPENING_FAILED challengeId={}", id, failure);
                try {
                    lifecycle.deferPublication(id, retryAt);
                } catch (RuntimeException retryFailure) {
                    LOGGER.warn("CHALLENGE_OPENING_RETRY_FAILED challengeId={}", id, retryFailure);
                }
            }
        }
        return published;
    }
}
