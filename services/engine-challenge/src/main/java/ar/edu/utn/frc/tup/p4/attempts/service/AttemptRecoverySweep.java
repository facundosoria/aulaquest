package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;

/**
 * Scans bounded attempt pages and applies pending facts through locked transitions.
 *
 * <p>Architectural responsibility: component service of the attempt recovery worker that
 * periodically and fault-tolerantly reconciles active attempts (STARTED or SUBMITTED)
 * with facts emitted by external evaluation services (Topic 04 for theoretical, Topic 05 for practical).
 *
 * <p>Starvation Prevention and Deterministic Cyclic Rotation: in periodic reconciliation
 * over bounded subsets, pagination rotates in a deterministic round-robin pattern
 * ({@code page = candidates.hasNext() ? page + 1 : 0}). This sequential progression ensures
 * candidates on higher pages are evaluated without starvation caused by transient failures
 * on page zero, while state transitions naturally settle without permanent omissions.
 *
 * <p>Fault Isolation and Concurrency: each attempt is processed within a protected {@code try-catch}
 * block, isolating transient failures or outages so that other candidates in the same batch continue.
 *
 * <p>Per-attempt backoff and age cap: a read that finds nothing yet is the normal state of an
 * attempt awaiting its correction, so an attempt is re-read no more often than a quarter of its age
 * (never beyond {@code maxDelay}), and attempts older than {@code maxAge} are no longer read. The
 * give-up is logged once per age window, so a stuck attempt resurfaces instead of disappearing after
 * a single warning. The last-read and give-up instants live in memory (no schema change); a restart
 * only makes the next read happen early, which is harmless because recovery is idempotent.
 *
 * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
 */
@SuppressWarnings("PMD.CommentSize")
final class AttemptRecoverySweep {
    /** Default age cap: seven days. */
    static final long DEFAULT_MAX_AGE_MS = 604_800_000L;
    /** Default ceiling of the spacing between two reads of one attempt: thirty minutes. */
    static final long DEFAULT_MAX_DELAY_MS = 1_800_000L;
    /** Minimum valid batch size. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Persistence repository for candidate attempts. */
    private final AttemptRepository attempts;
    /** Transaction-safe fact transitions for attempt lifecycle. */
    private final AttemptFactTransitions transitions;
    /** Specific recovery strategy based on challenge type. */
    private final AttemptRecoveryStrategy strategy;
    /** Divisor turning an attempt age into the minimum spacing between two reads. */
    private static final long BACKOFF_AGE_DIVISOR = 4;

    /** Logger for recording candidate failures under the owning service context. */
    private final Logger logger;
    /** Maximum number of candidates retrieved per sweep. */
    private final int batchSize;
    /** Time source deciding backoff and age cap. */
    private final Clock clock;
    /** Age after which an attempt is no longer read by the sweep. */
    private final Duration maxAge;
    /** Upper bound of the spacing between two reads of the same attempt. */
    private final Duration maxDelay;
    /** Instant of the last remote read per attempt. */
    private final Map<UUID, LocalDateTime> lastRead = new ConcurrentHashMap<>();
    /** Instant of the last give-up warning per attempt, so a stuck attempt resurfaces once per age window. */
    private final Map<UUID, LocalDateTime> givenUp = new ConcurrentHashMap<>();
    /** Rotating page offset for candidate pagination. */
    private int page;

    /**
     * Constructs a recovery sweep with the default age cap and backoff ceiling.
     *
     * @param repository attempt JPA repository
     * @param factTransitions transactional lifecycle transition manager
     * @param recoveryStrategy external fact detection strategy (theoretical or practical)
     * @param size maximum page size per sweep
     * @param failureLogger logger for failure recording
     */
    AttemptRecoverySweep(AttemptRepository repository, AttemptFactTransitions factTransitions,
            AttemptRecoveryStrategy recoveryStrategy, int size, Logger failureLogger) {
        this(repository, factTransitions, recoveryStrategy, size, failureLogger, Clock.systemDefaultZone(),
                Backoff.ofMillis(DEFAULT_MAX_AGE_MS, DEFAULT_MAX_DELAY_MS));
    }

    /**
     * Constructs a recovery sweep with the specified dependencies and batch size.
     *
     * @param repository attempt JPA repository
     * @param factTransitions transactional lifecycle transition manager
     * @param recoveryStrategy external fact detection strategy (theoretical or practical)
     * @param size maximum page size per sweep
     * @param failureLogger logger for failure recording
     * @param timeSource clock deciding backoff and age cap
     * @param backoff age cap and backoff ceiling
     * @throws IllegalArgumentException if batch size, age cap or backoff ceiling is not strictly positive
     */
    AttemptRecoverySweep(AttemptRepository repository, AttemptFactTransitions factTransitions,
            AttemptRecoveryStrategy recoveryStrategy, int size, Logger failureLogger,
            Clock timeSource, Backoff backoff) {
        String type = capitalizedType(recoveryStrategy);
        if (size < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException(type + " reconciliation batch size must be positive");
        }
        if (backoff.maxAge().isZero() || backoff.maxAge().isNegative()) {
            throw new IllegalArgumentException(type + " reconciliation max age must be positive");
        }
        if (backoff.maxDelay().isZero() || backoff.maxDelay().isNegative()) {
            throw new IllegalArgumentException(type + " reconciliation max delay must be positive");
        }
        attempts = repository;
        transitions = factTransitions;
        strategy = recoveryStrategy;
        logger = failureLogger;
        batchSize = size;
        clock = timeSource;
        maxAge = backoff.maxAge();
        maxDelay = backoff.maxDelay();
    }

