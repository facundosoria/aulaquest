package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** Practical recovery policy for authoritative facts and receipt identities. */
@Service
@ConditionalOnProperty(prefix = "app.practical-challenge.reconciliation", name = "enabled", havingValue = "true")
public final class PracticalAttemptRecovery implements AttemptRecoveryStrategy {
    /** Logs isolated practical recovery failures. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalAttemptRecovery.class);
    /** Namespace for deterministic practical recovery receipts. */
    private static final String RECEIPT_PREFIX = "motor-practical-recovery:";
    /** Default grace of a just-started attempt: fifteen minutes. */
    static final long DEFAULT_LOST_ATTEMPT_GRACE_MS = 900_000L;

    /** Authoritative practical facts. */
    private final PracticalAttemptFactReader facts;
    /** Shared bounded lifecycle sweep. */
    private final AttemptRecoverySweep sweep;
    /** Clock that ends the grace period of a just-started attempt. */
    private final Clock graceClock;
    /** Closes attempts Tema 05 no longer holds; absent in some slices. */
    private AttemptExceptionalClosure closures;
    /** Time Tema 05 gets to persist a new attempt before it counts as lost. */
    private Duration lostAttemptGrace = Duration.ofMillis(DEFAULT_LOST_ATTEMPT_GRACE_MS);

    /** Creates the opt-in sweep.
     * @param repository attempt persistence
     * @param practicalFacts authoritative practical reads
     * @param factTransitions transactional attempt transitions
     * @param size maximum candidates per sweep
     * @param clock clock deciding backoff, age cap and lost-attempt grace
     * @param maxAgeMs age cap in ms
     * @param maxDelayMs backoff ceiling in ms
     */
    @Autowired
    @SuppressWarnings("PMD.CommentSize")
    public PracticalAttemptRecovery(AttemptRepository repository, PracticalAttemptFactReader practicalFacts,
            AttemptFactTransitions factTransitions,
            @Value("${app.practical-challenge.reconciliation.batch-size:25}") int size, Clock clock,
            @Value("${app.practical-challenge.reconciliation.max-age-ms:604800000}") long maxAgeMs,
            @Value("${app.practical-challenge.reconciliation.max-delay-ms:1800000}") long maxDelayMs) {
        facts = practicalFacts;
        graceClock = clock;
        sweep = new AttemptRecoverySweep(repository, factTransitions, this, size, LOGGER, clock,
                AttemptRecoverySweep.Backoff.ofMillis(maxAgeMs, maxDelayMs));
    }

    /** Creates the sweep with the default caps and lost-attempt grace.
     * @param repository attempt persistence
     * @param practicalFacts authoritative practical reads
     * @param factTransitions transactional attempt transitions
     * @param size maximum candidates per sweep
     */
    public PracticalAttemptRecovery(AttemptRepository repository, PracticalAttemptFactReader practicalFacts,
            AttemptFactTransitions factTransitions, int size) {
        this(repository, practicalFacts, factTransitions, size, Clock.systemDefaultZone(),
                AttemptRecoverySweep.DEFAULT_MAX_AGE_MS, AttemptRecoverySweep.DEFAULT_MAX_DELAY_MS);
    }

    /** Scans one page without holding a transaction across remote reads. */
    public void reconcile() {
        sweep.reconcile();
    }

    @Override
    public ChallengeType challengeType() {
        return ChallengeType.PRACTICAL;
    }

    /** Supplies the closure of lost attempts where exceptional closure is composed.
     * Without it, a lost attempt keeps waiting as before.
     * @param exceptionalClosure exceptional closure use case
     */
    @Autowired(required = false)
    public void setLostAttemptClosure(AttemptExceptionalClosure exceptionalClosure) {
        closures = exceptionalClosure;
    }

    /** Sets how long a just-started attempt waits before it can be judged lost.
     * A non-positive grace is refused at bean creation, so a bad value stops the
     * startup instead of cancelling a lost attempt as soon as the sweep sees it.
     * @param graceMs grace period in ms
     * @throws IllegalArgumentException when the grace is not strictly positive
     */
    @Autowired
    public void setLostAttemptGrace(
            @Value("${app.practical-challenge.reconciliation.lost-attempt-grace-ms:900000}") long graceMs) {
        if (graceMs <= 0) {
            throw new IllegalArgumentException("Practical reconciliation lost attempt grace must be positive");
        }
        lostAttemptGrace = Duration.ofMillis(graceMs);
    }

    @Override
    public Optional<Instant> findSubmission(UUID attemptId) {
        return facts.findSubmission(attemptId);
    }

    /** Cancels the attempt, releasing its life, once Tema 05 lost it. */
    @Override
    public boolean closeIfLost(UUID attemptId) {
        return closures != null && facts.isAttemptMissing(attemptId)
                && closures.closeLostPracticalAsCancelled(attemptId,
                        LocalDateTime.now(graceClock).minus(lostAttemptGrace));
    }

    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId) {
        return facts.findCorrection(attemptId)
                .filter(correction -> !"PARTIAL_PENDING".equals(correction.status()));
    }

    @Override
    public String correctionScoreKey(CorrectionFact correction) {
        return correction.quality() == null
                ? "ungraded" : correction.quality().stripTrailingZeros().toPlainString();
    }

    @Override
    public String receiptPrefix() {
        return RECEIPT_PREFIX;
    }
}
