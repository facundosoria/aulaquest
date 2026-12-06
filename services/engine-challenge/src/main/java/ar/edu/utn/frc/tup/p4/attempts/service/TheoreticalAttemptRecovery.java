package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** Theoretical recovery policy for authoritative facts and receipt identities. */
@Service
@ConditionalOnProperty(prefix = "app.theoretical-challenge.reconciliation", name = "enabled", havingValue = "true")
public final class TheoreticalAttemptRecovery implements AttemptRecoveryStrategy {
    /** Logs isolated theoretical recovery failures. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TheoreticalAttemptRecovery.class);
    /** Namespace for deterministic theoretical recovery receipts. */
    private static final String RECEIPT_PREFIX = "motor-theoretical-recovery:";
    /**
     * Default age cap: thirty days, because manual grading can outlast the
     * practical week.
     */
    private static final long DEFAULT_MAX_AGE_MS = 2_592_000_000L;

    /** Authoritative theoretical facts. */
    private final TheoreticalAttemptFactReader facts;
    /** Shared bounded lifecycle sweep. */
    private final AttemptRecoverySweep sweep;
    /** Closes attempts Tema 04 no longer holds; absent in some slices. */
    private AttemptExceptionalClosure closures;

    /** Creates the opt-in sweep.
     * @param repository attempt persistence
     * @param theoreticalFacts authoritative theoretical reads
     * @param factTransitions transactional attempt transitions
     * @param size maximum candidates per sweep
     * @param clock backoff clock
     * @param maxAgeMs age cap in ms
     * @param maxDelayMs backoff ceiling in ms
     */
    @Autowired
    @SuppressWarnings("PMD.CommentSize")
    public TheoreticalAttemptRecovery(AttemptRepository repository, TheoreticalAttemptFactReader theoreticalFacts,
            AttemptFactTransitions factTransitions,
            @Value("${app.theoretical-challenge.reconciliation.batch-size:25}") int size, Clock clock,
            @Value("${app.theoretical-challenge.reconciliation.max-age-ms:2592000000}") long maxAgeMs,
            @Value("${app.theoretical-challenge.reconciliation.max-delay-ms:1800000}") long maxDelayMs) {
        facts = theoreticalFacts;
        sweep = new AttemptRecoverySweep(repository, factTransitions, this, size, LOGGER, clock,
                AttemptRecoverySweep.Backoff.ofMillis(maxAgeMs, maxDelayMs));
    }

    /** Creates the sweep with the default age cap and backoff ceiling.
     * @param repository attempt persistence
     * @param theoreticalFacts authoritative theoretical reads
     * @param factTransitions transactional attempt transitions
     * @param size maximum candidates per sweep
     */
    public TheoreticalAttemptRecovery(AttemptRepository repository, TheoreticalAttemptFactReader theoreticalFacts,
            AttemptFactTransitions factTransitions, int size) {
        this(repository, theoreticalFacts, factTransitions, size, Clock.systemDefaultZone(),
                DEFAULT_MAX_AGE_MS, AttemptRecoverySweep.DEFAULT_MAX_DELAY_MS);
    }

    /** Scans one page without holding a transaction across remote reads. */
    public void reconcile() {
        sweep.reconcile();
    }

    @Override
    public ChallengeType challengeType() {
        return ChallengeType.THEORETICAL;
    }

    /** Supplies the closure of lost attempts where exceptional closure is composed.
     * Without it, a lost attempt keeps waiting as before.
     * @param exceptionalClosure exceptional closure use case
     */
    @Autowired(required = false)
    public void setLostAttemptClosure(AttemptExceptionalClosure exceptionalClosure) {
        closures = exceptionalClosure;
    }

    @Override
    public Optional<Instant> findSubmission(UUID attemptId) {
        return facts.findSubmission(attemptId);
    }

    /** Cancels the attempt, releasing its life, when Tema 04 lost it. */
    @Override
    public boolean closeIfLost(UUID attemptId) {
        return closures != null && facts.isAttemptMissing(attemptId)
                && closures.closeLostTheoreticalAsCancelled(attemptId);
    }

    /** Reads the first grade only; a rectified one waits for Kafka (G04 v0.5). */
    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId) {
        return facts.findCorrection(attemptId).filter(correction -> !correction.rectified());
    }

    @Override
    public String correctionScoreKey(CorrectionFact correction) {
        return correction.quality().stripTrailingZeros().toPlainString();
    }

    @Override
    public String receiptPrefix() {
        return RECEIPT_PREFIX;
    }
}