    /**
     * Executes a reconciliation pass over a batch of candidate attempts.
     *
     * <p>Queries the current page of active attempts, applies recovery to each in isolation,
     * and advances the rotating page offset to ensure starvation-free cyclic progression.
     */
    void reconcile() {
        Slice<AttemptEntity> candidates = attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                strategy.challengeType(), List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED),
                PageRequest.of(page, batchSize, Sort.by("id")));
        LocalDateTime now = LocalDateTime.now(clock);
        lastRead.values().removeIf(read -> read.plus(maxDelay).isBefore(now));
        givenUp.values().removeIf(logged -> logged.plus(maxAge).isBefore(now));
        for (AttemptEntity attempt : candidates) {
            if (!isDue(attempt, now)) {
                continue;
            }
            try {
                recover(attempt);
            } catch (RuntimeException failure) {
                logger.warn("{}_RECONCILIATION_FAILED attemptId={}",
                        strategy.challengeType(), attempt.getId(), failure);
            }
        }
        // Rotacion round-robin determinista: avanza a la siguiente pagina si existen mas rebanadas
        // o reinicia al inicio (0) para la siguiente ronda, evitando inanicion (starvation) de paginas superiores
        page = candidates.hasNext() ? page + 1 : 0;
    }

    /**
     * Decides whether the attempt must be read in this pass and records the read.
     *
     * @param attempt candidate attempt entity
     * @param now current instant
     * @return {@code false} when the attempt is past the age cap or was read too recently
     */
    private boolean isDue(AttemptEntity attempt, LocalDateTime now) {
        LocalDateTime since = attempt.getSubmittedAt() != null ? attempt.getSubmittedAt() : attempt.getStartedAt();
        if (since == null) {
            return true;
        }
        Duration age = Duration.between(since, now);
        UUID id = attempt.getId();
        if (age.compareTo(maxAge) > 0) {
            if (givenUp.putIfAbsent(id, now) == null) {
                logger.warn("{}_RECONCILIATION_GAVE_UP attemptId={}", strategy.challengeType(), id);
            }
            lastRead.remove(id);
            return false;
        }
        Duration delay = age.dividedBy(BACKOFF_AGE_DIVISOR);
        if (delay.compareTo(maxDelay) > 0) {
            delay = maxDelay;
        }
        LocalDateTime previous = lastRead.get(id);
        if (previous != null && previous.plus(delay).isAfter(now)) {
            return false;
        }
        lastRead.put(id, now);
        return true;
    }

    private static String capitalizedType(AttemptRecoveryStrategy strategy) {
        String type = strategy.challengeType().name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(type.charAt(0)) + type.substring(1);
    }

    /**
     * Attempts to recover pending facts for a particular attempt.
     *
     * <p>If the attempt is in STARTED status, checks for an authoritative external submission.
     * If an external correction is available, applies it to transition the attempt to its final status.
     *
     * @param attempt candidate attempt entity
     * @return {@code true} if at least one state transition or correction was applied, {@code false} otherwise
     */
    private boolean recover(AttemptEntity attempt) {
        UUID id = attempt.getId();
        boolean recovered = false;
        if (attempt.getStatus() == AttemptStatus.STARTED
                || Boolean.TRUE.equals(attempt.getFinalizationPending())) {
            var submitted = strategy.findSubmission(id);
            if (submitted.isEmpty()) {
                // Only a STARTED attempt without a pending finalization can be lost; one already
                // submitted waits for its correction as before.
                return attempt.getStatus() == AttemptStatus.STARTED
                        && !Boolean.TRUE.equals(attempt.getFinalizationPending())
                        && strategy.closeIfLost(id);
            }
            transitions.applyFinalization(recoveryId(id, "finalized:" + submitted.get()), id,
                    submitted.get(), strategy.challengeType());
            logger.info("{}_FINALIZATION_RECOVERED attemptId={}", strategy.challengeType(), id);
            recovered = true;
        }
        var correction = strategy.findCorrection(id);
        if (correction.isPresent()) {
            recoverCorrection(id, correction.get());
            logger.info("{}_CORRECTION_RECOVERED attemptId={}", strategy.challengeType(), id);
            recovered = true;
        }
        return recovered;
    }

    /**
     * Applies the recovered correction idempotently with a deterministic synthetic receipt.
     *
     * @param attemptId unique identifier of the attempt
     * @param correction correction fact retrieved from external evaluator
     */
    private void recoverCorrection(UUID attemptId, CorrectionFact correction) {
        String fact = "corrected:" + correction.status() + ":" + strategy.correctionScoreKey(correction);
        transitions.correctAttempt(recoveryId(attemptId, fact), attemptId, correction, strategy.challengeType());
    }

    /**
     * Generates a deterministic name-based UUID (version 3) for the recovery receipt.
     *
     * @param attemptId attempt identifier
     * @param fact description of the recovered fact
     * @return deterministically generated UUID for strict idempotency
     */
    private UUID recoveryId(UUID attemptId, String fact) {
        return UUID.nameUUIDFromBytes((strategy.receiptPrefix() + attemptId + ":" + fact)
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Age cap and backoff ceiling of the sweep.
     *
     * @param maxAge age after which an attempt is no longer read
     * @param maxDelay upper bound of the spacing between two reads of one attempt
     */
    record Backoff(Duration maxAge, Duration maxDelay) {
        /**
         * Builds the policy from millisecond settings.
         *
         * @param maxAgeMs age cap in milliseconds
         * @param maxDelayMs delay ceiling in milliseconds
         * @return the policy
         */
        static Backoff ofMillis(long maxAgeMs, long maxDelayMs) {
            return new Backoff(Duration.ofMillis(maxAgeMs), Duration.ofMillis(maxDelayMs));
        }
    }
}
