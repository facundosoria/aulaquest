package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records Accounting confirmations against the outbox closure events that caused them. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AccountingSettlementRecorder {
    /** Audit log for settlement confirmation transitions. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingSettlementRecorder.class);
    /** Maximum length accepted for the confirmed life outcome reason. */
    private static final int LIFE_REASON_LENGTH = 64;

    /** Outbox closure events referenced by Accounting correlation IDs. */
    private final OutboxEventRepository outboxEvents;
    /** Attempts referenced by Accounting settlement events. */
    private final AttemptRepository attempts;
    /** Recorded Accounting confirmations. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Clock for recorded confirmation timestamps. */
    private final Clock clock;
    /** Rectifications that wait for this closure to be settled. */
    private final RectificationPublication rectifications;

    /**
     * Records a validated LIQUIDATION_APPLIED outcome without an explicit life delta.
     *
     * @param eventId Accounting event ID
     * @param closureEventId correlated closure event ID
     * @param attemptId closed attempt ID
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     */
    @Transactional
    public void record(UUID eventId, UUID closureEventId, UUID attemptId, UUID studentId, UUID courseId) {
        recordConfirmation(eventId, closureEventId, attemptId, studentId, courseId, SettlementOutcomeDetails.NONE);
    }

    /**
     * Records a validated LIQUIDATION_APPLIED outcome with its confirmed life delta and reason.
     *
     * @param eventId Accounting event ID
     * @param closureEventId correlated closure event ID
     * @param attemptId closed attempt ID
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     * @param lifeDelta signed net life delta confirmed by Accounting for the initial closure, or null
     * @param lifeReason confirmed life outcome reason from Accounting, or null
     */
    @Transactional
    public void record(
            UUID eventId,
            UUID closureEventId,
            UUID attemptId,
            UUID studentId,
            UUID courseId,
            Integer lifeDelta,
            String lifeReason) {
        recordConfirmation(eventId, closureEventId, attemptId, studentId, courseId,
                new SettlementOutcomeDetails(lifeDelta, lifeReason, null));
    }

    /**
     * Records a validated LIQUIDATION_APPLIED outcome with full life outcome details.
     *
     * @param eventId Accounting event ID
     * @param closureEventId correlated closure event ID
     * @param attemptId closed attempt ID
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     * @param details confirmed life delta, reason, and outcome version
     */
    @Transactional
    public void record(
            UUID eventId,
            UUID closureEventId,
            UUID attemptId,
            UUID studentId,
            UUID courseId,
            SettlementOutcomeDetails details) {
        recordConfirmation(eventId, closureEventId, attemptId, studentId, courseId,
                details == null ? SettlementOutcomeDetails.NONE : details);
    }

    private void recordConfirmation(
            UUID eventId,
            UUID closureEventId,
            UUID attemptId,
            UUID studentId,
            UUID courseId,
            SettlementOutcomeDetails details) {
        validateOutcomeDetails(details);
        if (eventId == null || closureEventId == null || attemptId == null) {
            throw new IllegalArgumentException("Confirmation identities cannot be null");
        }
        if (confirmations.existsById(eventId)) {
            return;
        }
        validateClosureAndAttempt(closureEventId, attemptId, studentId, courseId, details.settlementStatus());
        if (confirmations.existsById(eventId)) {
            return;
        }
        Optional<AttemptLiquidationConfirmationEntity> existingOpt =
                confirmations.findByClosureEventIdOrderByReceivedAtDesc(closureEventId).stream().findFirst();
        if (existingOpt.isPresent()) {
            updateExistingConfirmation(existingOpt.get(), closureEventId, details);
            // A later confirmation still proves the closure settled after a pending ATTEMPT_NOT_SETTLED.
            rectifications.publishAwaitingSettlement(closureEventId);
            return;
        }
        confirmations.insertIfAbsent(AttemptLiquidationConfirmationEntity.builder()
                .eventId(eventId)
                .closureEventId(closureEventId)
                .attemptId(attemptId)
                .receivedAt(Instant.now(clock))
                .lifeDelta(details.lifeDelta())
                .lifeReason(details.lifeReason())
                .outcomeVersion(details.outcomeVersion())
                .recordedWithLifeContract(true)
                .build());
        LOGGER.info("ACCOUNTING_CONFIRMATION_RECORDED eventId={} closureEventId={} attemptId={} lifeDelta={}",
                eventId, closureEventId, attemptId, details.lifeDelta());
        // Same transaction and closure lock as the confirmation: no sweep picks these up later.
        rectifications.publishAwaitingSettlement(closureEventId);
    }

    private void updateExistingConfirmation(
            AttemptLiquidationConfirmationEntity existing,
            UUID closureEventId,
            SettlementOutcomeDetails details) {
        if (existing.getOutcomeVersion() != null && details.outcomeVersion() != null
                && details.outcomeVersion() < existing.getOutcomeVersion()) {
            throw new IllegalArgumentException("Stale outcome_version for closure reference: " + closureEventId);
        }
        if (existing.getLifeDelta() != null && details.lifeDelta() != null
                && !existing.getLifeDelta().equals(details.lifeDelta())) {
            throw new IllegalArgumentException(
                    "Contradictory life_delta for closure reference: " + closureEventId);
        }
        // A different event must not overwrite the original event identity. Historical
        // confirmations need a separately correlated reconciliation before enrichment.
        LOGGER.warn("ACCOUNTING_CONFIRMATION_DISCARDED existingEventId={} closureEventId={} lifeDelta={} "
                + "outcomeVersion={} reason=closure-already-confirmed",
                existing.getEventId(), closureEventId, details.lifeDelta(), details.outcomeVersion());
    }

    private void validateClosureAndAttempt(UUID closureEventId, UUID attemptId, UUID studentId, UUID courseId,
            String settlementStatus) {
        OutboxEventEntity closure = outboxEvents.findByIdForUpdate(closureEventId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown closure reference: " + closureEventId));
        if (!ChallengeEventTypes.CHALLENGE_COMPLETED.equals(closure.getEventType())
                && !ChallengeEventTypes.CHALLENGE_ABORTED.equals(closure.getEventType())) {
            throw new IllegalArgumentException("Not a closure event: " + closure.getEventType());
        }
        if (settlementStatus != null
                && !(ChallengeEventTypes.CHALLENGE_COMPLETED.equals(closure.getEventType())
                        && "SETTLED".equals(settlementStatus))
                && !(ChallengeEventTypes.CHALLENGE_ABORTED.equals(closure.getEventType())
                        && "ABORTED".equals(settlementStatus))) {
            throw new IllegalArgumentException("Settlement status does not match closure event");
        }
        if (!Objects.equals(attemptId, closure.getAggregateId())) {
            throw new IllegalArgumentException("Confirmation attempt does not match the closure event");
        }
        AttemptEntity attempt = attempts.findById(closure.getAggregateId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        if (!Objects.equals(studentId, attempt.getStudentId()) || !Objects.equals(courseId, attempt.getCourseId())) {
            throw new IllegalArgumentException("Confirmation student or course does not match the attempt");
        }
    }

    private static void validateOutcomeDetails(SettlementOutcomeDetails details) {
        if (details.outcomeVersion() != null
                && details.outcomeVersion() < AccountingRevisionCorrelation.MIN_OUTCOME_VERSION) {
            throw new IllegalArgumentException("Settlement outcome_version must be positive");
        }
        String lifeReason = details.lifeReason();
        if (lifeReason == null) {
            return;
        }
        if (lifeReason.isBlank()) {
            throw new IllegalArgumentException("Settlement life_reason cannot be blank");
        }
        if (lifeReason.length() > LIFE_REASON_LENGTH) {
            throw new IllegalArgumentException("Settlement life_reason exceeds 64 characters");
        }
    }

    /**
     * Life outcome attributes reported by Accounting on {@code LIQUIDATION_APPLIED}.
     *
     * @param lifeDelta initial effective signed life delta, or null
     * @param lifeReason confirmed life outcome reason, or null
     * @param outcomeVersion monotonic Accounting outcome version, or null
     * @param settlementStatus Accounting settlement status, or null for legacy events
     */
    public record SettlementOutcomeDetails(
            Integer lifeDelta,
            String lifeReason,
            Integer outcomeVersion,
            String settlementStatus) {

        /** Empty outcome details for legacy confirmations. */
        public static final SettlementOutcomeDetails NONE = new SettlementOutcomeDetails(null, null, null);

        /** Creates details without a settlement status for legacy callers.
         * @param delta signed life effect
         * @param reason Accounting reason
         * @param version Accounting version
         */
        public SettlementOutcomeDetails(Integer delta, String reason, Integer version) {
            this(delta, reason, version, null);
        }

    }
}
