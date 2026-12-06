package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.attempts.model.AccountingAdjustmentAmounts;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Records Accounting answers for transactionally published rectifications.
 *
 * <p>{@code ATTEMPT_NOT_SETTLED} is not terminal: the adjustment stays pending in
 * {@code AWAITING_SETTLEMENT} and is written to the outbox again, under a new {@code event_id},
 * in the same transaction that verifies the original closure was settled: the one recording a
 * closure confirmation received after the rejection, or the rejection itself when a confirmation
 * already arrived after the rejected publication.
 *
 * <p>{@code TECHNICAL_FAILURE} is not terminal either: Accounting rolled the adjustment back, so it
 * is written to the outbox again under a new {@code event_id} and the same {@code result_revision},
 * after a growing wait, up to {@link AccountingTechnicalFailure#MAX_RESENDS} times. Any other
 * rejection is terminal.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RectificationPublication {
    /** Actionable terminal rejection when Accounting has not settled the closure. */
    public static final String ATTEMPT_NOT_SETTLED = "ATTEMPT_NOT_SETTLED";
    /** Maximum length accepted for the confirmed life outcome reason. */
    private static final int LIFE_REASON_LENGTH = 64;
    /** Publication and answer audit trail. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RectificationPublication.class);

    /** Snapshots and their publication state. */
    private final AttemptResultPropagationRepository propagations;
    /** Clock for recorded timestamps. */
    private final Clock clock;
    /** Attempts whose organization the published event carries. */
    private final AttemptRepository attempts;
    /** Accounting confirmations of the original closures. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Closure events, locked to serialize a rejection with its closure confirmation. */
    private final OutboxEventRepository outboxEvents;
    /** Outbox the publisher delivers from. */
    private final AttemptClosureOutbox outbox;
    /** Frozen payload parser. */
    private final ObjectMapper mapper;

    /**
     * Records {@code LIQUIDATION_ADJUSTED}.
     *
     * @param outcomeEventId Accounting event identity
     * @param correlationId publication the answer refers to
     * @param attemptId attempt named by the answer
     * @param studentId student named by the answer
     * @param courseId course named by the answer
     * @param resultRevision Motor result revision named by the answer
     * @param amounts financial movements and resulting balance
     * @throws IllegalArgumentException when the answer does not match a publication
     */
    @Transactional
    public void recordAdjusted(UUID outcomeEventId, UUID correlationId, UUID attemptId, UUID studentId, UUID courseId,
            Integer resultRevision, AccountingAdjustmentAmounts amounts) {
        recordAdjusted(outcomeEventId, correlationId, attemptId, studentId, courseId, resultRevision,
                new AdjustedOutcome(amounts.coinsDelta(), amounts.coinsTotal(), amounts.lifeDelta(), null, null, null));
    }

    /** Records a correlated Accounting adjustment including its authoritative life outcome.
     * @param outcomeEventId Accounting event identity
     * @param correlationId publication identity
     * @param attemptId rectified attempt
     * @param studentId student named by Accounting
     * @param courseId course named by Accounting
     * @param resultRevision Motor revision
     * @param outcome financial and life outcome
     */
    @Transactional
    public void recordAdjusted(UUID outcomeEventId, UUID correlationId, UUID attemptId, UUID studentId, UUID courseId,
            Integer resultRevision, AdjustedOutcome outcome) {
        validateOutcome(outcome);
        AttemptResultPropagationEntity row = correlated(correlationId, attemptId, studentId, courseId, resultRevision);
        if (outcomeEventId.equals(row.getOutcomeEventId())) {
            if (!AttemptResultPropagationEntity.ADJUSTED.equals(row.getStatus()) || !outcome.isRecordedIn(row)) {
                throw new IllegalArgumentException("Accounting event identity reused with another outcome");
            }
            return;
        }
        if (AttemptResultPropagationEntity.ADJUSTED.equals(row.getStatus())) {
            // A later coherent answer (reconciliation) keeps the original outcome; only a regression fails.
            outcome.requireCoherentWith(row, correlationId);
            return;
        }
        requireReleased(row);
        row.setCoinsDelta(outcome.coinsDelta());
        row.setCoinsTotal(outcome.coinsTotal());
        row.setLifeDelta(outcome.lifeDelta());
        row.setNetLifeDelta(outcome.netLifeDelta());
        row.setLifeReason(outcome.lifeReason());
        row.setOutcomeVersion(outcome.outcomeVersion());
        resolve(row, outcomeEventId, AttemptResultPropagationEntity.ADJUSTED, null);
    }

    /**
     * Records {@code LIQUIDATION_ADJUSTMENT_REJECTED}.
     *
     * @param outcomeEventId Accounting event identity
     * @param correlationId publication the answer refers to
     * @param attemptId attempt named by the answer
     * @param studentId student named by the answer
     * @param courseId course named by the answer
     * @param resultRevision Motor result revision, null when Accounting could not read it
     * @param reason Accounting rejection reason
     * @throws IllegalArgumentException when the answer does not match a publication
     */
    @Transactional
    public void recordRejected(UUID outcomeEventId, UUID correlationId, UUID attemptId, UUID studentId, UUID courseId,
            Integer resultRevision, String reason) {
        boolean technicalFailure = AccountingTechnicalFailure.isTechnicalFailure(reason);
        if ((technicalFailure || ATTEMPT_NOT_SETTLED.equals(reason))
                && propagations.existsByOutcomeEventId(outcomeEventId)) {
            // Redelivery of a rejection whose adjustment may already carry a new event_id.
            return;
        }
        AttemptResultPropagationEntity row = correlated(correlationId, attemptId, studentId, courseId, resultRevision);
        if (outcomeEventId.equals(row.getOutcomeEventId())) {
            if (!AttemptResultPropagationEntity.REJECTED.equals(row.getStatus())
                    || !Objects.equals(row.getOutcomeReason(), reason)) {
                throw new IllegalArgumentException("Accounting event identity reused with another outcome");
            }
            return;
        }
        requireReleased(row);
        if (technicalFailure) {
            resendAfterTechnicalFailure(row, outcomeEventId, reason);
            return;
        }
        if (!ATTEMPT_NOT_SETTLED.equals(reason) || row.getClosureEventId() == null) {
            resolve(row, outcomeEventId, AttemptResultPropagationEntity.REJECTED, reason);
            return;
        }
        // Same lock the closure confirmation takes, so one of the two always sees the other.
        outboxEvents.findByIdForUpdate(row.getClosureEventId());
        boolean settledSincePublication = confirmations.existsByClosureEventIdAndReceivedAtAfter(
                row.getClosureEventId(), row.getReleasedAt());
        resolve(row, outcomeEventId, AttemptResultPropagationEntity.AWAITING_SETTLEMENT, reason);
        if (settledSincePublication) {
            // The confirmation overtook the rejection: the closure is settled now.
            publish(row);
        }
    }

    /**
     * Publishes again, in the caller's transaction, every adjustment that waits for this closure.
     * The caller holds the closure event lock and has just received a confirmation of it.
     *
     * @param closureEventId closure Accounting confirmed
     * @return adjustments written to the outbox
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int publishAwaitingSettlement(UUID closureEventId) {
        int published = 0;
        for (AttemptResultPropagationEntity row : propagations.findByClosureEventIdAndStatusOrderByResultRevisionAsc(
                closureEventId, AttemptResultPropagationEntity.AWAITING_SETTLEMENT)) {
            publish(row);
            published++;
        }
        return published;
    }

    // Accounting wrote nothing: the same revision is published again after a growing wait.
    private void resendAfterTechnicalFailure(AttemptResultPropagationEntity row, UUID outcomeEventId,
            String reason) {
        int resend = (row.getTechnicalResends() == null ? 0 : row.getTechnicalResends()) + 1;
        if (!AccountingTechnicalFailure.allows(resend)) {
            resolve(row, outcomeEventId, AttemptResultPropagationEntity.REJECTED, reason);
            LOGGER.error("RECTIFIED_RESULT_RESENDS_EXHAUSTED attemptId={} resultRevision={} technicalResends={}",
                    row.getAttemptId(), row.getResultRevision(), resend - 1);
            return;
        }
        row.setOutcomeEventId(outcomeEventId);
        row.setOutcomeReason(reason);
        row.setResolvedAt(Instant.now(clock));
        row.setTechnicalResends(resend);
        // Same clock and zone the outbox publisher compares publish_at with.
        publish(row, LocalDateTime.now(clock).plusSeconds(AccountingTechnicalFailure.delaySeconds(resend)));
    }

    private void publish(AttemptResultPropagationEntity row) {
        publish(row, null);
    }

    // A new event_id: Accounting keeps the rejected one, so the same identity would be a duplicate.
    private void publish(AttemptResultPropagationEntity row, LocalDateTime publishAt) {
        JsonNode payload = mapper.readTree(row.getPayload());
        Instant now = Instant.now(clock);
        AttemptEntity attempt = attempts.findById(row.getAttemptId())
                .orElseThrow(() -> new IllegalStateException("Rectified attempt " + row.getAttemptId() + " is missing"));
        Event<JsonNode> event = new Event<>(UUID.randomUUID(), row.getEventType(), now,
                attempt.getOrganizationId(), payload);
        outbox.saveRectifiedResult(row.getAttemptId(), attempt.getStudentId(), event, publishAt);
        row.setEventId(event.eventId());
        row.setReleasedAt(now);
        row.setStatus(AttemptResultPropagationEntity.RELEASED);
        propagations.save(row);
        LOGGER.info("RECTIFIED_RESULT_REPUBLISHED attemptId={} resultRevision={} eventId={}",
                row.getAttemptId(), row.getResultRevision(), event.eventId());
    }

    private static void validateOutcome(AdjustedOutcome outcome) {
        if (outcome.outcomeVersion() != null
                && outcome.outcomeVersion() < AccountingRevisionCorrelation.MIN_OUTCOME_VERSION) {
            throw new IllegalArgumentException("Adjustment outcome_version must be positive");
        }
        String lifeReason = outcome.lifeReason();
        if (lifeReason == null) {
            return;
        }
        if (lifeReason.isBlank()) {
            throw new IllegalArgumentException("Adjustment life_reason cannot be blank");
        }
        if (lifeReason.length() > LIFE_REASON_LENGTH) {
            throw new IllegalArgumentException("Adjustment life_reason exceeds 64 characters");
        }
    }

    /** Coins and life outcome deltas reported by Accounting in {@code LIQUIDATION_ADJUSTED}.
     * @param coinsDelta signed coins moved for this revision
     * @param coinsTotal total coins credited to the attempt after the adjustment
     * @param lifeDelta incremental lives moved, or null
     * @param netLifeDelta authoritative net life delta of the attempt after the adjustment, or null
     * @param lifeReason confirmed life outcome reason, or null
     * @param outcomeVersion monotonic Accounting outcome version, or null
     */
    public record AdjustedOutcome(
            BigDecimal coinsDelta,
            BigDecimal coinsTotal,
            Integer lifeDelta,
            Integer netLifeDelta,
            String lifeReason,
            Integer outcomeVersion) {

        /** Creates an adjusted outcome without an explicit outcome version.
         * @param deltaCoins signed coins moved for this revision
         * @param totalCoins total coins credited to the attempt after the adjustment
         * @param deltaLives incremental lives moved, or null
         * @param netLives authoritative net life delta of the attempt after the adjustment, or null
         * @param reason confirmed life outcome reason, or null
         */
        public AdjustedOutcome(
                BigDecimal deltaCoins,
                BigDecimal totalCoins,
                Integer deltaLives,
                Integer netLives,
                String reason) {
            this(deltaCoins, totalCoins, deltaLives, netLives, reason, null);
        }

        /** Tells whether this is the outcome already stored, for a redelivered answer.
         * @param applied publication already ADJUSTED
         * @return whether every recorded field matches
         */
        boolean isRecordedIn(AttemptResultPropagationEntity applied) {
            return sameAmount(applied.getCoinsDelta(), coinsDelta)
                    && sameAmount(applied.getCoinsTotal(), coinsTotal)
                    && Objects.equals(applied.getLifeDelta(), lifeDelta)
                    && Objects.equals(applied.getNetLifeDelta(), netLifeDelta)
                    && Objects.equals(applied.getLifeReason(), lifeReason)
                    && Objects.equals(applied.getOutcomeVersion(), outcomeVersion);
        }

        private static boolean sameAmount(BigDecimal stored, BigDecimal received) {
            return stored == null ? received == null : received != null && stored.compareTo(received) == 0;
        }

        /** Rejects a later answer that regresses or contradicts the one already applied.
         * @param applied publication already ADJUSTED
         * @param correlationId publication identity, for the message
         */
        void requireCoherentWith(AttemptResultPropagationEntity applied, UUID correlationId) {
            if (applied.getOutcomeVersion() != null && outcomeVersion != null
                    && outcomeVersion < applied.getOutcomeVersion()) {
                throw new IllegalArgumentException("Stale outcome_version for publication " + correlationId);
            }
            if (applied.getNetLifeDelta() != null && netLifeDelta != null
                    && !Objects.equals(applied.getNetLifeDelta(), netLifeDelta)) {
                throw new IllegalArgumentException("Contradictory net_life_delta for publication " + correlationId);
            }
        }
    }

    private AttemptResultPropagationEntity correlated(UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, Integer resultRevision) {
        AttemptResultPropagationEntity row = propagations.findByEventIdForUpdate(correlationId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown rectification publication: " + correlationId));
        if (!row.getAttemptId().equals(attemptId)
                || !AccountingRevisionCorrelation.matches(row.getResultRevision(), resultRevision)) {
            throw new IllegalArgumentException("Answer does not match publication " + correlationId);
        }
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        if (!Objects.equals(attempt.getStudentId(), studentId) || !Objects.equals(attempt.getCourseId(), courseId)) {
            throw new IllegalArgumentException("Adjustment student or course does not match the attempt");
        }
        return row;
    }

    private static void requireReleased(AttemptResultPropagationEntity row) {
        if (!AttemptResultPropagationEntity.RELEASED.equals(row.getStatus())) {
            throw new IllegalArgumentException("Contradictory Accounting answer for " + row.getEventId());
        }
    }

    private void resolve(AttemptResultPropagationEntity row, UUID outcomeEventId, String status, String reason) {
        row.setOutcomeEventId(outcomeEventId);
        row.setOutcomeReason(reason);
        row.setResolvedAt(Instant.now(clock));
        row.setStatus(status);
        propagations.save(row);
        LOGGER.info("RECTIFIED_RESULT_ANSWERED attemptId={} resultRevision={} eventId={} status={} reason={}",
                row.getAttemptId(), row.getResultRevision(), row.getEventId(), status, reason);
    }
}
